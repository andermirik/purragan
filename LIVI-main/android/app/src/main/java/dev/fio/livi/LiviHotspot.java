// SPDX-FileCopyrightText: 2025-2026 Lasse Heitgres
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms: see NOTICE

package dev.fio.livi;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.wifi.SoftApConfiguration;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiSsid;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;
import android.util.Log;
import android.util.SparseIntArray;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

@SuppressLint("MissingPermission")
final class LiviHotspot {
    private static final String TAG = "livi";
    private static final String PREFIX = "DIRECT-";
    private static final int DONE = -1;
    private static final int TRIES = 5;
    private static final long CALL_WAIT_S = 10;
    private static final long GROUP_WAIT_MS = 10_000;
    private static final long POLL_MS = 250;

    static final String[] PERMISSIONS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ? new String[] {Manifest.permission.NEARBY_WIFI_DEVICES}
            : new String[] {Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION};

    private static WifiP2pManager manager;
    private static WifiP2pManager.Channel channel;
    private static volatile String[] granted;
    private static Handler local;
    private static Object softAp;
    private static WifiManager.LocalOnlyHotspotReservation reservation;
    private static volatile int apFrequency;
    private static boolean localRefused;
    private static boolean carAp;
    private static boolean phoneNetwork;
    // Once attached to the car, a retry must not take over ap0 with a local AP.
    // A deliberate fallback from PURRAGAN releases this preference.
    static volatile boolean preferCarAp;

    // Called off the UI thread after the system editor closes. Never stop the phone route.
    static boolean updateCarProfile(Activity activity,String[] pair) {
        Context context=activity.getApplicationContext();
        long revision;
        synchronized(CarNetwork.CAR) {
            if(!CarHotspot.currentEditor(activity))return false;
            String[] previous=CarNetwork.CAR.read(context);
            if(!CarHotspot.currentEditor(activity))return false;
            if(!java.util.Arrays.equals(previous,pair) && !CarNetwork.CAR.save(context,pair[0],pair[1]))return false;
            revision=CarNetwork.CAR.revision();
        }
        // A successful commit outlives the editor. Only a newer profile
        // supersedes it, not activity destruction during commit.
        return refreshCarProfile(revision,pair);
    }

    static boolean forgetCarProfile(Context context) {
        long revision;
        synchronized(CarNetwork.CAR) {
            if(!CarNetwork.CAR.forget(context))return false;
            revision=CarNetwork.CAR.revision();
        }
        return refreshCarProfile(revision,null);
    }

    private static synchronized boolean refreshCarProfile(long revision,String[] pair) {
        if(revision!=CarNetwork.CAR.revision())return false;
        if(pair==null)CarHotspot.forgetSession();
        else CarHotspot.refreshSession(pair);
        if(carAp && (pair==null || CarHotspot.different(granted,pair)))stop();
        return true;
    }

    static synchronized void carApLost(String[] lost) {
        if (!carAp || granted!=lost) return;
        carAp = false;
        granted = null;
        stopped();
    }

    static synchronized void phoneNetworkLost() {
        if (!phoneNetwork) return;
        phoneNetwork = false;
        granted = null;
        stopped();
    }

    static void restartNetwork() {
        new Thread(() -> {
            synchronized (LiviHotspot.class) {
                if (granted != null) stop();
                else stopped();
            }
        }, "nyanplay-network").start();
    }

    private LiviHotspot() {}

    private static native void stopped();

    static synchronized String[] start(Activity activity, String name, String passphrase, int frequency) {
        if (granted != null) {
            if(!carAp || CarHotspot.present())return granted;
            carAp=false;
            granted=null;
            CarHotspot.detach();
            CarHotspot.forgetSession();
        }
        try {
            if (!LiviActivity.awaited(() -> permitted(activity))) {
                Log.w(TAG, "[ap] no permission for nearby Wi-Fi devices");
                return null;
            }
            if (activity.getIntent().getBooleanExtra("iphone_hotspot_test", false)) {
                granted = PhoneNetwork.attach(activity);
                if (granted != null) phoneNetwork = true;
                return granted;
            }
            if (Build.VERSION.SDK_INT == 28 && CarHotspot.present()) {
                preferCarAp = true;
                granted = CarHotspot.attach(activity);
                if (granted != null) {
                    carAp = true;
                    CarHotspot.watch();
                    Log.i(TAG, "[ap] using system tether on ap0");
                }
                return granted;
            }
            if (Build.VERSION.SDK_INT == 28 && preferCarAp) {
                CarHotspot.recover(activity);
                long until=android.os.SystemClock.elapsedRealtime()+25000;
                while(android.os.SystemClock.elapsedRealtime()<until && !activity.isDestroyed()
                        && !activity.isFinishing() && !activity.getIntent().getBooleanExtra("iphone_hotspot_test",false)
                        && preferCarAp && !CarHotspot.present()) {
                    // Let the editor and disconnect callbacks run while Android
                    // prepares ap0. Another worker may attach during this wait.
                    LiviHotspot.class.wait(POLL_MS);
                    if(granted!=null)return granted;
                }
                if(CarHotspot.present() && preferCarAp
                        && !activity.getIntent().getBooleanExtra("iphone_hotspot_test",false)) {
                    granted=CarHotspot.attach(activity);
                    if(granted!=null) {carAp=true;CarHotspot.watch();}
                }
                return granted;
            }
            WifiManager wifi = activity.getSystemService(WifiManager.class);
            int shared = wifi.getConnectionInfo().getFrequency();
            if (shared >= 5000 && shared < 5900 && shared != frequency) {
                Log.i(TAG, "[ap] the connected Wi-Fi is at " + shared + " MHz, trying that first");
                granted = open(activity, wifi, name, passphrase, shared, false);
            }
            if (granted == null) {
                granted = open(activity, wifi, name, passphrase, frequency, true);
            }
            return granted;
        } catch (Exception e) {
            Log.w(TAG, "[ap] " + e);
            return null;
        }
    }

    private static String[] open(
            Activity activity, WifiManager wifi, String name, String passphrase, int frequency, boolean anyInBand)
            throws Exception {
        if (Build.VERSION.SDK_INT < 29) {
            return legacyLocal(wifi);
        }
        if (!localRefused && Build.VERSION.SDK_INT >= 36 && frequency >= 5000) {
            String[] up = local(wifi, name, passphrase, frequency);
            if (up != null) {
                return up;
            }
            localRefused = anyInBand;
        }
        if (!enabled(activity, wifi)) {
            Log.w(TAG, "[ap] Wi-Fi stayed off");
            return null;
        }
        if (manager == null) {
            manager = activity.getSystemService(WifiP2pManager.class);
            if (manager == null) {
                Log.w(TAG, "[ap] this device has no Wi-Fi Direct");
                return null;
            }
            HandlerThread thread = new HandlerThread("livi-p2p");
            thread.start();
            channel = manager.initialize(activity, thread.getLooper(), LiviHotspot::gone);
            watch(activity);
        }
        if (!p2pReady()) {
            Log.w(TAG, "[ap] Wi-Fi Direct stayed off");
            return null;
        }
        call(done -> manager.removeGroup(channel, done));
        String network = PREFIX + name;
        int refused;
        if (Build.VERSION.SDK_INT < 29) {
            refused = legacyGroup();
        } else {
            refused = create(new WifiP2pConfig.Builder()
                    .setNetworkName(network)
                    .setPassphrase(passphrase)
                    .setGroupOperatingFrequency(frequency)
                    .build());
            if (refused != DONE && anyInBand) {
                Log.w(TAG, "[ap] " + network + " at " + frequency + " MHz refused with reason " + refused
                        + ", trying the band");
                refused = create(new WifiP2pConfig.Builder()
                        .setNetworkName(network)
                        .setPassphrase(passphrase)
                        .setGroupOperatingBand(frequency >= 5000
                                ? WifiP2pConfig.GROUP_OWNER_BAND_5GHZ
                                : WifiP2pConfig.GROUP_OWNER_BAND_2GHZ)
                        .build());
            }
        }
        if (refused != DONE) {
            Log.w(TAG, "[ap] " + network + " at " + frequency + " MHz refused with reason " + refused);
            return null;
        }
        WifiP2pGroup group = formed();
        if (group == null) {
            Log.w(TAG, "[ap] " + network + " at " + frequency + " MHz did not come up");
            return null;
        }
        String iface = group.getInterface();
        if (!addressed(iface)) {
            Log.w(TAG, "[ap] " + group.getNetworkName() + " is up, but " + iface + " has no address");
            return null;
        }
        Log.i(TAG, "[ap] " + group.getNetworkName() + " is up on " + iface + " at "
                + groupFrequency(group) + " MHz");
        return new String[] {
            iface, group.getNetworkName(), group.getPassphrase(), Integer.toString(groupFrequency(group))
        };
    }

    static synchronized void stop() {
        String[] was = granted;
        if (was == null) {
            return;
        }
        granted = null;
        if (phoneNetwork) {
            phoneNetwork = false;
            PhoneNetwork.detach();
            stopped();
            return;
        }
        if (carAp) {
            carAp = false;
            CarHotspot.detach();
            stopped();
            return;
        }
        WifiManager.LocalOnlyHotspotReservation hotspot = reservation;
        reservation = null;
        try {
            if (hotspot != null) {
                hotspot.close();
            } else {
                call(done -> manager.removeGroup(channel, done));
            }
            Log.i(TAG, "[ap] " + was[1] + " closed");
        } catch (Exception e) {
            Log.w(TAG, "[ap] " + e);
        }
        stopped();
    }

    private static String[] legacyLocal(WifiManager wifi) throws Exception {
        if (local == null) {
            HandlerThread thread = new HandlerThread("livi-ap");
            thread.start();
            local = new Handler(thread.getLooper());
        }
        Set<String> before = ipv4();
        Object reserved = reserve(callback -> wifi.startLocalOnlyHotspot(callback, local));
        if (!(reserved instanceof WifiManager.LocalOnlyHotspotReservation)) {
            Log.w(TAG, "[ap] Android 9 local hotspot refused: " + reserved);
            return null;
        }
        WifiManager.LocalOnlyHotspotReservation hotspot = (WifiManager.LocalOnlyHotspotReservation) reserved;
        reservation = hotspot;
        android.net.wifi.WifiConfiguration config = hotspot.getWifiConfiguration();
        if (config == null || config.SSID == null || config.preSharedKey == null) {
            reservation = null;
            hotspot.close();
            throw new IllegalStateException("Local hotspot configuration unavailable");
        }
        long deadline = System.currentTimeMillis() + GROUP_WAIT_MS;
        String iface = added(before);
        while (iface == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(POLL_MS);
            iface = added(before);
        }
        if (iface == null) {
            reservation = null;
            hotspot.close();
            throw new IllegalStateException("Local hotspot has no IPv4 interface");
        }
        int frequency = legacyFrequency(wifi, config);
        Log.i(TAG, "[ap] Android 9 local hotspot active on " + iface + ", frequency=" + frequency);
        return new String[] {iface, config.SSID, config.preSharedKey, Integer.toString(frequency)};
    }

    private static int legacyFrequency(WifiManager wifi, android.net.wifi.WifiConfiguration config) {
        try {
            int number = config.getClass().getField("apChannel").getInt(config);
            if (number == 0) {
                Object active = WifiManager.class.getMethod("getWifiApConfiguration").invoke(wifi);
                if (active instanceof android.net.wifi.WifiConfiguration
                        && config.SSID.equals(((android.net.wifi.WifiConfiguration) active).SSID)) {
                    number = active.getClass().getField("apChannel").getInt(active);
                }
            }
            if (number >= 1 && number <= 13) return 2407 + number * 5;
            if (number == 14) return 2484;
            if (number >= 36 && number <= 177) return 5000 + number * 5;
            Log.w(TAG, "[ap] Android 9 did not report a configured hotspot channel");
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "[ap] Android 9 hotspot channel unavailable: " + e.getClass().getSimpleName());
        }
        return 0;
    }

    private static String[] local(WifiManager wifi, String name, String passphrase, int frequency) {
        // This Android 9 port uses Wi-Fi Direct. The configured local hotspot
        // requires APIs that are not available in the compilation SDK.
        return null;
    }

    private static Object reserve(Consumer<WifiManager.LocalOnlyHotspotCallback> start) throws Exception {
        CompletableFuture<Object> result = new CompletableFuture<>();
        start.accept(new WifiManager.LocalOnlyHotspotCallback() {
            private WifiManager.LocalOnlyHotspotReservation mine;

            @Override
            public void onStarted(WifiManager.LocalOnlyHotspotReservation hotspot) {
                mine = hotspot;
                if (!result.complete(hotspot)) {
                    hotspot.close();
                }
            }

            @Override
            public void onStopped() {
                if (mine != null && mine == reservation) {
                    reservation = null;
                    gone();
                }
            }

            @Override
            public void onFailed(int reason) {
                result.complete(reason);
            }
        });
        try {
            return result.get(CALL_WAIT_S, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            result.complete(null);
            return "no answer";
        }
    }

    private static Object watchSoftAp(WifiManager wifi) {
        try {
            Class<?> type = Class.forName("android.net.wifi.WifiManager$SoftApCallback");
            Object callback = Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (self, method, args) -> {
                switch (method.getName()) {
                    case "equals":
                        return self == args[0];
                    case "hashCode":
                        return System.identityHashCode(self);
                    case "toString":
                        return "livi-ap";
                    case "onInfoChanged":
                        try {
                            Object info = args[0];
                            if (info instanceof List) {
                                List<?> infos = (List<?>) info;
                                info = infos.isEmpty() ? null : infos.get(0);
                            }
                            if (info != null) {
                                apFrequency = (int) info.getClass().getMethod("getFrequency").invoke(info);
                            }
                        } catch (ReflectiveOperationException | RuntimeException e) {
                            Log.w(TAG, "[ap] no frequency from Android: " + e);
                        }
                        return null;
                    default:
                        return null;
                }
            });
            Method register = WifiManager.class.getMethod(
                    "registerLocalOnlyHotspotSoftApCallback", Executor.class, type);
            register.invoke(wifi, (Executor) local::post, callback);
            return callback;
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "[ap] no access point details from Android: " + e);
            return null;
        }
    }

    private static Set<String> ipv4() throws SocketException {
        Set<String> found = new HashSet<>();
        for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (InetAddress address : Collections.list(net.getInetAddresses())) {
                if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                    found.add(net.getName() + "/" + address.getHostAddress());
                }
            }
        }
        return found;
    }

    private static String added(Set<String> before) throws SocketException {
        for (String entry : ipv4()) {
            if (!before.contains(entry)) {
                return entry.substring(0, entry.indexOf('/'));
            }
        }
        return null;
    }

    private static void gone() {
        String[] was = granted;
        if (was == null) {
            return;
        }
        granted = null;
        Log.w(TAG, "[ap] " + was[1] + " stopped");
        stopped();
    }

    private static void watch(Activity activity) {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                WifiP2pInfo info = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ? intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO, WifiP2pInfo.class)
                        : intent.getParcelableExtra(WifiP2pManager.EXTRA_WIFI_P2P_INFO);
                if (info != null && !info.groupFormed) {
                    manager.requestGroupInfo(channel, group -> {
                        if (group == null) {
                            gone();
                        }
                    });
                }
            }
        };
        IntentFilter filter = new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            activity.registerReceiver(receiver, filter);
        }
    }

    private static boolean p2pReady() throws Exception {
        if (Build.VERSION.SDK_INT < 29) {
            // createGroup reports the actual state through its existing callback.
            return true;
        }
        return P2pApi29.ready();
    }

    private static final class P2pApi29 {
        static boolean ready() throws Exception {
        long deadline = System.currentTimeMillis() + GROUP_WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            CompletableFuture<Integer> state = new CompletableFuture<>();
            manager.requestP2pState(channel, state::complete);
            if (state.get(CALL_WAIT_S, TimeUnit.SECONDS) == WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                return true;
            }
            Thread.sleep(POLL_MS);
        }
        return false;
            }
    }

    private static int create(WifiP2pConfig config) throws Exception {
        int refused = DONE;
        for (int i = 0; i < TRIES; i++) {
            refused = call(done -> manager.createGroup(channel, config, done));
            if (refused != WifiP2pManager.BUSY) {
                return refused;
            }
            Thread.sleep(GROUP_WAIT_MS / TRIES);
        }
        return refused;
    }

    private static int call(Consumer<WifiP2pManager.ActionListener> action) throws Exception {
        CompletableFuture<Integer> result = new CompletableFuture<>();
        action.accept(new WifiP2pManager.ActionListener() {
            @Override
            public void onSuccess() {
                result.complete(DONE);
            }

            @Override
            public void onFailure(int reason) {
                result.complete(reason);
            }
        });
        return result.get(CALL_WAIT_S, TimeUnit.SECONDS);
    }

    private static int legacyGroup() throws Exception {
        CompletableFuture<Integer> done = new CompletableFuture<>();
        manager.createGroup(channel, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { done.complete(DONE); }
            @Override public void onFailure(int reason) { done.complete(reason); }
        });
        return done.get(CALL_WAIT_S, TimeUnit.SECONDS);
    }

    private static int groupFrequency(WifiP2pGroup group) {
        if (Build.VERSION.SDK_INT >= 29) {
            return group.getFrequency();
        }
        // Android 9 does not expose the channel. Zero means unknown.
        return 0;
    }

    private static WifiP2pGroup formed() throws Exception {
        long deadline = System.currentTimeMillis() + GROUP_WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            CompletableFuture<WifiP2pGroup> info = new CompletableFuture<>();
            manager.requestGroupInfo(channel, info::complete);
            WifiP2pGroup group = info.get(CALL_WAIT_S, TimeUnit.SECONDS);
            if (group != null && group.isGroupOwner() && group.getInterface() != null && (Build.VERSION.SDK_INT < 29 || groupFrequency(group) > 0)) {
                return group;
            }
            Thread.sleep(POLL_MS);
        }
        return null;
    }

    private static boolean addressed(String iface) throws InterruptedException {
        long deadline = System.currentTimeMillis() + GROUP_WAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            try {
                NetworkInterface net = NetworkInterface.getByName(iface);
                if (net != null && net.getInetAddresses().hasMoreElements()) {
                    return true;
                }
            } catch (SocketException e) {
                Log.w(TAG, "[ap] " + e);
            }
            Thread.sleep(POLL_MS);
        }
        return false;
    }

    private static boolean enabled(Activity activity, WifiManager wifi) throws InterruptedException {
        if (wifi.isWifiEnabled()) {
            return true;
        }
        activity.runOnUiThread(() -> activity.startActivity(new Intent(Settings.Panel.ACTION_WIFI)));
        return LiviActivity.awaited(wifi::isWifiEnabled);
    }

    private static boolean permitted(Activity activity) {
        for (String permission : PERMISSIONS) {
            if (activity.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }
}
