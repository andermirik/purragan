package dev.univ.nyanplay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Log;

// The car restores the preamps on SCO open. Listen for that edge, never poll in idle.
public final class HfpGainService extends Service {
    static final String KEY="hfp_boost";
    private static final String AUDIO="android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED";
    private static volatile boolean running;
    private static volatile String status="Служба не запущена";
    private final HandlerThread thread=new HandlerThread("nyan-hfp-gain");
    private Handler worker;
    private volatile int generation;
    private static volatile int owned;
    private static final String MASK="pga_owned", BOOT="pga_boot";
    private static int boot(Context c) {
        return android.provider.Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
    }
    private static int savedMask(Context c) {
        android.content.SharedPreferences prefs=c.getSharedPreferences(PlaySettings.PREFERENCES,MODE_PRIVATE);
        int mask=prefs.getInt(MASK,0)&3;
        if(mask==0)return 0;
        int session=boot(c);
        return session>=0 && session==prefs.getInt(BOOT,-1)?mask:0;
    }
    // A previous disable may have exhausted its ADB retries. Another MCU
    // profile can keep this service alive even with boost switched off.
    private static boolean restorePending(Context c) {
        return !boost(c) && (running?owned:savedMask(c))!=0;
    }
    private static void remember(Context c,int mask) {
        if(owned==mask)return;
        owned=mask;
        c.getSharedPreferences(PlaySettings.PREFERENCES,MODE_PRIVATE).edit()
                .putInt(MASK,mask).putInt(BOOT,boot(c)).apply();
    }
    static String manual(Context c,int channel,int before,int value,java.util.function.BooleanSupplier ready) {
        synchronized(AdbProbe.class) {
            String result=AdbProbe.microphone(channel,before,value,new ShellPassword(c)::read,ready);
            if(channel==0 || channel==1) {
                int[] actual=MicControls.parse(result);
                if(actual!=null && actual[channel]==value && result.startsWith("NYAN_MIC ok ")) {
                    remember(c,owned & ~(1<<channel));
                    status="Ручная настройка до следующего открытия HFP";
                }
            }
            return result;
        }
    }
    private boolean registered;
    private volatile int last=-1;

    static boolean boost(Context c) {
        return c.getSharedPreferences(PlaySettings.PREFERENCES,MODE_PRIVATE).getBoolean(KEY,true);
    }
    private static boolean enabled(Context c) {return boost(c) || HfpDsp.choice(c)!=0;}
    private static volatile boolean boosting;
    private MicGainMemory mcu;
    private static volatile int accepted=MicGain.NONE,voiceChoice;
    private static boolean required(Context c){return enabled(c) || MicGainMemory.wanted(c)!=MicGain.NONE;}
    private static boolean dspRecovery(Context c){
        return (!MicSession.active() || HfpDsp.choice(c)==0) && HfpDsp.pending(c);
    }
    static void sync(Context c){sync(c,false);}
    static void sync(Context c,boolean wake) {
        boolean repeat=wake && MicGainMemory.wanted(c)!=MicGain.NONE;
        if(!repeat && !restorePending(c) && required(c)==running && accepted==MicGainMemory.wanted(c)
                && !dspRecovery(c) && (!running || boosting==boost(c) && voiceChoice==HfpDsp.choice(c)))return;
        try { c.startForegroundService(new Intent(c,HfpGainService.class).putExtra("refresh_mcu",repeat)); }
        catch(RuntimeException e) {
            MicGainMemory.unavailable();
            status="Не удалось запустить службу HFP";
            Log.w("Purragan","HFP service "+e.getClass().getSimpleName());
        }
    }
    static String label(Context c) {
        return boost(c) || owned!=0?status:"При открытии голосового канала ГУ сбрасывает усиление до +24 дБ.";
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver() {
        public void onReceive(Context c,Intent intent) {
            if(!required(c))return;
            int state=intent.getIntExtra(BluetoothProfile.EXTRA_STATE,-1);
            if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                if(intent.getIntExtra(BluetoothAdapter.EXTRA_STATE,-1)!=BluetoothAdapter.STATE_OFF)return;
                state=0;
            }
            if((state==0 || state==2) && last!=state) {
                last=state;
                MicSession.bluetooth(state==2);
                if(state==2 && MicGainMemory.wanted(c)!=MicGain.NONE)mcu.schedule(600);
                if(enabled(c) || owned!=0 || HfpDsp.pending(c))schedule(state==2,false,0);
            }
        }
    };
    public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate() {
        super.onCreate();
        owned=savedMask(this);
        thread.start();
        worker=new Handler(thread.getLooper());
        mcu=new MicGainMemory(this,worker);
        String id="hfp_gain";
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(id,"Микрофон Bluetooth",NotificationManager.IMPORTANCE_LOW));
        startForeground(62,new Notification.Builder(this,id).setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Purragan").setContentText("Управление микрофоном").build());
        IntentFilter filter=new IntentFilter(AUDIO);
        filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
        registerReceiver(receiver,filter,android.Manifest.permission.BLUETOOTH,null);
        registered=true;
    }
    @Override public int onStartCommand(Intent intent,int flags,int id) {
        boolean on=required(this);
        int desired=MicGainMemory.wanted(this);
        if(!running || accepted!=desired || (intent!=null && intent.getBooleanExtra("refresh_mcu",false))){
            accepted=desired;
            mcu.schedule(0);
        }
        if(on && running && !restorePending(this) && !dspRecovery(this) && boosting==boost(this) && voiceChoice==HfpDsp.choice(this))return START_STICKY;
        if(on && running && boosting==boost(this) && !restorePending(this)){
            voiceChoice=HfpDsp.choice(this);
            if(MicSession.active() || MicSession.prepared() || HfpDsp.pending(this)){
                int token=generation;
                worker.postDelayed(()->MicSession.sync(this,()->token==generation),0);
            }
            return START_STICKY;
        }
        if(on && !running && last==-1)probeVoiceChannel();
        voiceChoice=HfpDsp.choice(this);
        boosting=boost(this);
        running=on;
        if(!on || enabled(this) || owned!=0 || MicSession.active() || HfpDsp.pending(this))
            schedule(enabled(this) && last!=0,!on,id);
        return on?START_STICKY:START_NOT_STICKY;
    }
    // A sticky restart can happen halfway through a call, with no new SCO edge.
    private void probeVoiceChannel() {
        BluetoothAdapter adapter=BluetoothAdapter.getDefaultAdapter();
        if(adapter==null || !adapter.isEnabled())return;
        try {
            adapter.getProfileProxy(getApplicationContext(),new BluetoothProfile.ServiceListener(){
                public void onServiceDisconnected(int profile){}
                public void onServiceConnected(int profile,BluetoothProfile proxy){
                    try {
                        java.util.List<android.bluetooth.BluetoothDevice> devices=proxy.getConnectedDevices();
                        if(!registered || !running || last!=-1 || devices.size()!=1)return;
                        int state=(Integer)proxy.getClass().getMethod("getAudioState",android.bluetooth.BluetoothDevice.class)
                                .invoke(proxy,devices.get(0));
                        if(state==2 && last==-1){last=2;MicSession.bluetooth(true);schedule(true,false,0);}
                    } catch(ReflectiveOperationException|RuntimeException unavailable){
                        Log.w("Purragan","HFP state unavailable");
                    } finally {adapter.closeProfileProxy(profile,proxy);}
                }
            },16);
        } catch(RuntimeException unavailable){Log.w("Purragan","HFP profile unavailable");}
    }
    private void schedule(boolean opening,boolean disabling,int id) {
        int token=++generation;
        if(opening)status="Проверяем голосовой канал…";
        worker.postDelayed(()->{
            if(token!=generation)return;
            boolean gain=opening && boost(this);
            MicSession.sync(this,()->token==generation);
            if(token==generation && dspRecovery(this)) {
                android.os.SystemClock.sleep(350);
                MicSession.sync(this,()->token==generation && dspRecovery(this));
            }
            if(token!=generation)return;
            if(gain || owned!=0)adjust(token,gain,disabling || !boost(this));
            else status="Ожидаем голосовой канал Bluetooth";
            if(disabling && token==generation)stopSelf(id);
        },opening?600:disabling?0:350);
    }
    private void adjust(int token,boolean opening,boolean disabling) {
        for(int attempt=0;attempt<3 && token==generation;attempt++) {
            String result;
            synchronized(AdbProbe.class) {
                result=AdbProbe.hfpGain(opening,owned,disabling,new ShellPassword(this)::read,
                    ()->token==generation && (disabling || enabled(this)));
                if(result.matches("NYAN_MIC gain (ok|idle|busy|fail|other|mute) [0-3]"))
                    remember(this,result.charAt(result.length()-1)-'0');
                else result=null;
            }
            if(result==null) {
                if(!opening && attempt<2 && token==generation) {
                    android.os.SystemClock.sleep(600*(attempt+1));
                    continue;
                }
                if(token==generation)status=opening?"Нет подтверждения усиления. Проверьте локальный ADB.":"Возврат усиления не подтверждён. Проверьте ADB.";
                Log.w("Purragan","HFP gain not confirmed");
                return;
            }
            String[] fields=result.split(" ");
            String code=fields[2];
            Log.i("Purragan","HFP gain "+(opening?"open ":"close ")+code+" mask="+owned);
            if(token!=generation)return;
            if(attempt<2 && (("idle".equals(code) && last==2) || "busy".equals(code) || (!opening && owned!=0))) {
                android.os.SystemClock.sleep(opening?350:900*(attempt+1));
                continue;
            }
            if("ok".equals(code))status=opening?"ГУ подтвердило +30 дБ на обоих каналах":"Голосовой канал закрыт. Настройки восстановлены.";
            else if("idle".equals(code))status=last==2?"ГУ не открыло оба голосовых канала":"Ожидаем голосовой канал Bluetooth";
            else if("other".equals(code))status="Сохранён ручной уровень микшера";
            else status=opening?"ГУ не подтвердило +30 дБ":"Возврат усиления не подтверждён";
            return;
        }
    }
    @Override public void onDestroy() {
        generation++;
        running=false;
        mcu.cancel();
        accepted=MicGain.NONE;
        if(registered)unregisterReceiver(receiver);
        registered=false;
        MicSession.bluetooth(false);
        worker.post(()->MicSession.sync(this,()->!MicSession.active()));
        thread.quitSafely();
        super.onDestroy();
    }
}
