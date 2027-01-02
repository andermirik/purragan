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
    private static final String RACE_CUSTOM="bt_eq_race_custom";
    private static final String MODE="is_track_mode";
    private static final String TRACK="android.bluetooth.avrcp-controller.profile.action.TRACK_EVENT";
    private static final String PLAYBACK="android.bluetooth.avrcp-controller.profile.extra.PLAYBACK";
    private static final String SINK="android.bluetooth.a2dp-sink.profile.action.";
    private static final String OFF="Обработка выключена";
    private static volatile String status=OFF;
    private static volatile BluetoothEqService instance;
    private static volatile int ducked;
    static void voiceDuck(int percent){
        if(ducked==percent)return;
        ducked=percent;
        BluetoothEqService s=instance;
        if(s==null)return;
        // Never block AudioRecord on effect readback or on the worker's dumpsys.
        // Consume the latest value under the binding lock even after a quick cancel.
        java.util.concurrent.CompletableFuture.runAsync(()->{
            synchronized(s.binding){
                if(instance==s && !s.binding.duck(ducked))
                    s.results.post(()->{if(instance==s)s.request(0);});
            }
        });
    }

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
        return slot(prefs(c).getString(CUSTOM,""));
    }
    private static ProEq slot(String slot){
        int split=slot.indexOf(':');
        if(split<1)return null;
        return ProEq.restore(slot.substring(0,split),slot.substring(split+1));
    }
    static String raceChoice(Context c){return prefs(c).getString(RACE,"");}
    static ProEq raceCustom(Context c){
        ProEq curve=slot(prefs(c).getString(RACE_CUSTOM,""));
        if(curve!=null)return curve;
        // Older versions shared the normal profile. Preserve its sound on upgrade.
        if("CUSTOM".equals(raceChoice(c)))return custom(c);
        return null;
    }
    private static void preserveRaceCurve(Context c,SharedPreferences.Editor edit){
        SharedPreferences store=prefs(c);
        if(!store.contains(RACE_CUSTOM) && "CUSTOM".equals(raceChoice(c)) && custom(c)!=null)
            edit.putString(RACE_CUSTOM,store.getString(CUSTOM,""));
    }
    static void chooseRace(Context c,String key,ProEq profile){
        SharedPreferences store=prefs(c);
        boolean own="CUSTOM".equals(key);
        String encoded=own?profile.mode.name()+":"+profile.encode():null;
        if(key.equals(raceChoice(c)) && (!own || encoded.equals(store.getString(RACE_CUSTOM,null))))return;
        SharedPreferences.Editor edit=store.edit().putString(RACE,key);
        if(own)edit.putString(RACE_CUSTOM,encoded);
        else preserveRaceCurve(c,edit);
        edit.apply();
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
    // null means work is in progress. IDLE is settled and can be rechecked manually.
    private static volatile Status connection=Status.IDLE;
    private static final String PROFILE="Выбор профиля";
    private static volatile Runnable observer;
    private static int publishedToken=-1;
    static void observe(Runnable listener,boolean showing){
        if(showing)observer=listener;
        else if(observer==listener)observer=null;
    }
    static boolean pending(){return connection==null;}
    static boolean idle(){return connection==Status.IDLE;}
    static boolean confirmed(Context c){return connection==Status.READY && enabled(c) && bluetooth(c);}
    static boolean delayedByRace(){
        BluetoothEqService s=instance;
        return s!=null && s.racing && s.target!=null;
    }
    private static void publish(String message,Status result){
        BluetoothEqService service=instance;
        int token=service==null?-1:result==Status.READY?service.boundToken:
                result==Status.CONFLICT?service.monitorToken:-1;
        boolean changed=connection!=result || !message.equals(status) || publishedToken!=token;
        publishedToken=token;
        status=message;
        connection=result;
        Runnable listener=observer;
        // The same status can belong to a replacement session or worker generation.
        if(changed && listener!=null)listener.run();
    }
    private static void starting(String reason){
        publish(PROFILE.equals(reason)?"Применяем профиль…":"Ищем музыку Bluetooth…",null);
    }
    static void apply(Context c,ProEq target){apply(c,target,null);}
    static void apply(Context c,ProEq target,ProEq restoreCustom){
        SharedPreferences.Editor edit=prefs(c).edit().putString(CURVE,target.encode()).putBoolean(ENABLED,true);
        if(target.mode!=null){
            edit.putString(CHOICE,target.key());
            ProEq manual=target.preset()==null?target:restoreCustom!=null?restoreCustom:saved(c);
            if(manual!=null && manual.preset()==null){
                ProEq.Mode mode=manual.mode==null?ProEq.Mode.STEREO:manual.mode;
                preserveRaceCurve(c,edit);
                edit.putString(CUSTOM,mode.name()+":"+manual.encode());
            }
        }
        edit.apply();
        // Editing a future profile must not restart the currently playing one.
        BluetoothEqService s=instance;
        if(!bluetooth(c) && s==null)return;
        if(s!=null && s.racing && confirmed(c) && s.boundToken==s.generation && s.inRace()){
            ProEq temporary=ProEq.race(raceChoice(c),raceCustom(c));
            if(temporary!=null && temporary.sameChoice(s.target))return;
        }
        sync(c,true,PROFILE);
    }
    static void disable(Context c){
        prefs(c).edit().putBoolean(ENABLED,false).apply();
        sync(c,false,"Отключение профиля");
    }
    static void sync(Context c,boolean refresh){sync(c,refresh,"Открытие приложения");}
    static void sync(Context c,boolean refresh,String reason){
        Intent intent=new Intent(c,BluetoothEqService.class).setAction(reason);
        if(!enabled(c) || !bluetooth(c) || saved(c)==null){
            if(instance==null && "Открытие приложения".equals(reason)
                    && (ProfileDsp.busy() || ProfileDsp.confirmed() ||
                    (ProfileDsp.manual(c)==0 && !ProfileDsp.hasBackup(c))))return;
            String name=!bluetooth(c)?"Звук по Wi-Fi":!enabled(c)?"Штатный эквалайзер":"Нет сохранённого профиля";
            AudioHistory stock=AudioHistory.stock(c,reason,isStartup(reason),name);
            ProfileDsp.schedule(c,0,stock);
            publish(enabled(c)?"Проверьте профиль и источник":OFF,Status.IDLE);
            if(instance!=null){
                instance=null;
                c.stopService(intent);
            }
            return;
        }
        if(instance!=null && !refresh)return;
        if(instance==null)ProfileDsp.cancel();
        starting(reason);
        try{c.startForegroundService(intent);}
        catch(RuntimeException denied){
            publish("ГУ не запустило эквалайзер",Status.UNAVAILABLE);
            ProfileDsp.schedule(c,0,AudioHistory.stock(c,reason,isStartup(reason),status));
        }
    }

    static final String BOOT="Загрузка ГУ",WAKE="Пробуждение ГУ";
    private static boolean isStartup(String reason){return BOOT.equals(reason) || WAKE.equals(reason);}
    private volatile ProEq target;
    private volatile AudioHistory attempt;
    private volatile boolean racing;
    private boolean modeRegistered;
    // Main-thread state. Pausing a track is not a request to change the car's tone controls.
    private boolean coordinated;
    private int appliedMode;
    static void sonyChanged(Context c){
        BluetoothEqService s=instance;
        int mode=s!=null && s.coordinated?s.appliedMode:0;
        ProfileDsp.schedule(c,mode);
    }
    static boolean managesBands(){
        BluetoothEqService s=instance;
        return s!=null && s.coordinated && s.appliedMode!=0;
    }
    // The playback debouncer clears its own Handler queue. Do not lose mode notifications.
    private final android.database.ContentObserver raceObserver=new android.database.ContentObserver(
            new Handler(Looper.getMainLooper())){
        @Override public void onChange(boolean self){raceChanged();}
    };
    static final String TONE="bt_eq_loudness";
    // CarAudioManager.getVolumeSettingsKeyForGroup(1), media in C281 audio_config.xml.
    private static final String MEDIA_VOLUME="android.car.VOLUME_GROUP/1";
    private android.database.ContentObserver volumeObserver;
    private static final String MOVING="Подстраиваем звук…";
    private volatile String correction="";
    private volatile int boundToken=-1;
    private final Runnable readTone=this::refreshTone;
    private final Runnable ramp=this::stepTone;
    private AudioHistory idleRetry;
    private int mediaLevel,goal;
    private boolean automatic,legacyOnly,ramping;
    private void stopTone(){
        boundToken=-1;
        spectrum.close();
        worker.removeCallbacks(ramp);
        ramping=false;
        correction="";
    }

    static String toneStatus(Context c){
        if(!enabled(c))return "Для 10 полос Purragan";
        if(!bluetooth(c))return "Сохранится для музыки по Bluetooth";
        BluetoothEqService s=instance;
        if(s!=null && connection==Status.READY && !s.correction.isEmpty())return s.correction;
        return prefs(c).getBoolean(TONE,true)?"На тихой музыке добавит бас и верх. С 14 без поправки.":"Без поправки по громкости";
    }

    static void toneChanged(){
        BluetoothEqService s=instance;
        if(s!=null && s.worker!=null)s.worker.post(s.readTone);
    }

    // Only the EQ worker touches the ramp. No metadata scans, service restarts or MCU writes.
    private void refreshTone(){
        if(!current(boundToken))return;
        automatic=prefs(this).getBoolean(TONE,true);
        mediaLevel=-1;
        if(automatic && volumeObserver!=null){
            try{mediaLevel=android.provider.Settings.Global.getInt(getContentResolver(),MEDIA_VOLUME,-1);}
            catch(RuntimeException denied){mediaLevel=-1;}
        }
        goal=automatic && binding.protectedBands()?target.compensation(mediaLevel):0;
        if(!ramping)stepTone();
    }

    private void stepTone(){
        ramping=false;
        int token=boundToken;
        if(!current(token))return;
        if(!binding.attached()){stopTone();return;}
        ProEq base=target;
        try{
            int applied=binding.step(base,goal);
            if(!current(token))return;
            if(!binding.attached()){
                stopTone();
                report(token,attempt,"ГУ отозвало управление эффектом",Status.CONFLICT,false);
                return;
            }
            if(applied!=goal){
                correction=MOVING;
                ramping=true;
                worker.postDelayed(ramp,35);
            }else if(!binding.protectedBands()){
                correction="Базовая защита. Тонкомпенсация недоступна.";
            }else if(!automatic){
                correction="Без поправки по громкости";
            }else if(base==ProEq.Profile.FLAT.eq){
                correction="«Ровно» играет без тонкомпенсации";
            }else if(mediaLevel<0 || mediaLevel>20){
                correction="Нет данных о громкости ГУ. Звук без поправки.";
            }else{
                ProEq adjusted=base.compensated(applied);
                correction="Громкость "+mediaLevel+" из 20  ·  "+(applied==0?"Без поправки":
                        "Удар "+ProEq.db(adjusted.gain(1)-base.gain(1))+" дБ  ·  Звон "+
                                ProEq.db(adjusted.gain(8)-base.gain(8))+" дБ");
            }
        }catch(RuntimeException | LinkageError failure){
            stopTone();
            if(!current(token))return;
            if(failure instanceof SecurityException){
                report(token,attempt,"ГУ отказало в доступе",Status.UNAVAILABLE,false);
                return;
            }
            legacyOnly=true; // Avoid retrying a failed live adjustment in a loop.
            report(token,attempt,"Повторное подключение эквалайзера…",Status.UNAVAILABLE,true);
            if(current(token))worker.postDelayed(()->check(token,false),1200);
        }
    }

    private final ProBinding binding=new ProBinding();
    static void updateSpectrum(){
        BluetoothEqService service=instance;
        if(service!=null && service.worker!=null)service.worker.post(service::warmSpectrum);
    }

    private void warmSpectrum(){
        if(!analyzerBusy && this==activeMusic() && current(boundToken) && prefs(this).getBoolean(SpectrumPanel.KEY,true)
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED)
            spectrum.warm(binding.sessionId());
        else spectrum.close();
    }

    private final SpectrumTap spectrum=new SpectrumTap();

    // A verified music track can supply FFT even when Android denies the EQ.
    // It must never count as a bound processor for compensation, race or duck.
    private volatile int monitorToken=-1;
    private int monitorSession;
    private volatile boolean analyzerBusy;
    private SpectrumTap.Frame monitorFrame;

    static BluetoothEqService spectrumSource(){
        BluetoothEqService s=instance;
        if(s!=null && connection==Status.CONFLICT && s.monitorToken==s.generation && s.worker!=null
                && s.playback!=PlaybackState.STATE_PAUSED && s.playback!=PlaybackState.STATE_STOPPED)return s;
        return activeMusic();
    }
    static boolean spectrumBusy(){
        BluetoothEqService s=spectrumSource();
        return s!=null && s.analyzerBusy;
    }

    // The UI allows only one frame in flight. All effect reads share the EQ worker.
    static BluetoothEqService activeMusic(){
        BluetoothEqService s=instance;
        return s!=null && connection==Status.READY && s.boundToken==s.generation && s.worker!=null
                && s.playback!=PlaybackState.STATE_PAUSED && s.playback!=PlaybackState.STATE_STOPPED?s:null;
    }

    static int musicSession(){
        BluetoothEqService s=activeMusic();
        if(s==null)return 0;
        int ticket=s.boundToken;
        int id=s.binding.sessionId();
        return s==activeMusic() && ticket==s.boundToken?id:0;
    }

    int spectrumGeneration(){return generation;}

    boolean spectrumFrame(SpectrumTap.Frame frame,java.util.function.Consumer<SpectrumTap.Result> done){
        int ticket=generation;
        return worker.post(()->{
            SpectrumTap.Result state=SpectrumTap.Result.WAIT;
            if(!frame.cancelled && this==spectrumSource() && current(ticket) && !analyzerBusy){
                boolean inputOnly=monitorToken==ticket;
                frame.override=delayedByRace();
                frame.applied=inputOnly?null:binding.applied();
                frame.protectedBands=binding.protectedBands();
                // Editing Flat makes a manual preset, which will also receive compensation.
                frame.lift=automatic && frame.protectedBands?ProEq.manualCompensation(mediaLevel):0;
                if(inputOnly){
                    monitorFrame=frame;
                    state=spectrum.read(monitorSession,frame);
                }else if(frame.applied!=null)state=spectrum.read(binding.sessionId(),frame);
            }
            if(frame.cancelled || ticket!=generation || this!=spectrumSource()){
                state=SpectrumTap.Result.WAIT;
            }
            SpectrumTap.Result result=state;
            if(!frame.cancelled)results.post(()->{
                if(!frame.cancelled)done.accept(ticket==generation && this==spectrumSource()
                        ?result:SpectrumTap.Result.WAIT);
            });
        });
    }
    void stopSpectrum(SpectrumTap.Frame frame){
        frame.cancelled=true;
        if(monitorToken==generation)worker.post(()->{
            if(monitorFrame==frame){
                monitorFrame=null;
                spectrum.close();
            }
        });
    }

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
            }else if((SINK+"PLAYING_STATE_CHANGED").equals(action)){
                // BluetoothA2dpSink uses the same PLAYING states as BluetoothA2dp.
                int state=intent.getIntExtra(BluetoothProfile.EXTRA_STATE,-1);
                if(state==android.bluetooth.BluetoothA2dp.STATE_PLAYING)playback=PlaybackState.STATE_PLAYING;
                else if(state==android.bluetooth.BluetoothA2dp.STATE_NOT_PLAYING)playback=PlaybackState.STATE_PAUSED;
                request(350);
            }else if((SINK+"CONNECTION_STATE_CHANGED").equals(action)){
                playback=-1;
                if(intent.getIntExtra(BluetoothProfile.EXTRA_STATE,-1)==BluetoothProfile.STATE_DISCONNECTED){
                    generation++;
                    main.removeCallbacksAndMessages(null);
                    releaseNow(generation);
                    publish(Status.IDLE.message,Status.IDLE);
                    if(attempt!=null)coordinate(attempt,false);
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
        synchronized(binding){instance=this;binding.duck(ducked);}
        thread.start();
        worker=new Handler(thread.getLooper());
        volumeObserver=new android.database.ContentObserver(worker){
            @Override public void onChange(boolean self){
                worker.removeCallbacks(readTone);
                worker.post(readTone);
            }
        };
        try{
            getContentResolver().registerContentObserver(
                    android.provider.Settings.Global.getUriFor(MEDIA_VOLUME),false,volumeObserver);
        }catch(RuntimeException denied){volumeObserver=null;}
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
        boolean curveOnly=reason==null && this==activeMusic();
        ProEq normal=saved(this);
        if(instance!=this || !enabled(this) || !bluetooth(this) || normal==null)return;
        ProEq race=inRace()?ProEq.race(raceChoice(this),raceCustom(this)):null;
        ProEq next=race==null?normal:race;
        if(reason==null){
            if(target==null || (racing==(race!=null) && next.sameChoice(target)))return;
            reason=race==null?"Возврат из Super Race":"Super Race";
        }
        racing=race!=null;
        target=next;
        attempt=AudioHistory.begin(this,reason,isStartup(reason),(racing?"Super Race  ·  ":"")+next.name());
        if(isStartup(reason))coordinated=false;
        // Decide once on the first settled playback result. Restoring a saved OEM curve here
        // would briefly apply it over an active EQ each time the head unit wakes.
        if(!coordinated)appliedMode=-1;
        if(Boolean.FALSE.equals(supported))supported=null;
        // A race preset changes the curve on the live session, not the route.
        // Keep it available for the simultaneous entry/exit tone.
        if(curveOnly){
            int ticket=generation;
            AudioHistory entry=attempt;
            main.postDelayed(()->{if(current(ticket) && entry==attempt)worker.post(()->check(ticket,true));},100);
        }else{
            starting(reason);
            request(100);
        }
    }

    private void coordinate(AudioHistory entry,boolean ready){
        if(attempt!=entry || instance!=this)return;
        int mode=ready && target.mode!=null?target.mode.code:0;
        // The journal belongs to the first successful binding. A later disconnect or
        // reconnection still changes the DSP, but cannot rewrite that startup result.
        boolean log=entry.needsCheck();
        if(coordinated==ready && appliedMode==mode){
            if(!log)return;
            if(ready && ProfileDsp.confirmed())entry.dsp("Режим Sony не менялся");
            else if(ProfileDsp.busy())ProfileDsp.follow(entry);
            else if(ready)ProfileDsp.schedule(this,mode,entry);
            else entry.dsp("Штатные полосы");
            return;
        }
        coordinated=ready;
        appliedMode=mode;
        ProfileDsp.schedule(this,mode,log?entry:null);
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
        service.spectrum.beforeInspection();
        try{return service.inspectActive(c,expected,valid);}
        finally{service.spectrum.afterInspection();updateSpectrum();}
    }
    private String inspectActive(Context c,ProEq expected,java.util.function.BooleanSupplier valid)throws Exception{
        int ticket=generation,attached=boundToken;
        String tone=correction;
        java.util.function.BooleanSupplier same=()->valid.getAsBoolean() && current(ticket)
                && expected.sameChoice(target);
        BtSession before=sample(c,same);
        if(!same.getAsBoolean())return "Поток или профиль изменился";
        if(before.status!=Status.READY)return before.status.message;
        String result=binding.inspect(before,expected);
        BtSession after=sample(c,same);
        if(!same.getAsBoolean() || !before.same(after) || !before.chain.equals(after.chain))
            return "Поток изменился во время проверки";
        if(!tone.equals(correction) || boundToken!=attached || tone.equals(MOVING))
            return "Звук меняется. Повторите проверку.";
        return (attached==ticket?result+"\n"+tone:result)+"\n"+before.diagnostics();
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

    private void monitor(int token,BtSession track){
        if(track==null || track.status!=Status.READY || !current(token))return;
        analyzerBusy=track.analyzerBusy;
        monitorSession=track.id;
        monitorToken=token;
    }

    private void report(int token,AudioHistory entry,String message,Status result,boolean retrying){
        if(result==Status.CONFLICT && monitorToken!=token && current(token)){
            // Control can be revoked outside attach(). Re-identify only the
            // input, once, without trying to acquire the processor again.
            try{monitor(token,sample(this,()->current(token)));}
            catch(Exception unavailable){/* No verified input for this generation. */}
        }
        // The debounce handler clears its own queue. Commit this result on a separate handler.
        results.post(()->{
            if(!current(token) || entry!=attempt)return;
            boolean first=entry.needsCheck(),ready=result==Status.READY;
            // READY requires an active Bluetooth MUSIC track in AudioFlinger.
            // A stale AVRCP pause must not veto that newer evidence.
            if((ready || result==Status.CONFLICT && monitorToken==token) && (playback==PlaybackState.STATE_PAUSED || playback==PlaybackState.STATE_STOPPED))
                playback=-1;
            publish(retrying?"Подключаем повторно…":message,retrying?null:result);
            if(ready)worker.post(this::warmSpectrum);
            boolean initialIdle=result==Status.IDLE && !retrying && appliedMode<0;
            if((ready && (first || !coordinated)) || result.restoreStock(retrying) || initialIdle)
                coordinate(entry,ready);
            entry.music(message,ready);
        });
    }
    private final Handler results=new Handler(Looper.getMainLooper());

    private void check(int token,boolean retry){
        if(!current(token))return;
        // Release our own analyser before checking for another capture client.
        monitorToken=-1;
        monitorFrame=null;
        spectrum.close();
        ProEq target=this.target;
        AudioHistory entry=attempt;
        if(target==null || entry==null){binding.release();return;}
        try{
            if(supported==null)supported=MusicProcessor.available();
            if(!current(token))return;
            if(Boolean.FALSE.equals(supported)){
                report(token,entry,"Доступны только 3 полосы",Status.UNAVAILABLE,false);
                return;
            }
            class SessionHost implements ProBinding.Host{
                BtSession last;
                public BtSession read()throws Exception{
                    return last=sample(BluetoothEqService.this,()->current(token));
                }
                public MusicProcessor create(int id,int rate,ProEq eq){
                    return MusicProcessor.open(id,rate,eq,legacyOnly,e->worker.post(()->{
                        if(binding.owns(e)){
                            stopTone();
                            binding.release();
                            report(generation,attempt,"ГУ отозвало управление эффектом",Status.CONFLICT,false);
                        }
                    }));
                }
            }
            SessionHost host=new SessionHost();
            Status result=binding.attach(host,target,()->current(token) && target==this.target,entry.needsCheck());
            if(!current(token))return;
            stopTone();
            analyzerBusy=host.last!=null && host.last.analyzerBusy;
            if(result==Status.READY){
                boundToken=token;
                refreshTone();
                if(boundToken!=token || !current(token))return;
            }
            boolean late=playback<0 && entry.needsCheck() && idleRetry!=entry;
            boolean retrying=retry && (result.uncertain()
                    || (result==Status.IDLE && (playback==PlaybackState.STATE_PLAYING || late)));
            if(retrying && late)idleRetry=entry;
            String message=result==Status.READY?"Активен · "+binding.details():result.message;
            if(result==Status.CONFLICT && host.last!=null && host.last.status==Status.READY){
                if(host.last.processorBusy)message="DynamicsProcessing занят · сессия "+host.last.id;
                monitor(token,host.last);
            }
            report(token,entry,message,result,retrying);
            if(retrying)worker.postDelayed(()->check(token,false),1200);
        }catch(Exception | LinkageError failure){
            if(!current(token))return;
            stopTone();
            binding.release();
            if(current(token)){
                String message=failure instanceof SecurityException?"ГУ отказало в доступе":"ГУ не подтвердило эффект";
                report(token,entry,message,Status.UNAVAILABLE,retry);
                if(retry)worker.postDelayed(()->check(token,false),1200);
            }
        }
    }

    private void releaseNow(int token){
        // A pending diagnostic read must not delay bypass.
        new Thread(()->{
            if(token!=generation)return;
            spectrum.close();
            synchronized(binding){if(token==generation)binding.release();}
        },"purragan-eq-release").start();
    }

    @Override public void onDestroy(){
        if(instance==this){instance=null;publish("Служба остановлена",Status.IDLE);}
        generation++;
        if(volumeObserver!=null)getContentResolver().unregisterContentObserver(volumeObserver);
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
