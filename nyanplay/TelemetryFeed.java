package dev.univ.nyanplay;

import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Optional, read-only instruments. A blocked OEM registration must never stall SprintSpeed. */
final class TelemetryFeed implements AutoCloseable {
    private static final long RETRY_MS=1000;
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final CarServiceAdapter adapter;
    private final SprintTelemetry gauges;
    private volatile Session active;
    private volatile boolean closed;
    private long observedGeneration=Long.MIN_VALUE;

    TelemetryFeed(Context context,SprintTelemetry gauges){
        this.gauges=gauges;
        adapter=CarServiceAdapter.open(context.getApplicationContext(),this::changed);
        changed();
    }

    // The adapter notifies on MAIN. Invalidate the old generation here, even
    // when an OEM register or unregister call is still blocking the worker.
    private void changed(){
        if(closed)return;
        long generation=adapter.generation();
        if(observedGeneration!=generation){
            observedGeneration=generation;
            gauges.reset();
        }
        Session session=active;
        if(session!=null && session.current())return;
        worker.execute(()->connect(generation));
    }

    private void connect(long generation){
        if(closed || generation!=adapter.generation() || active!=null && active.current())return;
        retire();
        if(closed || generation!=adapter.generation() || !adapter.isConnected())return;
        try{
            Session session=new Session(adapter.manager("property",CarPropertyManager.class),generation);
            active=session;
            session.subscribe(false);
            if(!session.current())retire();
        }catch(Exception | LinkageError error){log(0,error);}
    }

    private final class Session {
        final CarPropertyManager manager;
        final long generation;
        final Runnable retry=()->worker.execute(()->subscribe(true));
        final Channel[] channels={
            new Channel(this,SprintTelemetry.RPM,10),
            new Channel(this,SprintTelemetry.ACCEL,20),
            new Channel(this,SprintTelemetry.TEMP,1),
            new Channel(this,SprintTelemetry.WING,10)
        };
        Session(CarPropertyManager manager,long generation){this.manager=manager;this.generation=generation;}
        boolean current(){
            return !closed && active==this && adapter.isConnected() && generation==adapter.generation();
        }
        void subscribe(boolean retrying){
            boolean retryNeeded=false;
            for(int i=0;i<channels.length;i++){
                if(!current())return;
                Channel channel=channels[i];
                if(retrying){
                    if(!channel.retryable)continue;
                    // A late callback on the rejected listener must stay retired.
                    channel.release();
                    if(channel.attempted || !current())continue;
                    channel=channels[i]=new Channel(this,channel.id,channel.rate);
                }
                channel.subscribe();
                retryNeeded|=channel.retryable;
            }
            if(!retrying && retryNeeded && current())main.postDelayed(retry,RETRY_MS);
        }
    }

    private final class Channel implements CarPropertyManager.CarPropertyEventListener {
        final Session session;
        final int id;
        final float rate;
        private final CarPropertyValue[] pending=new CarPropertyValue[5];
        private boolean attempted,accepted,retired,retryable;
        private int seen;

        Channel(Session s,int id,float rate){session=s;this.id=id;this.rate=rate;}

        void subscribe(){
            boolean ok=false;
            attempted=true;
            try{
                ok=session.manager.registerListener(this,id,rate);
                retryable=!ok;
            }catch(Exception | LinkageError failure){
                log(id,failure);
                retryable=!(failure instanceof LinkageError || failure instanceof IllegalArgumentException
                        || failure instanceof UnsupportedOperationException || SprintSpeed.denied(failure));
            }
            if(!ok){release();return;}
            synchronized(this){
                accepted=true;
                for(int i=0;i<pending.length;i++){
                    if(pending[i]!=null)dispatch(pending[i]);
                    pending[i]=null;
                }
            }
            // CarPropertyService can stop sending the initial area list at the first
            // unavailable area. Fill only missing on-change values once per connection.
            if(id==SprintTelemetry.WING){initial(3);initial(4);}
            if(id==SprintTelemetry.TEMP)initial(0);
        }

        private void initial(int area){
            if(!session.current())return;
            synchronized(this){if((seen&(1<<area))!=0)return;}
            try{
                CarPropertyValue value=session.manager.getProperty(Integer.class,id,area);
                synchronized(this){
                    if((seen&(1<<area))==0 && value!=null && value.getAreaId()==area)
                        onChangeEvent(value);
                }
            }catch(Exception | LinkageError failure){log(id,failure);}
        }

        public synchronized void onChangeEvent(CarPropertyValue value){
            if(retired || value==null || value.getPropertyId()!=id || !session.current())return;
            int area=value.getAreaId();
            if(SprintTelemetry.index(id,area)<0)return;
            seen|=1<<area;
            if(accepted)dispatch(value);
            else if(pending[area]==null || pending[area].getTimestamp()<=value.getTimestamp())
                pending[area]=value;
        }

        private void dispatch(CarPropertyValue value){
            main.post(()->{
                if(!session.current())return;
                Object raw=value.getStatus()==CarPropertyValue.STATUS_AVAILABLE?value.getValue():null;
                gauges.accept(id,value.getAreaId(),raw,value.getTimestamp(),SystemClock.elapsedRealtimeNanos());
            });
        }

        public synchronized void onErrorEvent(int property,int area){
            if(retired || property!=id || SprintTelemetry.index(id,area)<0 || !session.current())return;
            pending[area]=null;
            if(accepted)main.post(()->{
                if(session.current())gauges.accept(id,area,null,0,SystemClock.elapsedRealtimeNanos());
            });
        }

        void release(){
            synchronized(this){if(!attempted)return;retired=true;}
            try{session.manager.unregisterListener(this,id);attempted=false;}
            catch(Exception | LinkageError failure){log(id,failure);}
        }
    }

    private static void log(int id,Throwable failure){
        Log.w("Purragan","Telemetry "+id+" "+failure.getClass().getSimpleName());
    }

    private void retire(){
        Session previous=active;
        active=null;
        if(previous==null)return;
        main.removeCallbacks(previous.retry);
        for(Channel channel:previous.channels)channel.release();
        for(Channel channel:previous.channels)if(channel.attempted)channel.release();
    }

    public void close(){
        if(closed)return;
        closed=true;
        gauges.reset();
        worker.execute(()->{retire();adapter.close();});
    }
}
