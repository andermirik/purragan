package dev.univ.nyanplay;

import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Foreground-only OEM subscriptions through the shared adapter. No polling or writes. */
final class SprintSpeed implements AutoCloseable {
    static final int OPEN_TIMEOUT_MS=2500;
    private static final int SPEED=291504647, GEAR=557921322, VALID=692073501;
    private static final int[] PROPERTIES={SPEED,GEAR,VALID};
    private static final float[] RATES={20,1,1};
    private static final String WAIT_SPEED="Ждём скорость ГУ",WAIT_VALID="Ждём подтверждения скорости";
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Sprint sprint;
    private final CarServiceAdapter adapter;
    private volatile Subscription subscription;
    private volatile boolean closed;
    private long observedGeneration=Long.MIN_VALUE;

    SprintSpeed(Context context,Sprint sprint)throws Exception{
        this.sprint=sprint;
        reset(WAIT_SPEED);
        adapter=CarServiceAdapter.open(context.getApplicationContext(),this::changed);
        changed();
    }

    // Adapter notifications run on MAIN. Don't let a blocking OEM call
    // prolong a zero or an active measurement across a disconnect.
    private void changed(){
        if(closed)return;
        long generation=adapter.generation();
        if(observedGeneration!=generation){
            observedGeneration=generation;
            reset(adapter.isConnected()?WAIT_SPEED:connectionStatus(adapter.status()));
        }
        Subscription source=subscription;
        if(source!=null && current(source))return;
        worker.execute(()->reconcile(generation));
    }

    // Only this queue creates, registers and retires listeners. Closing the
    // adapter after retirement also covers a close during a blocking register.
    private void reconcile(long generation){
        if(closed || adapter.generation()!=generation)return;
        if(!adapter.isConnected()){
            retire();
            CarServiceAdapter.Status state=adapter.status();
            main.post(()->{
                if(!closed && subscription==null && adapter.generation()==generation && !adapter.isConnected())
                    reset(connectionStatus(state));
            });
            return;
        }
        Subscription current=subscription;
        if(current!=null && current.generation==generation && !current.retired)return;
        retire();
        try{
            CarPropertyManager manager=adapter.manager("property",CarPropertyManager.class);
            if(closed || !adapter.isConnected() || adapter.generation()!=generation)return;
            Subscription next=new Subscription(manager,generation);
            subscription=next;
            main.post(()->{
                if(!current(next))return;
                reset(WAIT_SPEED);
                main.postDelayed(next.timeout,OPEN_TIMEOUT_MS);
            });
            for(int i=0;i<PROPERTIES.length;i++){
                if(!current(next)){retire();return;}
                next.subscribe(i);
                if(!current(next)){retire();return;}
            }
        }catch(Exception | LinkageError error){
            log("manager",0,error);
            main.post(()->{
                if(!closed && subscription==null && adapter.isConnected() && adapter.generation()==generation)
                    reset(denied(error)?"ГУ запретило доступ к скорости":"Служба скорости недоступна");
            });
        }
    }

    private boolean current(Subscription source){
        return !closed && !source.retired && subscription==source
                && adapter.isConnected() && adapter.generation()==source.generation;
    }

    private void reset(String message){
        sprint.resetFeed(message,WAIT_VALID);
    }

    private void noSpeed(Subscription source){
        if(!current(source))return;
        if(WAIT_VALID.equals(sprint.validIssue))sprint.validIssue="Нет статуса скорости";
        if(Double.isNaN(sprint.kmh) && WAIT_SPEED.equals(sprint.speedIssue))
            sprint.unavailable("ГУ не передаёт скорость");
    }

    private void failure(Subscription source,int id,boolean denied){
        main.post(()->{
            if(!current(source))return;
            if(denied)sprint.stop("ГУ запретило доступ к данным замера");
            if(id==SPEED)sprint.missed(denied?"ГУ запретило доступ к скорости":"Скорость недоступна",
                    SystemClock.elapsedRealtimeNanos());
            if(id==GEAR){sprint.gear(-1);if(denied)sprint.gearIssue="Нет доступа к передаче";}
            if(id==VALID){sprint.validity(false);if(denied)sprint.validIssue="Нет доступа к статусу скорости";}
        });
    }

    private void sample(Subscription source,CarPropertyValue event){
        if(!current(source))return;
        Object raw=event.getStatus()==CarPropertyValue.STATUS_AVAILABLE?event.getValue():null;
        switch(event.getPropertyId()){
            case SPEED:
                sprint.sample(event.getTimestamp(),SystemClock.elapsedRealtimeNanos(),
                        raw instanceof Float?(Float)raw:Double.NaN);
                break;
            case GEAR:
                // The OEM parcel reader may return Object[] even for integer vectors.
                Object[] values=raw instanceof Object[]?(Object[])raw:null;
                sprint.gear(values!=null && values.length>=2 && Integer.valueOf(0).equals(values[0])
                        && values[1] instanceof Integer?(Integer)values[1]:-1);
                break;
            case VALID:sprint.validity(Integer.valueOf(0).equals(raw));break;
        }
    }

    private void retire(){
        Subscription old=subscription;
        subscription=null;
        if(old!=null)old.close();
    }

    private static String connectionStatus(CarServiceAdapter.Status state){
        switch(state){
            case DENIED:return "Нет доступа к службе автомобиля";
            case UNAVAILABLE:return "Служба скорости недоступна";
            case DISCONNECTED:return "Потеряна связь с ГУ";
            default:return "Ждём подключение к ГУ";
        }
    }

    private static void log(String operation,int property,Throwable error){
        Log.w("Purragan","Sprint "+operation+" "+Integer.toHexString(property)+" "+error.getClass().getSimpleName());
    }

    // The installed SDK wraps constructor failures (including permission
    // denials) in RuntimeException. Inspect types only, without payload logging.
    static boolean denied(Throwable error){
        Set<Throwable> visited=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        for(Throwable cause=error;cause!=null && visited.add(cause);cause=cause.getCause())
            if(cause instanceof SecurityException)return true;
        return false;
    }

    private final class Subscription implements CarPropertyManager.CarPropertyEventListener {
        final CarPropertyManager manager;
        final long generation;
        final Runnable timeout=()->noSpeed(this);
        // The SDK may deliver an initial callback before registerListener returns.
        // Keep only the newest pending sample per property until it is accepted.
        final CarPropertyValue[] pending=new CarPropertyValue[PROPERTIES.length];
        volatile boolean retired;
        private int attempted,accepted,rejected;

        Subscription(CarPropertyManager manager,long generation){this.manager=manager;this.generation=generation;}

        void subscribe(int index){
            int id=PROPERTIES[index],bit=1<<index;
            attempted|=bit;
            boolean registered=false;
            try{
                registered=manager.registerListener(this,id,RATES[index]);
                if(!registered)failure(this,id,false);
            }catch(Exception | LinkageError error){
                log("subscribe",id,error);
                failure(this,id,denied(error));
            }
            synchronized(this){
                if(registered){
                    accepted|=bit;
                    if(pending[index]!=null)dispatch(pending[index]);
                }else rejected|=bit;
                pending[index]=null;
            }
            if(!registered)unsubscribe(index);
        }

        private int index(int property){
            for(int i=0;i<PROPERTIES.length;i++)if(PROPERTIES[i]==property)return i;
            return -1;
        }

        public synchronized void onChangeEvent(CarPropertyValue event){
            if(event==null || event.getAreaId()!=0 || !current(this))return;
            int index=index(event.getPropertyId());
            if(index<0 || (rejected&(1<<index))!=0)return;
            if((accepted&(1<<index))==0)pending[index]=event;
            else dispatch(event);
        }

        // Queue while holding the same short lock as acceptance, so the buffered
        // initial event cannot arrive after a newer event of the same property.
        private void dispatch(CarPropertyValue event){main.post(()->sample(this,event));}
        public synchronized void onErrorEvent(int id,int area){
            if(area!=0 || !current(this))return;
            int index=index(id);
            if(index<0 || (rejected&(1<<index))!=0)return;
            pending[index]=null;
            failure(this,id,false);
        }

        private void unsubscribe(int index){
            int bit=1<<index;
            if((attempted&bit)==0)return;
            try{
                manager.unregisterListener(this,PROPERTIES[index]);
                attempted&=~bit;
            }catch(RuntimeException | LinkageError error){log("unsubscribe",PROPERTIES[index],error);}
        }

        void close(){
            retired=true;
            main.removeCallbacks(timeout);
            synchronized(this){for(int i=0;i<pending.length;i++)pending[i]=null;}
            for(int i=0;i<PROPERTIES.length;i++)unsubscribe(i);
            // Finish the first pass before reconciling its remaining failures.
            // Healthy close stays at three calls; no timers or re-subscription.
            for(int i=0;i<PROPERTIES.length;i++)unsubscribe(i);
            if(attempted!=0)Log.w("Purragan","Sprint cleanup unconfirmed "+Integer.toHexString(attempted));
        }
    }

    public synchronized void close(){
        if(closed)return;
        closed=true;
        Subscription current=subscription;
        if(current!=null)main.removeCallbacks(current.timeout);
        worker.execute(()->{try{retire();}finally{adapter.close();}});
    }
}
