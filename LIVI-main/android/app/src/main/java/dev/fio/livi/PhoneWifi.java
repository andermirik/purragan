// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.SharedPreferences;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import java.util.List;

final class PhoneWifi {
    private final WifiManager wifi;
    private final SharedPreferences prefs;
    private final boolean internet;
    private int selected=-1;
    private boolean androidPassword;

    // A profile may be selected for CarPlay or temporary internet access.
    // Keep ownership across A -> B -> A, without storing names or passwords.
    private static String key(String ssid) {
        return "network."+java.util.UUID.nameUUIDFromBytes(ssid.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    static void changed(SharedPreferences prefs,String ssid) {
        String key=key(ssid);
        if(prefs.getInt(key,-1)>=0)prefs.edit().putBoolean(key+".changed",true).apply();
    }

    boolean androidPassword(){return androidPassword;}

    PhoneWifi(WifiManager wifi, SharedPreferences prefs,boolean internet) {
        this.internet=internet;
        this.wifi=wifi;
        this.prefs=prefs;
    }

    static String quoted(String value) { return "\"" + value + "\""; }

    static boolean protectedNetwork(WifiManager wifi,int id,String ssid) {
        List<WifiConfiguration> saved=wifi.getConfiguredNetworks();
        if(id<0 || saved==null) return false;
        for(WifiConfiguration config:saved) {
            if(config.networkId==id && quoted(ssid).equals(config.SSID)
                    && config.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_PSK)) return true;
        }
        return false;
    }

    boolean select(String ssid, String password) {
        androidPassword=false;
        String key=key(ssid);
        List<WifiConfiguration> saved=wifi.getConfiguredNetworks();
        if(saved==null) return false;
        WifiConfiguration target=new WifiConfiguration();
        target.SSID=quoted(ssid);
        target.preSharedKey=quoted(password);
        target.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
        int id=-1;
        for(WifiConfiguration config:saved) {
            if(!target.SSID.equals(config.SSID)) continue;
            if(!config.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_PSK)) continue;
            id=config.networkId;
            if(id<0) return false;
            // The old single "created" ID cannot establish ownership after
            // Android reassigns IDs. Allow connecting, never write its key.
            if(id!=prefs.getInt(key,-1)) {
                androidPassword=true;
            } else if(prefs.getBoolean(key+".changed",false)
                    || prefs.getBoolean(key+".internet",false)!=internet) {
                target.networkId=id;
                if(wifi.updateNetwork(target)!=id) {androidPassword=true;return false;}
                prefs.edit().putBoolean(key+".changed",false).putBoolean(key+".internet",internet).apply();
            }
            break;
        }
        if(id<0) {
            if(selected>=0) return false;
            id=wifi.addNetwork(target);
            if(id<0) return false;
            prefs.edit().putInt(key,id).putBoolean(key+".changed",false).putBoolean(key+".internet",internet).apply();
        }
        selected=id;
        return wifi.enableNetwork(id,true);
    }
}
