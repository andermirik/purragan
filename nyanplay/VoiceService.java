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
import java.util.function.BooleanSupplier;

/** A key-only accessibility binding. No launcher, voice intent, window access or hotword. */
public final class VoiceService extends AccessibilityService {
    static final String ENABLED="voice_enabled",SOUND="voice_signal",SPEECH="voice_questions";
    static final String KEEP="voice_keep_models";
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
    private boolean armed;
    private final Runnable dismiss=()->island.hide();
    private final Runnable expire=()->{if(!armed && enabled(this))off(this,"Кнопка не обнаружена. Проверьте доступ и повторите.");};
    private volatile long idleGeneration;
    private Runnable unload;

    static void memoryChanged(){
        VoiceService service=active;
        if(service!=null && service.armed && !service.control.active())service.idle();
    }
    private boolean keep(){return prefs(this).getBoolean(KEEP,false);}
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
        worker.execute(()->{
            if(engine!=null || generation!=idleGeneration || !current(epoch) || control.active() || !keep())return;
            try{load();}
            catch(Exception | LinkageError | OutOfMemoryError error){
                warn("preload",error);
                ui.post(()->{
                    if(generation==idleGeneration && current(epoch) && keep())
                        off(this,"Не удалось загрузить модели в память. Проверьте пакет и свободную память ГУ.");
                });
            }
        });
    }

    private static SharedPreferences prefs(Context c){return c.getSharedPreferences(PlaySettings.PREFERENCES,0);}
    static boolean enabled(Context c){return prefs(c).getBoolean(ENABLED,false);}
    static boolean connected(){return active!=null;}
    static String label(){return status;}
    static boolean recovering(Context c){return !enabled(c) && prefs(c).contains(VoiceStock.ORIGINAL);}
    static boolean mic(Context c){return c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;}

    static void sync(Context c){
        Context app=c.getApplicationContext();
        if(!enabled(app)){
            if(recovering(app) && !restoring)off(app,"");
            return;
        }
        if(!mic(app)){off(app,"Нет доступа к микрофону.");return;}
        if(active==null){
            int epoch=revision;
            ui.postDelayed(()->{
                if(epoch==revision && enabled(app) && active==null)off(app,"Нет доступа к кнопке на руле.");
            },15000);
        }
    }

    static void enable(Context c){
        if(enabled(c) || active==null || !mic(c) || VoicePack.busy || restoring)return;
        prefs(c).edit().putBoolean(ENABLED,true).apply();
        active.prepare();
    }

    static void off(Context c,String reason){
        Context app=c.getApplicationContext();
        final int epoch=++revision;
        prefs(app).edit().putBoolean(ENABLED,false).remove(VERIFIED).apply();
        VoiceService service=active;
        if(service!=null)service.disarm();
        restoring=true;
        status=prefs(app).contains(VoiceStock.ORIGINAL)?"Возвращаем iFlytek…":reason;
        worker.execute(()->{
            if(service!=null)service.release();
            if(epoch!=revision)return;
            try{
                new VoiceStock(app).restore();
                if(epoch==revision)status=reason;
            }catch(Exception e){
                warn("restore",e);
                status="Не удалось вернуть iFlytek. Проверьте доступ к ГУ и повторите.";
            }finally{if(epoch==revision)restoring=false;}
        });
    }

    private static void warn(String operation,Throwable failure){
        Log.w("Purragan","Voice "+operation+" "+failure.getClass().getSimpleName());
    }

    private void filter(boolean on){
        AccessibilityServiceInfo info=getServiceInfo();
        if(info==null)return;
        if(on)info.flags|=AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        else info.flags&=~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(info);
    }

    @Override protected void onServiceConnected(){
        super.onServiceConnected();
        if(active==this)return;
        active=this;
        island=new VoiceIsland(this);
        if(enabled(this))prepare();
        else{filter(false);sync(this);}
    }

    private VoiceEngine load()throws Exception{
        if(engine==null)engine=new VoiceEngine(VoicePack.catalog(this));
        return engine;
    }
    private void release(){
        if(engine==null)return;
        try{engine.close();}catch(RuntimeException failure){warn("close",failure);}
        finally{engine=null;}
    }

    private boolean current(int epoch){return revision==epoch && active==this && enabled(this);}
    private void prepare(){
        int epoch=++revision;
        control.stop();
        status="Проверяем голосовой пакет…";
        worker.execute(()->{
            try{
                if(!current(epoch))return;
                if(!mic(this))throw new IOException("Permission absent");
                load();
                ui.post(()->{
                    if(!current(epoch))return;
                    filter(true);
                    if(Build.FINGERPRINT.equals(prefs(this).getString(VERIFIED,"")))activate(epoch);
                    else{
                        control.prepare(true);
                        status="Нажмите кнопку микрофона на руле для проверки.";
                        ui.postDelayed(expire,60000);
                    }
                });
            }catch(Exception | LinkageError | OutOfMemoryError e){
                warn("load",e);
                ui.post(()->{if(current(epoch))off(this,"Голосовой пакет не запустился. Проверьте разрешения и файлы.");});
            }
        });
    }

    private void activate(int epoch){
        ui.removeCallbacks(expire);
        status="Переключаем помощника…";
        worker.execute(()->{
            try{
                if(!current(epoch))return;
                boolean resident=new VoiceStock(this).take(()->current(epoch));
                ui.post(()->{
                    if(!current(epoch))return;
                    prefs(this).edit().putString(VERIFIED,Build.FINGERPRINT).apply();
                    armed=true;
                    control.prepare(false);
                    status=resident?"Готов. Пакет iFlytek отключён, выгрузка процесса не подтверждена.":
                            "Готов. Нажмите кнопку микрофона на руле.";
                    idle();
                });
            }catch(Exception e){
                warn("switch",e);
                ui.post(()->{if(current(epoch))off(this,"Не удалось отключить iFlytek. Проверьте локальный доступ к ГУ.");});
            }
        });
    }

    @Override protected boolean onKeyEvent(KeyEvent event){
        if(event.getKeyCode()!=VoiceControl.VOICE || active!=this || !enabled(this))return false;
        switch(control.key(event.getKeyCode(),event.getAction(),event.getRepeatCount())){
            case PASS:return false;
            case VERIFY:activate(revision);break;
            case START:begin(control.ticket());break;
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
        if(enabled(this))off(this,"Служба кнопки отключена.");
    }
    private void disarm(){
        ui.removeCallbacks(expire);
        leaveIdle();
        armed=false;
        control.stop();
        cancel();
        if(active==this)filter(false);
    }
    private void cancel(){
        control.cancel();
        ui.removeCallbacks(dismiss);
        island.hide();
        stopForeground(true);
        if(armed)idle();
    }

    private void begin(long ticket){
        ui.removeCallbacks(dismiss);
        leaveIdle();
        if(!mic(this)){off(this,"Нужен доступ к микрофону.");return;}
        try{
            NotificationManager manager=getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel("voice","Голос",NotificationManager.IMPORTANCE_LOW));
            startForeground(78,new Notification.Builder(this,"voice").setSmallIcon(getApplicationInfo().icon)
                    .setContentTitle("Purragan").setContentText("Голосовая команда").build());
        }catch(RuntimeException e){
            warn("foreground",e);
            off(this,"ГУ не разрешило запуск микрофона.");
            return;
        }
        island.processing();
        worker.execute(()->session(ticket));
    }

    private void post(long ticket,Runnable work){
        ui.post(()->{if(control.valid(ticket))work.run();});
    }
    private void finish(long ticket,String message){
        post(ticket,()->{
            control.cancel();
            stopForeground(true);
            island.message(message);
            ui.postDelayed(dismiss,2600);
            idle();
        });
    }

    private void session(long ticket){
        BooleanSupplier valid=()->control.valid(ticket) && active==this && enabled(this);
        if(!valid.getAsBoolean())return;
        VoiceAudio audio=new VoiceAudio(this,valid,()->post(ticket,this::cancel));
        try{
            if(!audio.request()){
                finish(ticket,"Звуковой канал занят");
                return;
            }
            VoiceEngine source=load();
            source.nlu.reset();
            try(CarServiceAdapter car=CarServiceAdapter.open(this,()->{})){
                boolean answering=false,retried=false;
                while(valid.getAsBoolean()){
                    post(ticket,island::listening);
                    short[] pcm;
                    try{
                        pcm=audio.record(source.asr,value->post(ticket,()->island.level(value)));
                    }catch(IOException | IllegalStateException unavailable){
                        warn("capture",unavailable);
                        finish(ticket,"Микрофон занят");
                        return;
                    }
                    if(!valid.getAsBoolean())return;
                    post(ticket,island::processing);
                    String text=pcm==null?"":source.asr.recognize(pcm);
                    if(!valid.getAsBoolean())return;
                    String packet=source.nlu.accept(text);
                    if(!valid.getAsBoolean())return;
                    if(packet.equals("cancel")){post(ticket,this::cancel);return;}
                    if(packet.startsWith("?") || (packet.isEmpty() && !answering && !retried)){
                        if(packet.isEmpty())retried=true;
                        else answering=true;
                        String question=packet.isEmpty()?"Повторите, пожалуйста?":packet.substring(1);
                        if(question.contains("багажник") || question.contains("профиль")){
                            finish(ticket,question.contains("багажник")?"Голосовое управление багажником недоступно":"Управление профилями недоступно");
                            return;
                        }
                        post(ticket,()->island.message(question));
                        if(prefs(this).getBoolean(SPEECH,true)){
                            try{audio.play(source.prompt(question));}
                            catch(Exception e){warn("question",e);SystemClock.sleep(1200);}
                        }else SystemClock.sleep(1200);
                        if(valid.getAsBoolean())SystemClock.sleep(160);
                        continue;
                    }
                    if(packet.isEmpty()){finish(ticket,"Не удалось понять команду");return;}
                    String outcome=VoiceActions.run(this,car,packet,valid);
                    if(!valid.getAsBoolean())return;
                    if(outcome.startsWith("!")){finish(ticket,outcome.substring(1));return;}
                    boolean reading=outcome.startsWith("?");
                    String result=reading?outcome.substring(1):outcome;
                    post(ticket,()->island.result(packet,result));
                    try{
                        if(reading)audio.play(source.prompt(result));
                        else if(prefs(this).getBoolean(SOUND,true))audio.play(source.signal);
                    }catch(Exception e){warn("feedback",e);}
                    post(ticket,()->{
                        control.cancel();
                        stopForeground(true);
                        ui.postDelayed(dismiss,2100);
                        idle();
                    });
                    return;
                }
            }
        }catch(Exception | LinkageError | OutOfMemoryError error){
            warn("session",error);
            post(ticket,()->off(this,"Ошибка голосового помощника. Проверьте микрофон и пакет."));
        }finally{
            if(engine!=null){
                engine.nlu.reset();
                engine.asr.reset();
            }
            audio.release();
        }
    }
}
