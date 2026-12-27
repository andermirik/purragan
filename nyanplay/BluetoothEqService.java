package dev.univ.nyanplay;

import android.app.*;
import android.bluetooth.BluetoothProfile;
import android.content.*;
import android.media.*;
import android.media.session.PlaybackState;
import android.os.*;
import java.util.List;
import static dev.univ.nyanplay.BtSession.Status;

public final class BluetoothEqService extends Service {
    private static final String ENABLED="bt_eq_enabled",CURVE="bt_eq_octaves";
    private static final String CHOICE="bt_eq_profile",CUSTOM="bt_eq_custom";
    private static final String TRACK="android.bluetooth.avrcp-controller.profile.action.TRACK_EVENT";
    private static final String PLAYBACK="android.bluetooth.avrcp-controller.profile.extra.PLAYBACK";
    private static final String SINK="android.bluetooth.a2dp-sink.profile.action.";
    private static final String OFF="Обработка выключена";
    private static volatile String status=OFF;
    private static volatile BluetoothEqService instance;

    private static SharedPreferences prefs(Context c){
        return c.getSharedPreferences(PlaySettings.PREFERENCES,0);
    }
    private static boolean fresh(SharedPreferences p){
        return !p.contains(ENABLED) && !p.contains(CURVE) && !p.contains(CHOICE);
    }
    static boolean enabled(Context c){
        SharedPreferences p=prefs(c);
        return p.getBoolean(ENABLED,false) || fresh(p);
    }
    static ProEq saved(Context c){
        SharedPreferences p=prefs(c);
        if(fresh(p))return ProEq.Profile.PURR.eq;
        return ProEq.restore(p.getString(CHOICE,null),p.getString(CURVE,null));
    }
    static ProEq custom(Context c){
        String slot=prefs(c).getString(CUSTOM,"");
        int split=slot.indexOf(':');
        if(split<1)return null;
        return ProEq.restore(slot.substring(0,split),slot.substring(split+1));
    }
    static boolean bluetooth(Context c){return !PlaySettings.WIFI_AUDIO.equals(PlaySettings.audioRoute(c));}
    static String label(Context c){
        if(!enabled(c))return OFF;
        if(!bluetooth(c))return "Ожидаем звук по Bluetooth";
        return status;
    }
    private static volatile boolean active;
    static boolean confirmed(Context c){return active && enabled(c) && bluetooth(c);}
    private static void publish(String message,boolean ready){active=ready;status=message;}
    static void apply(Context c,ProEq target){
        SharedPreferences.Editor edit=prefs(c).edit().putString(CURVE,target.encode()).putBoolean(ENABLED,true);
        if(target.mode!=null){
            edit.putString(CHOICE,target.key());
            ProEq manual=target.preset()==null?target:saved(c);
            if(manual!=null && manual.preset()==null){
                ProEq.Mode mode=manual.mode==null?ProEq.Mode.STEREO:manual.mode;
                edit.putString(CUSTOM,mode.name()+":"+manual.encode());
            }
        }
        edit.apply();
        sync(c,true);
    }
    static void disable(Context c){disable(c,false);}
    static void disable(Context c,boolean keepStock){
        SharedPreferences.Editor edit=prefs(c).edit().putBoolean(ENABLED,false);
        if(keepStock)edit.putBoolean(ProfileDsp.KEEP_STOCK,true);
        edit.apply();
        sync(c,false);
    }
    static void sync(Context c,boolean refresh){
        Intent intent=new Intent(c,BluetoothEqService.class);
        if(!enabled(c) || !bluetooth(c) || saved(c)==null){
            ProfileDsp.schedule(c,0);
            publish(enabled(c)?"Проверьте профиль и источник":OFF,false);
            if(instance!=null){
                instance=null;
                c.stopService(intent);
            }
            return;
        }
        if(instance!=null && !refresh)return;
        ProfileDsp.cancel();
        publish("Ищем музыку Bluetooth…",false);
        try{c.startForegroundService(intent);}
        catch(RuntimeException denied){publish("ГУ не запустило эквалайзер",false);}
    }

    private final ProBinding binding=new ProBinding();
    private final HandlerThread thread=new HandlerThread("purragan-bt-eq");
    private final Handler main=new Handler(Looper.getMainLooper());
    private Handler worker;
    private AudioManager audio;
    private boolean registered,observing;
    private volatile int playback=-1;
    private int players=-1;
    private volatile int generation;
    private volatile Boolean supported;

    // Also listen when the user turned off automatic opening of CarPlay.
    private boolean wakeRegistered;
    private final BroadcastReceiver wake=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            if(BootReceiver.ACTION_BOOT_HU.equals(intent.getAction()))restoreProfile();
        }
    };
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            String action=intent.getAction();
            if(TRACK.equals(action)){
                PlaybackState state;
                try{state=intent.getParcelableExtra(PLAYBACK);}
                catch(RuntimeException malformed){return;}
                if(state==null || state.getState()==playback)return;
                playback=state.getState();
                if(playback==PlaybackState.STATE_PLAYING || playback==PlaybackState.STATE_PAUSED
                        || playback==PlaybackState.STATE_STOPPED)request(320);
            }else if((SINK+"CONNECTION_STATE_CHANGED").equals(action)){
                playback=-1;
                if(intent.getIntExtra(BluetoothProfile.EXTRA_STATE,-1)==BluetoothProfile.STATE_DISCONNECTED){
                    generation++;
                    main.removeCallbacksAndMessages(null);
                    releaseNow(generation);
                    publish(Status.IDLE.message,false);
                }else request(450);
            }else request(350);
        }
    };
    private final AudioManager.AudioPlaybackCallback callback=new AudioManager.AudioPlaybackCallback(){
        @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs){
            int count=0;
            for(AudioPlaybackConfiguration c:configs)
                if(c.getAudioAttributes().getUsage()==AudioAttributes.USAGE_MEDIA)count++;
            if(count!=players){players=count;request(350);}
        }
    };

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public void onCreate(){
        super.onCreate();
        instance=this;
        thread.start();
        worker=new Handler(thread.getLooper());
        String channel="purragan_eq";
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(channel,"Эквалайзер Bluetooth",NotificationManager.IMPORTANCE_LOW));
        startForeground(69,new Notification.Builder(this,channel).setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Purragan").setContentText("Эквалайзер Bluetooth").build());
        try{
            registerReceiver(wake,new IntentFilter(BootReceiver.ACTION_BOOT_HU),android.Manifest.permission.REBOOT,null);
            wakeRegistered=true;
        }catch(RuntimeException denied){android.util.Log.w("Purragan","EQ wake unavailable");}
        audio=getSystemService(AudioManager.class);
        IntentFilter events=new IntentFilter(TRACK);
        events.addAction(SINK+"CONNECTION_STATE_CHANGED");
        events.addAction(SINK+"PLAYING_STATE_CHANGED");
        events.addAction(SINK+"AUDIO_CONFIG_CHANGED");
        try{
            registerReceiver(receiver,events,android.Manifest.permission.BLUETOOTH,null);
            registered=true;
            audio.registerAudioPlaybackCallback(callback,main);
            observing=true;
        }catch(RuntimeException unavailable){
            android.util.Log.w("Purragan","Bluetooth EQ playback events unavailable");
        }
    }

    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(!enabled(this) || !bluetooth(this) || saved(this)==null){
            stopSelf(id);
            return START_NOT_STICKY;
        }
        restoreProfile();
        return START_STICKY;
    }

    private void restoreProfile(){
        ProEq target=saved(this);
        if(instance!=this || !enabled(this) || !bluetooth(this) || target==null)return;
        if(target.mode!=null)ProfileDsp.schedule(this,target.mode.code);
        if(Boolean.FALSE.equals(supported))supported=null;
        request(100);
    }

    private void request(int delay){
        if(instance!=this || Boolean.FALSE.equals(supported))return;
        int token=++generation;
        main.removeCallbacksAndMessages(null);
        main.postDelayed(()->worker.post(()->check(token,true)),delay);
    }

    private boolean current(int token){
        return instance==this && generation==token && enabled(this) && bluetooth(this);
    }

    private void check(int token,boolean retry){
        if(!current(token))return;
        ProEq target=saved(this);
        if(target==null){binding.release();return;}
        try{
            if(supported==null)supported=MusicProcessor.available();
            if(!current(token))return;
            if(Boolean.FALSE.equals(supported)){
                publish("На ГУ нет DynamicsProcessing. Доступен штатный EQ",false);
                return;
            }
            ProBinding.Host host=new ProBinding.Host(){
                public BtSession read()throws Exception{
                    return BtSession.parse(DeviceShell.readData(BluetoothEqService.this,BtSession.COMMAND,
                            BtSession.HEADER,4,()->current(token)));
                }
                public MusicProcessor create(int id,ProEq eq){
                    return new MusicProcessor(id,eq,e->worker.post(()->{
                        if(binding.owns(e)){
                            binding.release();
                            if(instance==BluetoothEqService.this)publish("ГУ отозвало управление эффектом",false);
                        }
                    }));
                }
            };
            Status result=binding.attach(host,target,()->current(token) && target.same(saved(this)));
            if(!current(token))return;
            publish(result==Status.READY?"Активен · "+binding.details():result.message,result==Status.READY);
            if(result==Status.IDLE && retry && playback==PlaybackState.STATE_PLAYING)
                worker.postDelayed(()->check(token,false),1200);
        }catch(Exception | LinkageError failure){
            if(!current(token))return;
            binding.release();
            if(current(token))publish(failure instanceof SecurityException?"ГУ отказало в доступе":
                    "ГУ не подтвердило эффект",false);
        }
    }

    private void releaseNow(int token){
        // A pending diagnostic read must not delay bypass.
        new Thread(()->{
            synchronized(binding){if(token==generation)binding.release();}
        },"purragan-eq-release").start();
    }

    @Override public void onDestroy(){
        if(instance==this){instance=null;publish("Служба остановлена",false);}
        generation++;
        if(wakeRegistered)unregisterReceiver(wake);
        if(registered)unregisterReceiver(receiver);
        if(observing)audio.unregisterAudioPlaybackCallback(callback);
        main.removeCallbacksAndMessages(null);
        worker.removeCallbacksAndMessages(null);
        releaseNow(generation);
        thread.quitSafely();
        super.onDestroy();
    }
}
