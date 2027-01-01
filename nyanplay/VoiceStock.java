package dev.univ.nyanplay;

import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.accessibility.AccessibilityManager;
import android.provider.Settings;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.util.Log;
import android.os.SystemClock;
import java.io.IOException;
import dev.univ.nyanui.NyanHome;
import java.util.function.BooleanSupplier;
import static android.content.pm.PackageManager.*;

/** Only this package. The launcher, audio platform, shared UID and other users are out of scope. */
final class VoiceStock {
    static final String PACKAGE="com.iflytek.cutefly.speechclient.hmi";
    static final String ORIGINAL="voice_stock_original";
    private static final String HINT="voice_stock_hint";
    private static final String MIC="voice_stock_mic";
    private static final String PENDING="voice_stock_pending";
    private static final String SERVICE="voice_stock_service";
    private static final String DETACHING="voice_stock_detaching";
    private static final String CLASS=PACKAGE+".MyAccessibilityService";
    private static final String SHORT=PACKAGE+"/.MyAccessibilityService", FULL=PACKAGE+"/"+CLASS;
    private static final String LIST=Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES;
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

    static boolean hintsHeld(Context app){
        return app.getSharedPreferences(PlaySettings.PREFERENCES,0).contains(HINT);
    }

    static boolean interrupted(SharedPreferences prefs){
        return prefs.getBoolean(DETACHING,false) || prefs.getBoolean(PENDING,false);
    }

    static boolean hasRecovery(SharedPreferences prefs){
        return prefs.contains(ORIGINAL) || prefs.contains(SERVICE) || prefs.contains(MIC) || prefs.contains(HINT);
    }

    private int registration(){
        String value=Settings.Secure.getString(app.getContentResolver(),LIST);
        if(value!=null)for(String id:value.split(":")){
            if(SHORT.equals(id))return 1;
            if(FULL.equals(id))return 2;
        }
        return 0;
    }

    private boolean bound(){
        AccessibilityManager manager=app.getSystemService(AccessibilityManager.class);
        for(AccessibilityServiceInfo info:manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)){
            android.content.pm.ServiceInfo service=info.getResolveInfo().serviceInfo;
            if(PACKAGE.equals(service.packageName) && CLASS.equals(service.name))return true;
        }
        return false;
    }

    // Only the two spellings of this component. Never persist or send a snapshot of
    // other services. Re-read inside the shell and abort if the list changed.
    static String serviceCommand(int user,int restore){
        String settings="settings --user "+user;
        String get=settings+" get secure "+LIST;
        String fail="echo 'VOICE {\"ok\":false}'; exit";
        return "if [ \"$(id -u)\" != 0 ]; then echo VOICE ROOT_REQUIRED; exit; fi\n"+
                "old=$("+get+") || { "+fail+"; }\n"+
                "set -f; IFS=:; next=; found=0\n"+
                "if [ \"$old\" != null ]; then for id in $old; do\n"+
                "case \"$id\" in "+SHORT+"|"+FULL+") found=1;; "+
                "*) next=\"${next}${next:+:}$id\";; esac\ndone; fi\n"+
                (restore==0?"[ \"$found\" = 1 ] || { "+fail+"; }\n":
                 "if [ \"$found\" = 1 ]; then echo 'VOICE {\"ok\":true}'; exit; fi\n"+
                 "next=\"${next}${next:+:}"+(restore==1?SHORT:FULL)+"\"\n")+
                "now=$("+get+") || { "+fail+"; }\n"+
                "[ \"$now\" = \"$old\" ] || { "+fail+"; }\n"+
                settings+" put secure "+LIST+" \"$next\" >/dev/null 2>&1 || exit 0\n"+
                "echo 'VOICE {\"ok\":true}'\n";
    }

    private void detach(BooleanSupplier valid)throws Exception{
        int initial=registration();
        if(initial!=0){
            if(!prefs.edit().putInt(SERVICE,prefs.getInt(SERVICE,initial)).putBoolean(DETACHING,true).commit())
                throw new IOException("Service journal unavailable");
            String result=DeviceShell.readData(app,serviceCommand(app.getApplicationInfo().uid/100000,0),"VOICE",12,valid);
            if(!"{\"ok\":true}".equals(result)){
                if("CANCELLED".equals(result) || "ROOT_REQUIRED".equals(result) || "{\"ok\":false}".equals(result)){
                    if(!prefs.edit().remove(DETACHING).remove(SERVICE).commit())throw new IOException("Service journal retained");
                }
                throw new IOException("ROOT_REQUIRED".equals(result)?"Stock access denied":"Stock service not detached");
            }
            if(!prefs.edit().remove(DETACHING).commit())throw new IOException("Service journal retained");
        }
        // PackageManager must still expose the component while Android unbinds it.
        long until=SystemClock.elapsedRealtime()+3000;
        while(valid.getAsBoolean() && bound()){
            if(SystemClock.elapsedRealtime()>=until)throw new IOException("Stock service not detached");
            SystemClock.sleep(150);
        }
        if(registration()!=0)throw new IOException("Stock service not detached");
    }

    // 281RU SDKLoader registers this receiver in the persistent process.
    // Wait on the voice worker for dispatch, not an acknowledgement of PCM release.
    private void signal(String notification)throws Exception{
        Intent intent=new Intent("com.njda.carplay.broadcast").setPackage(PACKAGE)
                .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY)
                .putExtra("notification",notification);
        CountDownLatch dispatched=new CountDownLatch(1);
        app.sendOrderedBroadcast(intent,null,new BroadcastReceiver(){
            @Override public void onReceive(Context context,Intent result){dispatched.countDown();}
        },null,0,null,null);
        if(!dispatched.await(1500,TimeUnit.MILLISECONDS))throw new IOException("Stock notification timed out");
    }

    boolean take(BooleanSupplier valid)throws Exception{
        if(!valid.getAsBoolean())return false;
        if(prefs.getBoolean(DETACHING,false))throw new IOException("Service operation unresolved");
        int previous=state();
        if(previous<0)return false;
        if(prefs.contains(HINT))NyanHome.holdHints(true);
        // 1.15.38 disabled our stock package before hiding the PGS hint.
        // PixieService cannot resolve while disabled. Only undo our own
        // completed change once, never enable a user-disabled package.
        if(previous==COMPONENT_ENABLED_STATE_DISABLED_USER && prefs.contains(ORIGINAL)
                && prefs.contains(MIC) && !prefs.contains(HINT) && !interrupted(prefs)){
            restorePackage();
            if(!valid.getAsBoolean())return false;
            previous=state();
            if(previous<0)return false;
        }
        detach(valid);
        if(!valid.getAsBoolean())return false;
        boolean disabled=previous==COMPONENT_ENABLED_STATE_DISABLED_USER ||
                previous==COMPONENT_ENABLED_STATE_DISABLED || previous==COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED;
        if(!disabled){
            if(!prefs.edit().putBoolean(HINT,true).commit())throw new IOException("Hint journal unavailable");
            // GONE actually shows the text window unless SDKLoader has
            // already seen foreground. mic_request sends GONE a second time.
            NyanHome.holdHints(true);
            signal("foreground");
            // SDKLoader registers late during startup. A completed broadcast
            // can have had no listener. Reassert once before the microphone.
            if(!valid.getAsBoolean())return false;
            signal("foreground");
        }
        if(!prefs.contains(MIC) && !prefs.edit().putBoolean(MIC,true).commit())
            throw new IOException("Microphone journal unavailable");
        if(!valid.getAsBoolean())return false;
        signal("mic_request");
        if(!valid.getAsBoolean())return false;
        // A final foreground goes through SDKLoader's main thread after
        // mic_request queued PixieService. This is not a window visibility ACK.
        if(!disabled){
            signal("foreground");
            if(!valid.getAsBoolean())return false;
        }
        if(state()!=previous)throw new IOException("Stock state changed");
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
        if(registration()!=0 || bound())throw new IOException("Stock service not detached");
        return !"OK".equals(reply);
    }

    void restore()throws Exception {
        try{
            boolean restoring=prefs.contains(ORIGINAL) || prefs.contains(SERVICE);
            restorePackage();
            restoreService();
            if(restoring && PhoneWindowService.visible())VoiceHints.attach(app);
        }finally{
            try{
                if(prefs.contains(MIC)){
                    signal("mic_release");
                    if(!prefs.edit().remove(MIC).commit())throw new IOException("Microphone journal retained");
                }
            }finally{
                if(prefs.contains(HINT) && !prefs.contains(ORIGINAL)){
                    // Visible pages already send background on departure.
                    NyanHome.holdHints(false);
                    boolean visible=NyanHome.visible() || PhoneWindowService.visible();
                    if(visible)signal("foreground");
                    signal(NyanHome.visible() || PhoneWindowService.visible()?"foreground":"background");
                    if(!prefs.edit().remove(HINT).commit())throw new IOException("Hint journal retained");
                }
            }
        }
    }

    private void restoreService()throws Exception{
        int service=prefs.getInt(SERVICE,0);
        if(service==0)return;
        if(prefs.getBoolean(DETACHING,false) && registration()!=0){
            // A timed-out settings write may still arrive after the transport failed.
            long until=SystemClock.elapsedRealtime()+12000;
            do{SystemClock.sleep(300);}while(registration()!=0 && SystemClock.elapsedRealtime()<until);
            if(registration()!=0){
                if(!prefs.edit().remove(DETACHING).commit())throw new IOException("Service journal retained");
                throw new IOException("Service operation unresolved");
            }
        }
        if(registration()==0){
            DeviceShell.readData(app,serviceCommand(app.getApplicationInfo().uid/100000,service),"VOICE",12,()->true);
            if(registration()==0)throw new IOException("Service restore not confirmed");
        }
        if(!prefs.edit().remove(SERVICE).remove(DETACHING).commit())throw new IOException("Service journal retained");
    }

    private void restorePackage()throws Exception {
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
                restoreService();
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
