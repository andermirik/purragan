package dev.univ.nyanplay;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Settings;
import dev.univ.nyanui.NyanHome;

// Temporary override of the saved CarPlay Wi-Fi scenario, owned by LocalWifiService.
final class InternetSession {
    private static SharedPreferences store(Context c){return c.getSharedPreferences("internet_session",0);}
    private static int boot(Context c){return Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);}
    static boolean active(Context c){int b=boot(c);return b>=0 && store(c).getInt("boot",-2)==b && store(c).getBoolean("active",false);}
    static boolean active(Context c,boolean value){
        SharedPreferences prefs=store(c);
        int previousBoot=prefs.getInt("boot",-2);
        boolean previous=prefs.getBoolean("active",false),previousReady=prefs.getBoolean("ready",false);
        if(prefs.edit().putInt("boot",boot(c)).putBoolean("active",value).putBoolean("ready",false).commit())return true;
        // A failed disk write must not drop an existing in-memory safety hold.
        prefs.edit().putInt("boot",previousBoot).putBoolean("active",previous).putBoolean("ready",previousReady).apply();
        return false;
    }
    static boolean ready(Context c){return active(c) && store(c).getBoolean("ready",false);}
    static boolean ready(Context c,boolean ready){return store(c).edit().putBoolean("ready",ready).commit();}
    static void status(Context c,String status){store(c).edit().putString("status",status).apply();}
    static String status(Context c){return store(c).getString("status","CarPlay приостановлен. Подключите точку iPhone.");}
    static void request(Context c,boolean enter,boolean open){
        c.startForegroundService(new Intent(c,LocalWifiService.class)
                .putExtra(NyanHome.INTERNET_ACTION,enter?"enter":"exit").putExtra(NyanHome.INTERNET_RETURN,open));
    }
    static void open(Context c){
        c.startActivity(new Intent().setClassName("dev.fio.livi","dev.fio.livi.PhoneJoin")
                .putExtra(NyanHome.INTERNET_ONLY,true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                        |(c instanceof android.app.Activity?0:Intent.FLAG_ACTIVITY_NEW_TASK)));
    }
}
