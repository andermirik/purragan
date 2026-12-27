// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.Activity;
import dev.univ.nyanui.NyanDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;

import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

// The system owns ap0. Never close its tethering session or create a second AP.
final class CarHotspot {
    private static volatile String[] session;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static volatile boolean watching;
    private static int missing;
    private static long lastRecovery;

    static synchronized void recover(Activity activity) {
        if(activity.isDestroyed() || activity.isFinishing() || !LiviHotspot.preferCarAp
                || activity.getIntent().getBooleanExtra("iphone_hotspot_test",false))return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(lastRecovery!=0 && now-lastRecovery<25000)return;
        try {
            activity.startForegroundService(new android.content.Intent()
                    .setClassName("dev.univ.nyanplay","dev.univ.nyanplay.LocalWifiService")
                    .putExtra("recover",true));
            lastRecovery=now;
        } catch(RuntimeException denied) {
            android.util.Log.w("PURRAGAN","AP recovery service "+denied.getClass().getSimpleName());
        }
    }

    static boolean present() {
        try {
            NetworkInterface net = NetworkInterface.getByName("ap0");
            if (net != null && net.isUp()) {
                for (java.net.InetAddress address : Collections.list(net.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) return true;
                }
            }
        } catch (SocketException ignored) {}
        return false;
    }

    static EditText field(Activity a, String hint, boolean secret) {
        EditText text = new EditText(a);
        text.setHint(hint);
        text.setSingleLine(true);
        text.setSaveEnabled(false);
        text.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        text.setInputType(InputType.TYPE_CLASS_TEXT | (secret ?
                InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        return text;
    }

    private static void prompt(Activity a, CompletableFuture<String[]> response) {
        if (a.isFinishing() || a.isDestroyed() || response.isDone()) {
            response.complete(null);
            return;
        }
        EditText name = field(a, "Название сети Wi-Fi", false);
        EditText pass = field(a, "Пароль точки доступа", true);
        NyanDialog dialog = new NyanDialog(a, "Сеть автомобиля",
                "Введите данные точки Wi-Fi. PURRAGAN запомнит сеть на этом устройстве.");
        dialog.field(name);
        dialog.field(pass);
        dialog.action("Отмена",false,dialog::cancel);
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d -> {
            pass.getText().clear();
            response.complete(null);
        });
        dialog.action("Подключить",true,()->{
            String ssid = name.getText().toString();
            String psk = pass.getText().toString();
            if (ssid.isEmpty() || ssid.getBytes(StandardCharsets.UTF_8).length > 32) {
                name.setError("Проверь название сети");
                return;
            }
            if (psk.length() < 8 || psk.length() > 63) {
                pass.setError("Пароль WPA2 должен содержать от 8 до 63 символов");
                return;
            }
            response.complete(new String[]{ssid, psk});
            dialog.dismiss();
        });
        dialog.show();
        response.whenComplete((v,e) -> ui.post(() -> {
            if (!a.isDestroyed() && dialog.isShowing()) dialog.dismiss();
        }));
    }

    static String[] askNetwork(Activity activity) throws Exception {
        CompletableFuture<String[]> response = new CompletableFuture<>();
        ui.post(() -> prompt(activity, response));
        try {
            return response.get(180, TimeUnit.SECONDS);
        } finally {
            response.complete(null);
        }
    }

    static void forgetSession() {
        session = null;
    }

    // Called on the receiver worker thread. A channel hint expires with its AP.
    static String[] attach(Activity activity) throws Exception {
        if (session != null && present()) return session;
        session = null;
        if (!present()) return null;
        android.content.Context context = activity.getApplicationContext();
        String[] pair = CarNetwork.CAR.read(context);
        String[] current=systemNetwork(activity);
        if(current==null && pair!=null && "Purragan".equals(activity.getIntent().getStringExtra("tether_ssid")))
            current=new String[]{"Purragan",pair[1]};
        if(current!=null && (pair==null || !java.util.Arrays.equals(current,pair))) {
            if(CarNetwork.CAR.save(context,current[0],current[1]))pair=current;
            else {
                pair=current;
                android.util.Log.w("PURRAGAN","AP profile changed but could not be saved");
            }
        }
        if (pair == null) {
            pair = askNetwork(activity);
            if (pair == null || !present()) return null;
            if (!CarNetwork.CAR.save(context, pair[0], pair[1])) {
                ui.post(() -> android.widget.Toast.makeText(context,
                    "Сеть доступна только до закрытия приложения", android.widget.Toast.LENGTH_LONG).show());
            }
        }
        if (!present()) return null;
        int ch = activity.getIntent().getIntExtra("tether_channel", 0);
        activity.getIntent().removeExtra("tether_channel");
        int mhz = ch >= 36 && ch <= 165 ? 5000 + 5 * ch : 0;
        session = new String[]{"ap0", pair[0], pair[1], Integer.toString(mhz)};
        return session;
    }

    private static String[] systemNetwork(Activity activity) {
        try {
            android.net.wifi.WifiManager wifi=activity.getSystemService(android.net.wifi.WifiManager.class);
            Object config=android.net.wifi.WifiManager.class.getMethod("getWifiApConfiguration").invoke(wifi);
            if(config==null)return null;
            String ssid=(String)config.getClass().getField("SSID").get(config);
            String psk=(String)config.getClass().getField("preSharedKey").get(config);
            if(ssid==null || ssid.isEmpty() || psk==null || psk.length()<8)return null;
            return new String[]{ssid,psk};
        } catch(ReflectiveOperationException|RuntimeException denied) {
            android.util.Log.w("PURRAGAN","AP profile unavailable "+denied.getClass().getSimpleName());
            return null;
        }
    }

    private static final Runnable monitor = new Runnable() {
        @Override public void run() {
            if (!watching) return;
            if (present()) {
                missing=0;
                ui.postDelayed(this, 3000);
            } else if(++missing<2) {
                ui.postDelayed(this,750);
            } else {
                watching = false;
                session = null;
                LiviHotspot.carApLost();
            }
        }
    };
    static void watch() {
        missing=0;
        watching = true;
        ui.removeCallbacks(monitor);
        ui.postDelayed(monitor, 3000);
    }
    static void detach() {
        watching = false;
        ui.removeCallbacks(monitor);
    }
}
