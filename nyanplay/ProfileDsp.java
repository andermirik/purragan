package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One background transaction per profile choice or HU startup, independent of track changes. */
final class ProfileDsp {
    static final String KEEP_STOCK="sony_user_eq";
    private static final String MANUAL="sony_listening_mode";
    private static final String BACKUP="sony_before_profile";
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService WORK=Executors.newSingleThreadExecutor();
    private static volatile ProfileDsp current;
    private static volatile String status="";
    private static volatile boolean confirmed;
    private static volatile int finished;

    private final Context app;
    private final SharedPreferences prefs;
    private final int effect,manual;
    private AudioHistory history;
    private int changes;
    private CarServiceAdapter adapter;
    private boolean started;
    private int retries;

    private ProfileDsp(Context c,int effect){
        app=c.getApplicationContext();
        prefs=app.getSharedPreferences(PlaySettings.PREFERENCES,0);
        this.effect=effect;
        manual=manual(c);
    }

    static int manual(Context c){
        int value=c.getSharedPreferences(PlaySettings.PREFERENCES,0).getInt(MANUAL,0);
        for(ProEq.Mode mode:ProEq.Mode.values())if(mode.code==value)return value;
        return 0;
    }
    static void choose(Context c,int mode){
        if(manual(c)==mode){
            if(busy() || confirmed() || (mode==0 && !BluetoothEqService.managesBands() && !hasBackup(c)))return;
        }else c.getSharedPreferences(PlaySettings.PREFERENCES,0).edit().putInt(MANUAL,mode).apply();
        BluetoothEqService.sonyChanged(c);
        LocalWifiService.watch(c);
    }
    static boolean busy(){return current!=null;}
    static void follow(AudioHistory entry){
        if(current!=null)current.history=entry;
    }
    static int finished(){return finished;}
    static boolean hasBackup(Context context){
        return context.getSharedPreferences(PlaySettings.PREFERENCES,0).contains(BACKUP);
    }
    static void stockEdited(Context c){
        // A later restore must respect a manual edit even if all three bands were set to zero.
        if(hasBackup(c))c.getSharedPreferences(PlaySettings.PREFERENCES,0).edit().putBoolean(KEEP_STOCK,true).apply();
    }
    static String label(){return status;}
    static boolean confirmed(){return confirmed;}

    static void cancel(){
        ProfileDsp pending=current;
        current=null;
        if(pending!=null){
            pending.close();
            if(pending.history!=null)pending.history.dsp("Проверка DSP прервана");
        }
        confirmed=false;
        status="";
    }

    static void schedule(Context context,int effect){schedule(context,effect,null);}
    static void schedule(Context context,int effect,AudioHistory history){
        cancel();
        ProfileDsp task=new ProfileDsp(context,effect);
        task.history=history;
        if(effect==0 && task.manual==0 && !hasBackup(context)){
            if(history!=null)history.dsp("DSP без управления");
            return;
        }
        status=effect==0 && hasBackup(context)?"Возвращаем звук ГУ…":"Настраиваем Sony…";
        current=task;
        MAIN.postDelayed(task::connect,effect==0?0:280);
    }

    private void close(){
        MAIN.removeCallbacksAndMessages(null);
        if(adapter!=null)adapter.close();
        adapter=null;
    }

    private void connect(){
        if(current!=this)return;
        try{
            adapter=CarServiceAdapter.open(app,this::connected);
            MAIN.postDelayed(()->finish("DSP не ответил",false),10000);
        }catch(RuntimeException | LinkageError error){finish("Нет связи с DSP",false);}
    }

    private void connected(){
        if(current!=this || started || adapter==null)return;
        if(!adapter.isConnected()){
            if(adapter.status()==CarServiceAdapter.Status.DENIED)finish("Нет доступа к DSP",false);
            else if(adapter.status()!=CarServiceAdapter.Status.CONNECTING)retry();
            return;
        }
        started=true;
        CarServiceAdapter car=adapter;
        long generation=car.generation();
        WORK.execute(()->run(car,generation));
    }

    private void retry(){
        if(current!=this)return;
        close();
        if(++retries>2){finish("DSP не готов",false);return;}
        started=false;
        MAIN.postDelayed(this::connect,1000*retries);
    }

    private void finish(String message,boolean success){
        if(current!=this)return;
        current=null;
        close();
        confirmed=success;
        status=message;
        if(history!=null)history.dsp(!success?(message.isEmpty()?"Возврат DSP завершён":message):
                changes==0?"DSP совпал без записи":"DSP подтверждён  ·  записано параметров "+changes);
        finished++;
    }

    private void run(CarServiceAdapter car,long generation){
        Device device=new Device(car,generation);
        try{
            synchronized(SoundEq.class){
                device.check();
                int part=Settings.Global.getInt(app.getContentResolver(),"car.vehicle.hard.part",-1);
                if(part<0)throw new SonyDsp.NotReady();
                byte[] config=part==0?device.value(byte[].class,SonyDsp.CONFIG,0):null;
                if(part==0 && config.length<=33)throw new SonyDsp.NotReady();
                if(!SonyDsp.supported(config)){
                    MAIN.post(()->finish("Sony DSP недоступен",false));
                    return;
                }
                SonyDsp.apply(device,effect,manual,prefs.getString(BACKUP,null),prefs.getBoolean(KEEP_STOCK,false));
                device.check();
            }
            boolean returning=effect==0 && manual==0;
            MAIN.post(()->finish(returning?"":"ГУ подтвердило",!returning));
        }catch(SonyDsp.NotReady unavailable){
            if(!device.sent)MAIN.post(this::retry);
            else MAIN.post(()->finish("DSP не подтвердил запись",false));
        }catch(SecurityException denied){
            MAIN.post(()->finish("Нет доступа к DSP",false));
        }catch(Exception | LinkageError failure){
            if(!device.sent && !car.isConnected())MAIN.post(this::retry);
            else MAIN.post(()->finish(effect==0?"Возврат DSP не подтверждён":"DSP не подтверждён",false));
        }
    }

    static String inspect(Context context,CarServiceAdapter car,long generation,ProEq target)throws Exception{
        synchronized(SoundEq.class){
            if(current!=null)return "DSP ещё настраивается";
            if(Settings.Global.getInt(context.getContentResolver(),"car.vehicle.hard.part",-1)!=0)
                return "Нет данных внешнего усилителя";
            if(!SonyDsp.supported(readValue(car,generation,byte[].class,SonyDsp.CONFIG,0)))
                return "Sony DSP недоступен";
            int[] values=SonyDsp.read(area->readValue(car,generation,Integer.class,SonyDsp.PROPERTY,area));
            return current==null?SonyDsp.describe(values,BluetoothEqService.managesBands()?target:null,manual(context)):"Во время проверки DSP изменился";
        }
    }

    static <T>T readValue(CarServiceAdapter car,long generation,Class<T> type,int property,int area)throws Exception{
        if(!car.isConnected() || generation!=car.generation())throw new SonyDsp.NotReady();
        android.car.hardware.CarPropertyValue<T> v=car.read(type,property,area);
        if(!car.isConnected() || generation!=car.generation() || v==null || v.getPropertyId()!=property
                || v.getAreaId()!=area || v.getStatus()!=0 || v.getValue()==null)throw new SonyDsp.NotReady();
        return v.getValue();
    }

    private final class Device implements SonyDsp.Port {
        final CarServiceAdapter car;
        final long generation;
        boolean sent;
        Device(CarServiceAdapter car,long generation){this.car=car;this.generation=generation;}
        void check(){
            if(current!=ProfileDsp.this || !car.isConnected() || car.generation()!=generation)
                throw new IllegalStateException("Stale DSP request");
        }
        <T>T value(Class<T> type,int property,int area)throws Exception{
            check();
            T result=readValue(car,generation,type,property,area);
            check();
            return result;
        }
        public int read(int area)throws Exception{return value(Integer.class,SonyDsp.PROPERTY,area);}
        public void write(int area,int value)throws Exception{
            check();
            sent=true;
            car.set(Integer.class,SonyDsp.PROPERTY,area,value);
            changes++;
        }
        public void waitForCallback()throws Exception{Thread.sleep(60);}
        public void remember(String state){
            check();
            if(!prefs.edit().putString(BACKUP,state).remove(KEEP_STOCK).commit())throw new IllegalStateException("DSP backup failed");
        }
    }
}
