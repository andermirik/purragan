package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import static dev.univ.nyanplay.MicGain.*;

/** One coalesced request per wake, change of preference or SCO opening. No idle polling. */
final class MicGainMemory {
    private static final String KEY="mcu_mic_target",BASE="mcu_mic_initial";
    private static volatile String status="Нет подтверждения от ГУ.";
    private static SharedPreferences prefs(Context c){
        return c.getSharedPreferences(PlaySettings.PREFERENCES,0);
    }
    // A missing choice uses full DSP gain. Explicit NONE and zero are both meaningful.
    static int wanted(Context c){return valid(prefs(c).getInt(KEY,MAX));}
    static int initial(Context c){return valid(prefs(c).getInt(BASE,NONE));}
    static String label(Context c){
        int n=wanted(c);
        if(n==NONE)return "Purragan не меняет уровень DSP.";
        return (prefs(c).contains(KEY)?"Сохранено ":"По умолчанию ")+n+" из "+MAX+". "+status;
    }
    static void choose(Context c,int n){
        if(valid(n)!=n)throw new IllegalArgumentException();
        prefs(c).edit().putInt(KEY,n).apply();
        status="Ожидаем ГУ…";
        HfpGainService.sync(c,true);
    }
    static void unavailable(){status="Нет подтверждения от ГУ.";}

    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Handler worker;
    private volatile int revision;
    private CarServiceAdapter adapter;
    private boolean started;
    MicGainMemory(Context context,Handler worker){
        this.app=context.getApplicationContext();
        this.worker=worker;
    }

    void cancel(){
        revision++;
        main.removeCallbacksAndMessages(null);
        if(adapter!=null)adapter.close();
        adapter=null;
        started=false;
    }

    void schedule(int delay){
        cancel();
        int n=wanted(app);
        if(n==NONE)return;
        status="Ожидаем ГУ…";
        int ticket=revision;
        main.postDelayed(()->{
            if(ticket!=revision || wanted(app)!=n)return;
            try {
                adapter=CarServiceAdapter.open(app,()->connected(ticket,n));
                main.postDelayed(()->finish(ticket,NONE),10000);
            }catch(RuntimeException | LinkageError error){finish(ticket,NONE);}
        },delay);
    }

    private void connected(int ticket,int n){
        if(ticket!=revision || started || adapter==null)return;
        if(!adapter.isConnected()){
            if(adapter.status()!=CarServiceAdapter.Status.CONNECTING)finish(ticket,NONE);
            return;
        }
        started=true;
        CarServiceAdapter car=adapter;
        long generation=car.generation();
        worker.post(()->{
            if(ticket!=revision)return;

            try{
                applyLevel(new Device(car,generation,ticket,n),ticket,n,2);
            }catch(Exception | LinkageError error){
                failed(ticket,error);
            }
        });
    }

    private void applyLevel(Port device,int ticket,int n,int retries){
        if(ticket!=revision)return;
        try{
            SharedPreferences settings=prefs(app);
            // Give the HU time to expose the original level on first automatic
            // use, without blocking SCO events or changing manual saves.
            boolean retry=retries>0 && !settings.contains(KEY) && !settings.contains(BASE);
            Result result=MicGain.apply(device,n,retry,previous->{
                if(settings.contains(BASE))return;
                // commit() updates the in-memory map even if the disk write fails.
                if(!settings.edit().putInt(BASE,previous).commit()){
                    settings.edit().remove(BASE).commit();
                    throw new IllegalStateException("Initial level not saved");
                }
            });
            if(result==Result.RETRY_READ)worker.postDelayed(()->applyLevel(device,ticket,n,retries-1),150);
            else if(result==Result.SENT)verify(device,ticket,n,4);
            else main.post(()->finish(ticket,result==Result.MATCHED && device.current()?n:NONE));
        }catch(Exception | LinkageError error){
            failed(ticket,error);
        }
    }

    private void failed(int ticket,Throwable error){
        android.util.Log.w("Purragan","Mic DSP "+error.getClass().getSimpleName());
        main.post(()->finish(ticket,NONE));
    }

    private void verify(Port device,int ticket,int n,int remaining){
        // Leave the HFP worker free for a SCO close between readbacks.
        worker.postDelayed(()->{
            if(ticket!=revision)return;
            try{
                if(device.current() && device.read()==n){
                    main.post(()->finish(ticket,device.current()?n:NONE));
                    return;
                }
                if(remaining>1 && device.current()){
                    verify(device,ticket,n,remaining-1);
                    return;
                }
            }catch(Exception | LinkageError error){
                android.util.Log.w("Purragan","Mic readback "+error.getClass().getSimpleName());
            }
            main.post(()->finish(ticket,NONE));
        },100);
    }

    private void finish(int ticket,int result){
        if(ticket!=revision)return;
        status=result==NONE?"Нет подтверждения от ГУ.":"ГУ подтвердило "+result+".";
        cancel();
    }

    private final class Device implements Port {
        private final CarServiceAdapter car;
        private final long generation;
        private final int ticket,n;
        private final android.car.hardware.property.CarPropertyManager properties;
        Device(CarServiceAdapter car,long generation,int ticket,int n)throws Exception{
            this.car=car;
            this.generation=generation;
            this.ticket=ticket;
            this.n=n;
            properties=car.manager("property",android.car.hardware.property.CarPropertyManager.class);
        }
        public boolean current(){
            return ticket==revision && wanted(app)==n && car.isConnected() && generation==car.generation();
        }
        public int read()throws Exception{
            try{
                android.car.hardware.CarPropertyValue<Integer> v=properties.getProperty(Integer.class,PROPERTY,AREA);
                return v==null?NONE:observation(v.getPropertyId(),v.getAreaId(),v.getStatus(),v.getTimestamp(),v.getValue());
            }catch(SecurityException | IllegalArgumentException denied){throw denied;}
            catch(Exception missing){return NONE;}
        }
        public void write(int target)throws Exception{
            if(current())properties.setProperty(Integer.class,PROPERTY,AREA,target);
        }
    }
}
