package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.accessibility.AccessibilityManager;
import android.os.SystemClock;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import static android.content.pm.PackageManager.*;

/** Only this package. The launcher, audio platform, shared UID and other users are out of scope. */
final class VoiceStock {
    static final String PACKAGE="com.iflytek.cutefly.speechclient.hmi";
    static final String ORIGINAL="voice_stock_original";
    private static final String PENDING="voice_stock_pending";
    private final Context app;
    private final SharedPreferences prefs;
    private final PackageManager pm;

    VoiceStock(Context app){
        this.app=app;
        prefs=app.getSharedPreferences(PlaySettings.PREFERENCES,0);
        pm=app.getPackageManager();
    }

    private int state()throws Exception{
        try{return pm.getApplicationEnabledSetting(PACKAGE);}
        catch(IllegalArgumentException absent){
            try{pm.getApplicationInfo(PACKAGE, MATCH_DISABLED_COMPONENTS);}
            catch(PackageManager.NameNotFoundException missing){return -1;}
            throw absent;
        }
    }

    private void clearPending()throws IOException{
        if(!prefs.edit().remove(PENDING).commit())throw new IOException("Recovery journal unavailable");
    }

    boolean take(BooleanSupplier valid)throws Exception{
        if(!valid.getAsBoolean())return false;
        int previous=state();
        if(previous<0)return false;
        boolean disabled=previous==COMPONENT_ENABLED_STATE_DISABLED_USER ||
                previous==COMPONENT_ENABLED_STATE_DISABLED || previous==COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
        String reply;
        if(!disabled){
            if(previous!=COMPONENT_ENABLED_STATE_ENABLED && previous!=COMPONENT_ENABLED_STATE_DEFAULT)
                throw new IOException("Unexpected stock state");
            // A previous binding may have dispatched a disable that is still in flight.
            // Leave its journal intact for restore() instead of sending a second request.
            if(prefs.getBoolean(PENDING,false))throw new IOException("Package operation unresolved");
            if(!prefs.edit().putInt(ORIGINAL,previous).putBoolean(PENDING,true).commit())
                throw new IOException("Recovery journal unavailable");
            if(!valid.getAsBoolean()){
                clearPending(); // No shell call was made. Keep ORIGINAL for restore().
                return false;
            }
            reply=change("disable-user",true,valid);
            boolean applied=state()==COMPONENT_ENABLED_STATE_DISABLED_USER;
            if(applied || !"UNCERTAIN".equals(reply))clearPending();
            if(!applied || "FAILED".equals(reply) || "ROOT_REQUIRED".equals(reply))
                throw new IOException("ROOT_REQUIRED".equals(reply)?"Stock access denied":"Stock disable not confirmed");
        }else reply=change(null,true,valid);
        // Persistent firmware can keep the process alive even after the package is
        // disabled. A competing accessibility binding, however, cannot be shared.
        AccessibilityManager manager=app.getSystemService(AccessibilityManager.class);
        long until=SystemClock.elapsedRealtime()+3000;
        while(valid.getAsBoolean()){
            boolean competitor=false;
            for(AccessibilityServiceInfo service:manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK))
                if(PACKAGE.equals(service.getResolveInfo().serviceInfo.packageName))competitor=true;
            if(!competitor)return !"OK".equals(reply);
            if(SystemClock.elapsedRealtime()>=until)throw new IOException("Stock key still bound");
            SystemClock.sleep(150);
        }
        return false;
    }

    void restore()throws Exception {
        if(!prefs.contains(ORIGINAL))return;
        int previous=prefs.getInt(ORIGINAL,-1);
        int current=state();
        // The adb transport can time out before PackageManager applies the request.
        // Leave the journal on disk while reconciling, including across process death.
        if(current==previous && prefs.getBoolean(PENDING,false)){
            long until=SystemClock.elapsedRealtime()+12000;
            do{
                SystemClock.sleep(300);
                current=state();
            }while(current==previous && SystemClock.elapsedRealtime()<until);
            if(current==previous){
                // Keep ORIGINAL until a subsequent explicit recovery or app start.
                if(!prefs.edit().remove(PENDING).commit())Log.w("Purragan","Voice recovery pending");
                throw new IOException("Package operation unresolved");
            }
        }
        if(current==COMPONENT_ENABLED_STATE_DISABLED_USER){
            if(previous!=COMPONENT_ENABLED_STATE_DEFAULT && previous!=COMPONENT_ENABLED_STATE_ENABLED)
                throw new IOException("Unknown prior stock state");
            change(previous==COMPONENT_ENABLED_STATE_DEFAULT?"default-state":"enable",false,()->true);
            if(state()!=previous)throw new IOException("Stock restore not confirmed");
        }
        // Never re-enable a package which another owner has explicitly disabled.
        if(!prefs.edit().remove(ORIGINAL).remove(PENDING).commit())throw new IOException("Recovery journal retained");
    }

    private String change(String operation,boolean stop,BooleanSupplier valid)throws Exception{
        // Android 9's pm set-enabled handler passes USER_CURRENT (-2) straight
        // through to PackageManager. Resolve the numeric user of this app instead.
        int user=app.getApplicationInfo().uid/100000;
        String script="if [ \"$(id -u)\" != 0 ]; then echo VOICE ROOT_REQUIRED; exit; fi\n";
        if(operation!=null)script+="pm "+operation+" --user "+user+" "+PACKAGE+
                " >/dev/null 2>&1 || { echo 'VOICE {\"ok\":false}'; exit; }\n";
        // Never force-stop: STOPPED would survive re-enabling. Never target UID 1000.
        if(stop)script+="command -v pidof >/dev/null || { echo 'VOICE {\"resident\":true}'; exit; }\n"+
                "i=0; while pidof "+PACKAGE+" >/dev/null; do "+
                "if [ $i -ge 10 ]; then echo 'VOICE {\"resident\":true}'; exit; fi; i=$((i+1)); sleep 0.2; done\n";
        String result=DeviceShell.readData(app,script+"echo 'VOICE {\"ok\":true}'\n","VOICE",12,valid);
        if("{\"ok\":true}".equals(result))return "OK";
        if("{\"resident\":true}".equals(result))return "RESIDENT";
        if("ROOT_REQUIRED".equals(result))return result;
        if("CANCELLED".equals(result))return "FAILED"; // DeviceShell cancelled before dispatch.
        Log.w("Purragan","Voice package change unconfirmed");
        return "{\"ok\":false}".equals(result)?"FAILED":"UNCERTAIN";
    }
}
