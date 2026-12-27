// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.SharedPreferences;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import java.util.List;

final class PhoneWifi {
    private final WifiManager wifi;
    private final SharedPreferences prefs;
    private int selected=-1;

    PhoneWifi(WifiManager wifi, SharedPreferences prefs) {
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
            if(id==prefs.getInt("created",-1) && prefs.getBoolean("changed",false)) {
                target.networkId=id;
                if(wifi.updateNetwork(target)<0) return false;
                prefs.edit().putBoolean("changed",false).apply();
            }
            break;
        }
        if(id<0) {
            if(selected>=0) return false;
            id=wifi.addNetwork(target);
            if(id<0) return false;
            prefs.edit().putInt("created",id).putBoolean("changed",false).apply();
        }
        selected=id;
        return wifi.enableNetwork(id,true);
    }
}
