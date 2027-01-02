package dev.univ.nyanplay;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** A key-only accessibility binding. No launcher, voice intent, window access or hotword. */
public final class VoiceService extends AccessibilityService {
    static final String ENABLED="voice_enabled",SOUND="voice_signal",SPEECH="voice_questions";
    static final String VOLUME="voice_output_percent";
    static final String ABSOLUTE="voice_absolute_output",SPEECH_LEVEL="voice_speech_step",PING_LEVEL="voice_signal_step";
    static final String DUCK="voice_duck_percent",DUCK_LAST="voice_duck_last";
    static final int DEFAULT_DUCK=75;
    static final int VR_MIN=3,VR_MAX=20,VR_DEFAULT=10;
    static volatile String volumeNotice="";
    static int duckPercent(Context c){return Math.max(0,Math.min(100,prefs(c).getInt(DUCK,DEFAULT_DUCK)));}
    static int step(Context c,String key){return Math.max(VR_MIN,Math.min(VR_MAX,prefs(c).getInt(key,VR_DEFAULT)));}
    static int outputLevel(Context c,boolean ping){
        return prefs(c).getBoolean(ABSOLUTE,false)?step(c,ping?PING_LEVEL:SPEECH_LEVEL):0;
    }
    static int volume(Context c){return Math.max(0,Math.min(100,prefs(c).getInt(VOLUME,100)));}
    static final String GPT="voice_carplay_chatgpt",DASH="voice_carplay_dashboard",HOLD_MODE="voice_carplay_hold_mode";
    static final int HOLD_OFF=0,HOLD_LEGACY=1,HOLD_CHATGPT=2,HOLD_DOT=3;
    private static volatile long holdRevision;
    static int holdMode(Context c){
        SharedPreferences options=prefs(c);
        try{
            if(!options.contains(HOLD_MODE))return options.getBoolean(GPT,false)?HOLD_LEGACY:HOLD_OFF;
            int mode=options.getInt(HOLD_MODE,HOLD_OFF);
            return mode>=HOLD_OFF && mode<=HOLD_DOT?mode:HOLD_OFF;
        }catch(ClassCastException malformed){return HOLD_OFF;}
    }
    static void selectHoldMode(Context c,int mode){
        if(mode<HOLD_OFF || mode>HOLD_DOT)mode=HOLD_OFF;
        if(holdMode(c)!=mode)holdRevision++;
        // A downgraded shell must not silently open ChatGPT for a new Shortcut mode.
        prefs(c).edit().putInt(HOLD_MODE,mode).putBoolean(GPT,mode==HOLD_LEGACY).apply();
    }
    private static final long HOLD_MS=700;
    private Runnable hold,shortFailure,shortVisual;
    private long holdDown;
    private volatile CountDownLatch deciding;
    static final String PAUSE="voice_pause_music";
    static final String KEEP="voice_keep_models";
    static final boolean KEEP_DEFAULT=true;
    private static final String VERIFIED="voice_key_build";
    private static final Handler ui=new Handler(Looper.getMainLooper());
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static volatile VoiceService active;
    private static volatile int revision;
    private static volatile String status="";
    private static volatile boolean restoring;
    private final VoiceControl control=new VoiceControl();
    private VoiceIsland island;
    private VoiceEngine engine;
    private Notification recording;
    private boolean armed;
    private final Runnable dismiss=()->island.hide();
    private final Runnable expire=()->{if(!armed && enabled(this))off(this,"Кнопка не обнаружена. Проверьте доступ и повторите.");};
    private volatile long idleGeneration;
    private Runnable unload;

    static void memoryChanged(){
        VoiceService service=active;
        if(service!=null && service.armed && !service.control.active())service.idle();
    }
    private boolean keep(){return prefs(this).getBoolean(KEEP,KEEP_DEFAULT);}
    private void leaveIdle(){
        idleGeneration++;
        if(unload!=null)ui.removeCallbacks(unload);
        unload=null;
    }
    // A timer may already have handed off to the worker before a new command or setting.
    private void idle(){
        leaveIdle();
        if(!armed || !enabled(this))return;
        long generation=idleGeneration;
        int epoch=revision;
        if(!keep()){
            unload=()->worker.execute(()->{
                if(generation==idleGeneration && current(epoch) && !control.active() && !keep())release();
            });
            ui.postDelayed(unload,60000);
            return;
        }
        worker.execute(()->preload(generation,epoch));
    }
    private void preload(long generation,int epoch){
        if(engine!=null || generation!=idleGeneration || !current(epoch) || control.active() || !keep())return;
        try{readyEngine();}
        catch(Exception | LinkageError | OutOfMemoryError error){
            warn("preload",error);
            ui.post(()->{
                if(generation==idleGeneration && current(epoch) && keep())
                    loadFailed("Не удалось загрузить модели в память. Проверьте пакет и свободную память ГУ.");
            });
        }
    }

    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PlaySettings.PREFERENCES,0);}
    static boolean enabled(Context c){return prefs(c).getBoolean(ENABLED,false);}
    static boolean connected(){return active!=null;}
    private static final String NEED_RECEIVER="Обновите приёмник до test103 для запуска команды iPhone.";
    static String label(){String message=status;return (ReceiverInstaller.ready && NEED_RECEIVER.equals(message)?"":message)+volumeNotice;}
    static boolean restoring(){return restoring;}
    static boolean recovering(Context c){return !enabled(c) && VoiceStock.hasRecovery(prefs(c));}
    static boolean mic(Context c){return c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}

    private static boolean firstSync=true;
    static void sync(Context c){
        Context app=c.getApplicationContext();
        if(firstSync){
            firstSync=false;
            if(enabled(app) && VoiceStock.hasRecovery(prefs(app)) &&
                    (VoiceStock.interrupted(prefs(app)) || !prefs(app).contains(VERIFIED))){
                off(app,"Переключение прервано. Включите помощника ещё раз.");
                return;
            }
        }
        if(!enabled(app)){
            if(recovering(app) && !restoring)off(app,"");
            return;
        }
        // An update can require new files before Android rebinds the key service.
        // Return the key now. The settings page shows the current download size.
        if(!VoicePack.ready(app)){off(app,"");return;}
        if(!mic(app)){off(app,"Нет доступа к микрофону.");return;}
        if(active==null){
            int epoch=revision;
            ui.postDelayed(()->{
                if(epoch==revision && enabled(app) && active==null)off(app,"Нет доступа к кнопке на руле.");
            },15000);
        }
    }

    static void enable(Context c){
        if(enabled(c) || active==null || !mic(c) || VoicePack.busy || restoring || recovering(c) ||
                !VoicePack.ready(c))return;
        prefs(c).edit().putBoolean(ENABLED,true).apply();
        active.prepare();
    }

    static void off(Context c,String reason){
        if(restoring)return;
        Context app=c.getApplicationContext();
        final int epoch=++revision;
        prefs(app).edit().putBoolean(ENABLED,false).remove(VERIFIED).apply();
        VoiceService service=active;
        if(service!=null)service.disarm();
        restoring=true;
        status=VoiceStock.hasRecovery(prefs(app))?"Возвращаем iFlytek…":reason;
        worker.execute(()->{
            if(service!=null)service.release();
            if(epoch!=revision)return;
            try{
                new VoiceStock(app).restore();
                if(epoch==revision)status=reason;
            }catch(Exception e){
                warn("restore",e);
                if(epoch==revision)status="Package operation unresolved".equals(e.getMessage()) || "Service operation unresolved".equals(e.getMessage())?
                        "Результат переключения iFlytek не подтверждён. Повторите восстановление.":
                        "Не удалось вернуть iFlytek. Проверьте доступ к ГУ и повторите.";
            }finally{if(epoch==revision)restoring=false;}
        });
    }

    private static void warn(String operation,Throwable failure){
        Log.w("Purragan","Voice "+operation+" "+failure.getClass().getSimpleName());
    }

    private boolean filter(boolean on){
        try{
            AccessibilityServiceInfo info=getServiceInfo();
            if(info==null){
                Log.w("Purragan","Voice key filter unavailable");
                return false;
            }
            int flag=AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            boolean filtering=(info.flags&flag)!=0;
            if(filtering==on)return true;
            if(on)info.flags|=flag;
            else info.flags&=~flag;
            setServiceInfo(info);
            return true;
        }catch(RuntimeException failure){
            // A disappearing binding must not interrupt stock assistant recovery.
            warn("key filter",failure);
            return false;
        }
    }

    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        if(active==this)return;
        if(active!=null)active.disconnect();
        active=this;
        island=new VoiceIsland(this);
        sync(this);
        if(enabled(this))prepare();
        else filter(false);
    }

    private void loadFailed(String reason){
        // When verification isolated a broken part, show the live download
        // instructions. A previous failure must not survive its repair.
        off(this,VoicePack.ready(this)?reason:"");
    }

    private VoiceEngine load()throws Exception{
        if(loading!=null){
            try{engine=loading.get();}
            finally{loading=null;}
        }
        if(engine==null)engine=new VoiceEngine(VoicePack.catalog(this));
        return engine;
    }
    // Only the voice worker adopts or closes engines. A cancelled capture leaves
    // the same load available for the next press, without holding audio focus.
    private FutureTask<VoiceEngine> loading;
    private VoiceEngine readyEngine()throws Exception{
        if(engine!=null)return engine;
        if(loading==null){
            FutureTask<VoiceEngine> task=new FutureTask<>(()->new VoiceEngine(VoicePack.catalog(this)));
            new Thread(()->{
                task.run();
                worker.execute(()->{
                    // Finish a background preload only if a capture hasn't adopted it.
                    if(loading==task)preload(idleGeneration,revision);
                });
            },"voice-model-load").start();
            loading=task;
        }
        return loading.isDone()?load():null;
    }
    private void release(){
        if(loading!=null){
            try{load();}catch(Exception failure){warn("close pending",failure);}
        }
        if(engine==null)return;
        try{engine.close();}catch(RuntimeException failure){warn("close",failure);}
        finally{engine=null;}
    }

    private boolean current(int epoch){return revision==epoch && active==this && enabled(this);}
    private boolean currentWithMic(int epoch){
        if(!current(epoch))return false;
        if(mic(this))return true;
        ui.post(()->{if(current(epoch))off(this,"Нет доступа к микрофону.");});
        return false;
    }

    private void prepare(){
        int epoch=++revision;
        control.stop();
        status="Проверяем голосовой пакет…";
        worker.execute(()->{
            try{
                if(!currentWithMic(epoch))return;
                load();
                if(!currentWithMic(epoch))return;
                try{
                    NotificationManager manager=getSystemService(NotificationManager.class);
                    manager.createNotificationChannel(new NotificationChannel("voice","Голос",NotificationManager.IMPORTANCE_LOW));
                    recording=new Notification.Builder(this,"voice").setSmallIcon(getApplicationInfo().icon)
                            .setContentTitle("Purragan").setContentText("Голосовая команда").build();
                }catch(RuntimeException failure){
                    warn("foreground",failure);
                    ui.post(()->{if(current(epoch))off(this,"ГУ не разрешило запуск микрофона.");});
                    return;
                }
                ui.post(()->{
                    if(!currentWithMic(epoch))return;
                    if(!filter(true)){off(this,"Нет доступа к кнопке на руле.");return;}
                    if(Build.FINGERPRINT.equals(prefs(this).getString(VERIFIED,"")))activate(epoch);
                    else{
                        control.prepare(true);
                        status="Нажмите кнопку микрофона на руле для проверки.";
                        ui.postDelayed(expire,60000);
                    }
                });
            }catch(Exception | LinkageError | OutOfMemoryError e){
                warn("load",e);
                ui.post(()->{if(current(epoch))loadFailed("Голосовой пакет не запустился. Проверьте разрешения и файлы.");});
            }
        });
    }

    private void activate(int epoch){
        ui.removeCallbacks(expire);
        status="Переключаем помощника…";
        worker.execute(()->{
            try{
                if(!currentWithMic(epoch))return;
                ReceiverInstaller.installed(this);
                stockResident=new VoiceStock(this).take(()->current(epoch));
                MicSession.assistant(this,true,()->current(epoch) && mic(this));
                ui.post(()->{
                    if(!currentWithMic(epoch))return;
                    prefs(this).edit().putString(VERIFIED,Build.FINGERPRINT).apply();
                    armed=true;
                    control.prepare(false);
                    status=stockResident?"Проверьте микрофон. Нажмите кнопку на руле и скажите команду.":
                            "Готов. Нажмите кнопку микрофона на руле.";
                    idle();
                });
            }catch(Exception e){
                warn("switch",e);
                String reason="Stock service not detached".equals(e.getMessage())?"Служба кнопки iFlytek осталась включена.":
                        "Stock access denied".equals(e.getMessage())?"ГУ отказало в доступе к управлению iFlytek.":
                        "Отключение iFlytek не подтверждено. Проверьте локальный доступ к ГУ.";
                ui.post(()->{if(current(epoch))off(this,reason);});
            }
        });
    }

    private boolean handoffEnabled(int mode){
        return mode!=HOLD_OFF && active==this && armed && enabled(this) && PhoneWindowService.visible()
                && holdMode(this)==mode;
    }

    private boolean handoffReady(int mode,long selection,long epoch,long session){
        return handoffEnabled(mode) && holdRevision==selection && PhoneWindowService.projectionEpoch()==epoch
                && PhoneWindowService.handoffSession()==session && !MicSession.inCall()
                && (mode==HOLD_LEGACY || (session>0 && ReceiverInstaller.ready));
    }

    private void endHold(){
        if(hold!=null)ui.removeCallbacks(hold);
        hold=null;
        shortFailure=null;
        shortVisual=null;
        CountDownLatch gate=deciding;
        deciding=null;
        if(gate!=null)gate.countDown();
    }

    private void longPress(long ticket,int mode,long selection,long epoch,long session){
        if(hold==null)return;
        if(!control.valid(ticket)){endHold();return;}
        boolean launch=handoffReady(mode,selection,epoch,session);
        cancel();
        if(!launch){
            if(mode>=HOLD_CHATGPT && handoffEnabled(mode) && !ReceiverInstaller.ready)
                status=NEED_RECEIVER;
            return;
        }
        long cancelled=control.ticket();
        // Queue behind session.finally so the phone gets a free microphone.
        worker.execute(()->ui.post(()->{
            if(control.ticket()!=cancelled || !handoffReady(mode,selection,epoch,session))return;
            boolean legacy=mode==HOLD_LEGACY;
            Intent request=new Intent(legacy?dev.univ.nyanui.NyanHome.CHATGPT:dev.univ.nyanui.NyanHome.CALL_SHORTCUT)
                    .setPackage("dev.fio.livi").putExtra("dashboard",prefs(this).getBoolean(DASH,true));
            if(!legacy)request.putExtra("mode",mode==HOLD_CHATGPT?"chatgpt":"dot");
            if(session>0)request.putExtra(dev.univ.nyanui.NyanHome.HANDOFF_SESSION,session);
            island.handoff();
            ui.postDelayed(dismiss,VoiceIsland.HANDOFF_MS+20);
            sendBroadcast(request,"dev.fio.livi.NYAN_CONTROL");
        }));
    }

    @Override protected boolean onKeyEvent(KeyEvent event){
        if(event.getKeyCode()!=VoiceControl.VOICE || active!=this || !enabled(this))return false;
        if(event.isCanceled() && event.getAction()==KeyEvent.ACTION_DOWN)return false;
        if(hold!=null && event.getAction()==KeyEvent.ACTION_UP && event.getDownTime()==holdDown){
            if(event.isCanceled())cancel();
            else if(event.getEventTime()-holdDown>=HOLD_MS)hold.run();
            else {
                Runnable failure=shortFailure,visual=shortVisual;
                endHold();
                if(visual!=null)visual.run();
                if(failure!=null)failure.run();
            }
        }
        switch(control.key(event.getKeyCode(),event.getAction(),event.getRepeatCount(),event.getDownTime())){
            case PASS:return false;
            case VERIFY:activate(revision);break;
            case START:
                endHold();
                long ticket=control.ticket();
                int mode=holdMode(this);
                if(handoffEnabled(mode)){
                    holdDown=event.getDownTime();
                    deciding=new CountDownLatch(1);
                    long selection=holdRevision,epoch=PhoneWindowService.projectionEpoch(),session=PhoneWindowService.handoffSession();
                    hold=()->longPress(ticket,mode,selection,epoch,session);
                    ui.postDelayed(hold,HOLD_MS);
                }
                begin(ticket);
                break;
            case CANCEL:cancel();break;
            default:break;
        }
        return true;
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event){}
    @Override public void onInterrupt(){if(control.active())cancel();}
    @Override public boolean onUnbind(Intent intent){
        disconnect();
        return super.onUnbind(intent);
    }
    @Override public void onDestroy(){disconnect();super.onDestroy();}
    private void disconnect(){
        if(active!=this)return;
        active=null;
        disarm();
        worker.execute(this::release);
        // Let Android rebind after a transient disconnect. sync() already
        // restores iFlytek if key access is still absent after startup.
        sync(this);
    }
    private void disarm(){
        ui.removeCallbacks(expire);
        leaveIdle();
        armed=false;
        worker.execute(()->MicSession.assistant(this,false,()->true));
        control.stop();
        cancel();
        if(active==this)filter(false);
    }
    private void cancel(){
        control.cancel();
        endHold();
        ui.removeCallbacks(dismiss);
        island.hide();
        stopForeground(true);
        if(armed)idle();
    }

    private void begin(long ticket){
        long pressed=SystemClock.elapsedRealtime();
        ui.removeCallbacks(dismiss);
        leaveIdle();
        if(!mic(this)){off(this,"Нужен доступ к микрофону.");return;}
        try{
            startForeground(78,recording);
        }catch(RuntimeException e){
            warn("foreground",e);
            off(this,"ГУ не разрешило запуск микрофона.");
            return;
        }
        // Capture immediately, but do not flash the local assistant while a hold is undecided.
        if(hold==null)island.processing();
        else shortVisual=island::processing;
        worker.execute(()->session(ticket,pressed));
    }

    private void post(long ticket,Runnable work){
        ui.post(()->{if(control.valid(ticket))work.run();});
    }
    private void visual(long ticket,Runnable work){
        post(ticket,()->{if(hold!=null)shortVisual=work;else work.run();});
    }
    private void finish(long ticket,String message){
        post(ticket,()->{
            if(hold!=null){
                shortFailure=()->finish(ticket,message);
                return;
            }
            control.cancel();
            endHold();
            stopForeground(true);
            if(message!=null)island.message(message);
            ui.postDelayed(dismiss,2600);
            idle();
        });
    }

    private static final String REPEAT_COMMAND="Повторите, пожалуйста?";

    // Exactly one answer per question. Close the tap window before ASR so even
    // a queued click from the previous question cannot take over a later turn.
    private String listen(long ticket,VoiceAudio audio,BooleanSupplier valid,
                          BooleanSupplier connected,String question,boolean retry)throws Exception{
        final int waiting=-1,closed=-2;
        AtomicInteger choice=new AtomicInteger(waiting);
        BooleanSupplier listening=()->valid.getAsBoolean() && choice.get()==waiting;
        short[] pcm=null;
        int selected;
        try{
            if(question!=null){
                String[] choices=engine.nlu.choices();
                boolean speech=prefs(this).getBoolean(SPEECH,true);
                FutureTask<Boolean> show=new FutureTask<>(()->valid.getAsBoolean() &&
                        island.question(question,retry,choices,index->{
                            if(control.valid(ticket))choice.compareAndSet(waiting,index);
                        },speech));
                boolean visible=false;
                try{visible=ui.post(show) && show.get();}
                catch(ExecutionException failure){warn("question view",failure.getCause());}
                boolean spoken=false;
                if(speech){
                    try{spoken=audio.speak(engine,question,()->listening.getAsBoolean() && connected.getAsBoolean());}
                    catch(Exception failure){warn("question",failure);}
                }
                if(!visible && !spoken){finish(ticket,"Уточнение недоступно");return null;}
                long until=SystemClock.elapsedRealtime()+(spoken?160:1200);
                while(listening.getAsBoolean() && SystemClock.elapsedRealtime()<until)SystemClock.sleep(20);
            }
            if(listening.getAsBoolean()){
                boolean command=question==null || REPEAT_COMMAND.equals(question);
                try{pcm=audio.record(()->{
                    VoiceEngine ready=readyEngine();
                    return ready==null?null:ready.asr;
                },()->visual(ticket,island::listening),
                        value->post(ticket,()->{if(hold==null)island.level(value);}),listening,command,stockResident && question==null);}
                catch(IOException | IllegalStateException unavailable){
                    if(listening.getAsBoolean()){
                        warn("capture",unavailable);
                        String reason=audio.available()?"Микрофон занят":"Микрофон занят связью";
                        post(ticket,()->status=reason+" · "+audio.signal());
                        finish(ticket,reason);
                        return null;
                    }
                }
            }
        }finally{selected=choice.getAndSet(closed);}
        if(!valid.getAsBoolean())return null;
        visual(ticket,island::processing);
        if(!audio.available()){
            post(ticket,()->status="Микрофон занят связью");
            finish(ticket,"Микрофон занят связью");
            return null;
        }
        if(engine==null){
            finish(ticket,audio.inputError()!=null?audio.inputError():"Модели ещё загружаются");
            return null;
        }
        if(question==null)engine.nlu.reset();
        if(selected>=0)return engine.nlu.select(selected);
        String text=pcm==null?"":engine.asr.recognize(pcm);
        if(!connected.getAsBoolean())return null;
        String error=audio.inputError();
        String packet=error==null?engine.nlu.accept(text):"";
        String result=error!=null?error:pcm==null?"Речь не выделена":text.isEmpty()?"Речь не распознана":
                packet.isEmpty()?"Команда не распознана":"Речь распознана";
        String diagnostic=result+" · "+audio.signal();
        android.util.Log.i("Purragan","Voice "+diagnostic);
        post(ticket,()->status=diagnostic);
        if(error!=null && (question!=null || VoiceAudio.LIMIT_REACHED.equals(error))){finish(ticket,error);return null;}
        if(question==null && text.isEmpty() && packet.isEmpty())audio.retryInput();
        return packet;
    }

    private volatile boolean stockResident;

    private void session(long ticket,long pressed){
        AtomicBoolean focusLost=new AtomicBoolean();
        BooleanSupplier valid=()->!focusLost.get() && control.valid(ticket) && active==this && enabled(this);
        if(!valid.getAsBoolean())return;
        Runnable lost=()->{
            if(focusLost.compareAndSet(false,true))post(ticket,this::cancel);
        };
        VoiceAudio audio=new VoiceAudio(this,lost,prefs(this).getBoolean(PAUSE,false));
        audio.pressed=pressed;
        // SCO/mode changes can precede both the HFP broadcast and the focus callback.
        // Keep the high-frequency recorder loop on MicInput.canRead.
        BooleanSupplier connected=()->{
            if(!valid.getAsBoolean())return false;
            if(audio.available())return valid.getAsBoolean();
            lost.run();
            return false;
        };
        MicSession session=MicSession.claim(this,lost);
        if(session==null){
            finish(ticket,MicSession.inCall()?"Микрофон занят связью":"Идёт проверка микрофона");
            return;
        }
        try{
            if(!valid.getAsBoolean())return;
            String refusal=audio.request();
            if(VoiceAudio.DENIED.equals(refusal) && stockResident && valid.getAsBoolean() && audio.available()){
                SystemClock.sleep(200);
                if(!valid.getAsBoolean())return;
                refusal=audio.request();
            }
            if(refusal!=null){
                android.util.Log.i("Purragan","Voice request refused "+refusal);
                finish(ticket,refusal);
                return;
            }
            session.prepareVoice(connected);
            boolean repeatAnswer=false;
            String question=null;
            while(connected.getAsBoolean()){
                String packet=listen(ticket,audio,valid,connected,question,repeatAnswer);
                if(packet==null || !connected.getAsBoolean())return;
                // Capture starts on DOWN, but an undecided gesture must never speak, ask, or actuate the car.
                CountDownLatch gate=deciding;
                if(gate!=null){
                    if(!gate.await(HOLD_MS+300,TimeUnit.MILLISECONDS)){
                        post(ticket,this::cancel);
                        return;
                    }
                    if(!connected.getAsBoolean())return;
                }
                boolean asking=packet.startsWith("?");
                String target=asking?engine.nlu.pendingTarget():packet;
                if(target.contains("trunk")){
                    StringBuilder kept=new StringBuilder();
                    for(String action:target.split(" ")){
                        if(action.equals("trunk") || action.startsWith("trunk:"))continue;
                        if(kept.length()>0)kept.append(' ');
                        kept.append(action);
                    }
                    target=kept.toString();
                    if(target.isEmpty()){post(ticket,this::cancel);return;}
                    if(!asking)packet=target;
                }
                if(packet.equals("cancel")){post(ticket,this::cancel);return;}
                String unsupported=asking || !target.contains(" ")?VoiceActions.unavailable(target):null;
                if(unsupported!=null){finish(ticket,unsupported);return;}
                if(packet.startsWith("!")){
                    String reason=packet.substring(1);
                    post(ticket,()->island.message(reason));
                    if(prefs(this).getBoolean(SPEECH,true)){
                        try{audio.speak(engine,reason,connected);}
                        catch(Exception failure){warn("hint",failure);}
                    }
                    finish(ticket,null);
                    return;
                }
                if(packet.startsWith("?") || (packet.isEmpty() && question==null)){
                    String next=packet.isEmpty()?REPEAT_COMMAND:packet.substring(1);
                    repeatAnswer=next.equals(question);
                    question=next;
                    continue;
                }
                if(packet.isEmpty()){finish(ticket,"Не удалось понять команду");return;}
                if(!connected.getAsBoolean())return;
                VoiceActions.Result action=VoiceActions.dispatch(this,null,packet,connected);
                if(!connected.getAsBoolean())return;
                String outcome=action.outcome;
                if(outcome.startsWith("!")){finish(ticket,outcome.substring(1));return;}
                boolean reading=outcome.startsWith("?");
                String result=reading?outcome.substring(1):outcome;
                boolean partial=action.partial || engine.nlu.skipped();
                post(ticket,()->island.result(action.packet,result,partial,action.samples));
                try{
                    boolean spoken=reading && audio.speak(engine,result,connected);
                    if(!spoken && prefs(this).getBoolean(SOUND,true))audio.play(engine.signal,connected);
                }catch(Exception e){warn("feedback",e);}
                post(ticket,()->{
                    control.cancel();
                    stopForeground(true);
                    ui.postDelayed(dismiss,2100);
                    idle();
                });
                return;
            }
        }catch(ExecutionException failure){
            warn("reload",failure);
            post(ticket,()->loadFailed("Голосовой пакет не запустился. Проверьте файлы."));
        }catch(LinkageError | OutOfMemoryError error){
            warn("session",error);
            post(ticket,()->off(this,"Ошибка голосового помощника. Проверьте микрофон и пакет."));
        }catch(Exception failure){
            warn("session",failure);
            if(!mic(this))post(ticket,()->off(this,"Нужен доступ к микрофону."));
            else finish(ticket,"Не удалось выполнить команду");
        }finally{
            try{
                if(engine!=null){
                    engine.nlu.reset();
                    engine.asr.reset();
                }
            }finally{
                try{audio.release();}
                finally{session.close();}
            }
        }
    }
}
