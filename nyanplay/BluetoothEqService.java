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
    static final String RACE="bt_eq_race";
    private static final String MODE="is_track_mode";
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
    static String raceChoice(Context c){return prefs(c).getString(RACE,"");}
    static void chooseRace(Context c,String key){
        if(key.equals(raceChoice(c)))return;
        prefs(c).edit().putString(RACE,key).apply();
        BluetoothEqService service=instance;
        if(service!=null)service.raceChanged();
    }
    static String override(){
        BluetoothEqService service=instance;
        return service==null || !service.racing || service.target==null?"":service.target.name();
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
        sync(c,true,"Выбор профиля");
    }
    static void disable(Context c){disable(c,false);}
    static void disable(Context c,boolean keepStock){
        SharedPreferences.Editor edit=prefs(c).edit().putBoolean(ENABLED,false);
        if(keepStock)edit.putBoolean(ProfileDsp.KEEP_STOCK,true);
        edit.apply();
        sync(c,false,"Отключение профиля");
    }
    static void sync(Context c,boolean refresh){sync(c,refresh,"Открытие приложения");}
    static void sync(Context c,boolean refresh,String reason){
        Intent intent=new Intent(c,BluetoothEqService.class).setAction(reason);
        if(!enabled(c) || !bluetooth(c) || saved(c)==null){
            AudioHistory.skipped(c,reason,isStartup(reason),!enabled(c)?"Обработка выключена":
                    !bluetooth(c)?"Звук по Wi-Fi":"Нет сохранённого профиля");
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
        catch(RuntimeException denied){
            publish("ГУ не запустило эквалайзер",false);
            AudioHistory.skipped(c,reason,isStartup(reason),status);
        }
    }

    static final String BOOT="Загрузка ГУ",WAKE="Пробуждение ГУ";
    private static boolean isStartup(String reason){return BOOT.equals(reason) || WAKE.equals(reason);}
    private volatile ProEq target;
    private volatile AudioHistory attempt;
    private boolean racing,modeRegistered;
    // The playback debouncer clears its own Handler queue. Do not lose mode notifications.
    private final android.database.ContentObserver raceObserver=new android.database.ContentObserver(
            new Handler(Looper.getMainLooper())){
        @Override public void onChange(boolean self){raceChanged();}
    };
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
            if(BootReceiver.ACTION_BOOT_HU.equals(intent.getAction()))restoreProfile(WAKE);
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
        try{
            getContentResolver().registerContentObserver(android.provider.Settings.System.getUriFor(MODE),false,raceObserver);
            modeRegistered=true;
        }catch(RuntimeException denied){android.util.Log.w("Purragan","Race mode not available");}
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
        String reason=intent==null || intent.getAction()==null?"Перезапуск службы":intent.getAction();
        if(target==null || !"Открытие приложения".equals(reason))restoreProfile(reason);
        return START_STICKY;
    }

    private boolean inRace(){
        if(!modeRegistered || raceChoice(this).isEmpty())return false;
        try{return "yes".equals(android.provider.Settings.System.getString(getContentResolver(),MODE));}
        catch(RuntimeException unavailable){return false;}
    }

    private void raceChanged(){restoreProfile(null);}

    private void restoreProfile(String reason){
        ProEq normal=saved(this);
        if(instance!=this || !enabled(this) || !bluetooth(this) || normal==null)return;
        ProEq race=inRace()?ProEq.race(raceChoice(this),custom(this)):null;
        ProEq next=race==null?normal:race;
        if(reason==null){
            if(target==null || (racing==(race!=null) && next.sameChoice(target)))return;
            reason=race==null?"Возврат из Super Race":"Super Race";
        }
        racing=race!=null;
        target=next;
        attempt=AudioHistory.begin(this,reason,isStartup(reason),(racing?"Super Race  ·  ":"")+next.name());
        ProfileDsp.schedule(this,next.mode==null?0:next.mode.code,attempt);
        if(Boolean.FALSE.equals(supported))supported=null;
        publish("Ищем музыку Bluetooth…",false);
        request(100);
    }

    static ProEq effective(Context c){
        if(!enabled(c) || !bluetooth(c))return null;
        BluetoothEqService service=instance;
        return service==null?saved(c):service.target;
    }

    private static BtSession sample(Context c,java.util.function.BooleanSupplier valid)throws Exception{
        return BtSession.parse(DeviceShell.readData(c,BtSession.COMMAND,BtSession.HEADER,4,valid));
    }
    static String inspect(Context c,ProEq expected,java.util.function.BooleanSupplier valid)throws Exception{
        BluetoothEqService service=instance;
        if(expected==null)return "Обработка Bluetooth выключена или выбран Wi-Fi";
        if(service==null)return "Служба эквалайзера не запущена";
        int ticket=service.generation;
        java.util.function.BooleanSupplier same=()->valid.getAsBoolean() && service.current(ticket)
                && expected.sameChoice(service.target);
        BtSession before=sample(c,same);
        if(!same.getAsBoolean())return "Поток или профиль изменился";
        if(before.status!=Status.READY)return before.status.message;
        String result=service.binding.inspect(before,expected);
        BtSession after=sample(c,same);
        return same.getAsBoolean() && before.same(after) && before.effects==after.effects
                ?result:"Поток изменился во время проверки";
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
        ProEq target=this.target;
        AudioHistory entry=attempt;
        if(target==null || entry==null){binding.release();return;}
        try{
            if(supported==null)supported=MusicProcessor.available();
            if(!current(token))return;
            if(Boolean.FALSE.equals(supported)){
                entry.music("Нет DynamicsProcessing",false);
                publish("На ГУ нет DynamicsProcessing. Доступен штатный EQ",false);
                return;
            }
            ProBinding.Host host=new ProBinding.Host(){
                public BtSession read()throws Exception{
                    return sample(BluetoothEqService.this,()->current(token));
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
            Status result=binding.attach(host,target,()->current(token) && target==this.target,entry.needsCheck());
            if(!current(token))return;
            entry.music(result.message,result==Status.READY);
            publish(result==Status.READY?"Активен · "+binding.details():result.message,result==Status.READY);
            if(result==Status.IDLE && retry && playback==PlaybackState.STATE_PLAYING)
                worker.postDelayed(()->check(token,false),1200);
        }catch(Exception | LinkageError failure){
            if(!current(token))return;
            binding.release();
            if(current(token)){
                String message=failure instanceof SecurityException?"ГУ отказало в доступе":"ГУ не подтвердило эффект";
                entry.music(message,false);
                publish(message,false);
            }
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
        if(modeRegistered)getContentResolver().unregisterContentObserver(raceObserver);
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
