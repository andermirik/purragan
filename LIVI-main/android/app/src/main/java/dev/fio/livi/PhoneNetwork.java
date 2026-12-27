// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;

final class PhoneNetwork {
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static Runnable monitor;

    private record Link(Network network, String iface, String ssid,
                        int frequency, InetAddress address) {}

    private static Link link(Context context) {
        WifiManager wifi = context.getSystemService(WifiManager.class);
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (wifi == null || manager == null || CarHotspot.present()) return null;

        WifiInfo info = wifi.getConnectionInfo();
        if (info == null) return null;
        int mhz = info.getFrequency();
        String ssid = info.getSSID();
        if (mhz < 5000 || mhz >= 5900 || ssid == null || ssid.isEmpty()
                || WifiManager.UNKNOWN_SSID.equals(ssid)) return null;
        if (ssid.length() > 1 && ssid.startsWith("\"") && ssid.endsWith("\"")) {
            ssid = ssid.substring(1, ssid.length() - 1);
        }

        if (!PhoneWifi.protectedNetwork(wifi,info.getNetworkId(),ssid)) return null;
        Link result = null;
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            LinkProperties props = manager.getLinkProperties(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || props == null || props.getInterfaceName() == null) continue;
            for (LinkAddress local : props.getLinkAddresses()) {
                InetAddress address = local.getAddress();
                if (address instanceof Inet4Address && address.isSiteLocalAddress()) {
                    if (result != null) return null;
                    result = new Link(network, props.getInterfaceName(), ssid, mhz, address);
                }
            }
        }
        return result;
    }

    static String[] attach(Activity activity) throws Exception {
        Context context = activity.getApplicationContext();
        Link start = link(context);
        if (start == null) return null;
        String[] credentials = CarNetwork.PHONE.read(context);
        if (credentials == null || !start.ssid.equals(credentials[0])) return null;
        if (!start.equals(link(context))
                || !activity.getIntent().getBooleanExtra("iphone_hotspot_test", false)) return null;
        UI.post(() -> watch(activity, start));
        android.util.Log.i("Purragan", "Test network connected at " + start.frequency + " MHz");
        return new String[]{start.iface, start.ssid, credentials[1],
                Integer.toString(start.frequency), "wpa2-wpa3"};
    }

    private static void watch(Activity activity, Link initial) {
        stopWatching();
        monitor = new Runnable() {
            @Override public void run() {
                Link current;
                try { current=link(activity.getApplicationContext()); }
                catch (SecurityException denied) { current=null; }
                if (initial.equals(current)) {
                    UI.postDelayed(this, 3000);
                } else {
                    monitor = null;
                    new Thread(() -> {
                        LiviHotspot.phoneNetworkLost();
                        if (activity instanceof LiviActivity host) UI.post(host::retryPhone);
                    }, "nyanplay-link-lost").start();
                }
            }
        };
        UI.postDelayed(monitor, 3000);
    }

    private static void stopWatching() {
        if (monitor != null) UI.removeCallbacks(monitor);
        monitor = null;
    }

    static boolean ready(Context context, String ssid) {
        Link current = link(context);
        return current != null && current.ssid.equals(ssid);
    }

    // Internet does not inherit CarPlay's 5 GHz/private-IPv4 protocol constraints.
    static Network internetNetwork(Context context,String ssid) {
        WifiManager wifi=context.getSystemService(WifiManager.class);
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        if(wifi==null || manager==null || CarHotspot.present())return null;
        WifiInfo info=wifi.getConnectionInfo();
        if(info==null || !PhoneWifi.quoted(ssid).equals(info.getSSID())
                || !PhoneWifi.protectedNetwork(wifi,info.getNetworkId(),ssid))return null;
        Network result=null;
        for(Network network:manager.getAllNetworks()) {
            NetworkCapabilities caps=manager.getNetworkCapabilities(network);
            LinkProperties props=manager.getLinkProperties(network);
            if(caps==null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) || props==null)continue;
            boolean addressed=false;
            for(LinkAddress local:props.getLinkAddresses()) {
                InetAddress address=local.getAddress();
                addressed|=!address.isAnyLocalAddress() && !address.isLoopbackAddress() && !address.isLinkLocalAddress();
            }
            if(addressed) {
                if(result!=null)return null;
                result=network;
            }
        }
        return result;
    }

    static void detach() {
        UI.post(PhoneNetwork::stopWatching);
    }
}
