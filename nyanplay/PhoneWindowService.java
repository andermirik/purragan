package dev.univ.nyanplay;

import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Binder;
import android.os.IBinder;
import android.provider.Settings;
import android.util.Log;

// This process outlives the receiver if its native renderer dies. The binding is
// shared by visible CarPlay and Purragan pages, independently of music priority.
public final class PhoneWindowService extends Service {
    private static final java.util.concurrent.ExecutorService priorityWorker=
            java.util.concurrent.Executors.newSingleThreadExecutor(task->{
                Thread thread=new Thread(task,"nyan-bt-priority");
                thread.setDaemon(true);
                return thread;
            });
    private final Binder token = new Binder();
    private static final String BT_SOURCE_STATE="system.ca.btsource.state";
    private static final String BT_OWNED="bt_priority_owned", BT_PREVIOUS="bt_priority_previous";
    private boolean projecting,legacyProjection,localProjection;
    private long receiverProjection,latestProjection;
    private static volatile boolean projectionVisible;
    private static volatile long projectionEpoch,handoffSession;
    static boolean visible(){return projectionVisible;}
    static long projectionEpoch(){return projectionEpoch;}
    static long handoffSession(){return handoffSession;}
    private volatile boolean bluetoothSession;
    private final PhoneKey phoneKey=new PhoneKey();
    private final Binder stockSource=new StockSourceBinder(this,()->bluetoothSession);
    private volatile boolean ownsBtPriority;
    private volatile String previousBtPriority;
    private SharedPreferences preferences;
    private WifiAuto wifiAuto;
    private final SharedPreferences.OnSharedPreferenceChangeListener routeListener=(prefs,key)->{
        if(legacyProjection && ("wifi_audio".equals(key) || "carplay_voice".equals(key))) bluetoothPriority();
    };

    @Override public void onCreate() {
        super.onCreate();
        LocalWifiService.watch(this);
        preferences=getSharedPreferences(PlaySettings.PREFERENCES,MODE_PRIVATE);
        wifiAuto=new WifiAuto(this);
        // Wait for the first binding to establish the actual session. Restoring
        // here and immediately reacquiring onBind can pause an active BT stream.
        preferences.registerOnSharedPreferenceChangeListener(routeListener);
    }

    private void forgetBtPriority() {
        ownsBtPriority=false;
        previousBtPriority=null;
        if(!preferences.edit().remove(BT_OWNED).remove(BT_PREVIOUS).commit())
            Log.w("Purragan","Bluetooth music priority recovery state was not cleared");
    }

    private void bluetoothPriority() {
        String route=PlaySettings.audioRoute(this);
        boolean needed=bluetoothSession || (projecting && legacyProjection &&
                (PlaySettings.BLUETOOTH_AUDIO.equals(route) || PlaySettings.HYBRID.equals(route)));
        // A shared queue orders cleanup and acquisition across service instances.
        // Root access must never block Activity/Binder callbacks on the UI thread.
        priorityWorker.execute(()->applyBluetoothPriority(needed));
    }

    private String writePriority(String value,String expected) {
        try {Settings.System.putString(getContentResolver(),BT_SOURCE_STATE,value);}
        catch(RuntimeException denied) { /* Exact-key root fallback below. No permission grants. */ }
        String actual=Settings.System.getString(getContentResolver(),BT_SOURCE_STATE);
        if(java.util.Objects.equals(actual,value))return "OK";
        if(!java.util.Objects.equals(actual,expected))return "CONFLICT";
        // Prefixing distinguishes a missing setting from the literal string null.
        String before=expected==null?"":"VALUE:"+expected;
        String after=value==null?"":"VALUE:"+value;
        String query="read_current() { all=$(/system/bin/settings list system 2>/dev/null) || return 1; "
                +"printf '%s\\n' \"$all\" | /system/bin/sed -n 's/^system[.]ca[.]btsource[.]state=/VALUE:/p'; }\n";
        String change=value==null?"/system/bin/settings delete system "+BT_SOURCE_STATE:
                "/system/bin/settings put system "+BT_SOURCE_STATE+" "+DeviceShell.quote(value);
        String command=query+"current=$(read_current) || { printf 'NYAN_BT_PRIORITY {\"status\":\"UNCERTAIN\"}\\n'; exit 0; }\n"+
                "if [ \"$current\" = "+DeviceShell.quote(after)+" ]; then result=OK\n"+
                "elif [ \"$current\" != "+DeviceShell.quote(before)+" ]; then result=CONFLICT\n"+
                "else "+change+" >/dev/null 2>&1\n"+
                "if current=$(read_current) && [ \"$current\" = "+DeviceShell.quote(after)+" ]; then result=OK; else result=UNCERTAIN; fi\nfi\n"+
                "printf 'NYAN_BT_PRIORITY {\"status\":\"%s\"}\\n' \"$result\"";
        try {
            // Data mode does not repeat an already launched mutation via ADB.
            String result=DeviceShell.readData(this,command,"NYAN_BT_PRIORITY",20,()->true);
            if("{\"status\":\"CONFLICT\"}".equals(result))return "CONFLICT";
            if("{\"status\":\"OK\"}".equals(result) &&
                    java.util.Objects.equals(value,Settings.System.getString(getContentResolver(),BT_SOURCE_STATE)))return "OK";
        } catch(Exception unavailable) {Log.w("Purragan","Bluetooth priority root write unavailable");}
        return "UNCERTAIN";
    }

    private void applyBluetoothPriority(boolean needed) {
        ownsBtPriority=preferences.getBoolean(BT_OWNED,false);
        previousBtPriority=preferences.getString(BT_PREVIOUS,null);
        try {
            if(needed) {
                String previous=Settings.System.getString(getContentResolver(),BT_SOURCE_STATE);
                if(ownsBtPriority) {
                    if("1".equals(previous))return;
                    if(!java.util.Objects.equals(previous,previousBtPriority)){forgetBtPriority();return;}
                } else if("1".equals(previous))return; // Another source already owns this setting.
                if(!ownsBtPriority && !preferences.edit().putString(BT_PREVIOUS,previous).putBoolean(BT_OWNED,true).commit()) {
                    Log.w("Purragan","Bluetooth music priority original state was not saved");
                    return;
                }
                if(!ownsBtPriority)previousBtPriority=previous;
                // Keep the original even if the provider fails after accepting the write.
                ownsBtPriority=true;
                String result=writePriority("1",previous);
                if("CONFLICT".equals(result))forgetBtPriority();
                if(!"OK".equals(result)) {
                    Log.w("Purragan","Bluetooth music priority was not confirmed");
                }
            } else if(ownsBtPriority) {
                if(!"1".equals(Settings.System.getString(getContentResolver(),BT_SOURCE_STATE))) {
                    forgetBtPriority(); // Preserve a later change by the stock source owner.
                    return;
                }
                if("OK".equals(writePriority(previousBtPriority,"1"))) {
                    forgetBtPriority();
                } else Log.w("Purragan","Bluetooth music priority restore was not confirmed");
            }
        } catch(RuntimeException denied) {
            Log.w("Purragan","Bluetooth music priority "+denied.getClass().getSimpleName());
        }
    }

    // CommonService can restart after the initial bind. Re-send visibility on
    // voice-channel open, including a late overlay queued by the phone service.
    private static final String HFP_AUDIO="android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED";
    private final android.os.Handler windows=new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean watchingVoice;
    private final Runnable reassert=()->{if(projecting)notifyWindows(true);};
    private final android.content.BroadcastReceiver voice=new android.content.BroadcastReceiver(){
        @Override public void onReceive(android.content.Context context,Intent intent){
            if(!projecting || !HFP_AUDIO.equals(intent.getAction()))return;
            windows.removeCallbacks(reassert);
            if(intent.getIntExtra(android.bluetooth.BluetoothProfile.EXTRA_STATE,-1)==2){
                notifyWindows(true);
                windows.postDelayed(reassert,500);
            }
        }
    };

    private void notifyWindows(boolean visible){
        dev.univ.nyanui.NyanHome.phoneWindows(this,visible);
    }

    private final Runnable repeatHint=()->{
        if(projecting)dev.univ.nyanui.NyanHome.notifyHint(this,true);
    };
    private void projection(boolean visible) {
        if(projecting==visible)return;
        projecting=visible;
        projectionVisible=visible;
        projectionEpoch++;
        windows.removeCallbacks(repeatHint);
        if(visible){
            // SDKLoader can register after the Activity resumes. Its first
            // foreground also queues GONE before updating the CarPlay flag.
            repeatHint.run();
            VoiceHints.attach(this);
            windows.postDelayed(repeatHint,500);
            windows.postDelayed(repeatHint,2500);
        }else if(!dev.univ.nyanui.NyanHome.visible() && !VoiceStock.hintsHeld(this)){
            dev.univ.nyanui.NyanHome.notifyHint(this,false);
        }
        if(visible){
            try{
                registerReceiver(voice,new android.content.IntentFilter(HFP_AUDIO),android.Manifest.permission.BLUETOOTH,null);
                watchingVoice=true;
            }catch(SecurityException denied){Log.w("Purragan","Voice channel notifications unavailable");}
        }else{
            windows.removeCallbacks(reassert);
            if(watchingVoice){unregisterReceiver(voice);watchingVoice=false;}
        }
        notifyWindows(visible);
    }

    private void binding(Intent intent,boolean active) {
        String action=intent==null?null:intent.getAction();
        if(dev.univ.nyanui.NyanHome.WIFI_SESSION.equals(action)) {
            wifiAuto.session(active);
        } else if(dev.univ.nyanui.NyanHome.BLUETOOTH_SESSION.equals(action)) {
            bluetoothSession=active;
            if(active)phoneKey.start(this,priorityWorker);
            else phoneKey.stop();
            bluetoothPriority();
        } else {
            long session=dev.univ.nyanui.NyanHome.PHONE_WINDOWS.equals(action)
                    ?intent.getLongExtra(dev.univ.nyanui.NyanHome.HANDOFF_SESSION,0):0;
            if(session>0){
                // The receiver binds with a unique data URI so Android cannot reuse
                // a previous Intent's extras. Local windows also bind without a token.
                if(active){
                    if(session<=latestProjection && receiverProjection!=session)return;
                    if(receiverProjection!=session){latestProjection=session;receiverProjection=session;handoffSession=session;projectionEpoch++;}
                }else if(receiverProjection==session){receiverProjection=0;handoffSession=0;projectionEpoch++;}
                else return; // A late unbind from the previous receiver must not clear the new one.
            }else{
                localProjection=active;
                legacyProjection=action==null;
            }
            projection(localProjection || receiverProjection!=0);
            // Explicit window bindings never infer the absence of a BT session:
            // Android may reconnect these two bindings in either order.
            if(legacyProjection)bluetoothPriority();
        }
    }

    @Override public IBinder onBind(Intent intent) {
        binding(intent,true);
        return intent!=null && dev.univ.nyanui.NyanHome.BLUETOOTH_SESSION.equals(intent.getAction())
                ?stockSource:token;
    }

    @Override public boolean onUnbind(Intent intent) {
        binding(intent,false);
        return true;
    }

    @Override public void onRebind(Intent intent) {
        binding(intent,true);
    }

    @Override public void onDestroy() {
        wifiAuto.close();
        phoneKey.stop();
        bluetoothSession=false;
        localProjection=false;
        if(receiverProjection!=0){receiverProjection=0;handoffSession=0;projectionEpoch++;}
        projection(false);
        bluetoothPriority();
        preferences.unregisterOnSharedPreferenceChangeListener(routeListener);
        super.onDestroy();
    }
}
