package dev.univ.nyanplay;

import java.util.function.BooleanSupplier;
import static dev.univ.nyanplay.BtSession.Status;

/** Single-worker lifetime. A session number is a short-lived observation, never a preference. */
final class ProBinding {
    interface Engine {
        boolean controlled();
        void enable();
        void update(ProEq previous,ProEq next);
        void close();
    }
    interface Host {
        BtSession read() throws Exception;
        Engine create(int session,ProEq curve);
    }

    private Engine engine;
    private BtSession session;
    private ProEq curve;

    synchronized void release(){
        if(engine!=null)engine.close();
        engine=null;
        session=null;
        curve=null;
    }
    synchronized boolean owns(Engine candidate){return engine==candidate;}
    Status attach(Host host,ProEq target,BooleanSupplier valid)throws Exception{
        if(!valid.getAsBoolean())return Status.IDLE;
        // Never hold the effect lock during a potentially slow metadata request.
        BtSession candidate=host.read();
        synchronized(this){
            if(!valid.getAsBoolean())return Status.IDLE;
            if(candidate.same(session)){
                boolean ok=false;
                try{
                    if(candidate.effects!=1 || !engine.controlled())return Status.CONFLICT;
                    if(!target.same(curve))engine.update(curve,target);
                    if(!engine.controlled())return Status.CONFLICT;
                    curve=target;
                    ok=true;
                    return Status.READY;
                }finally{
                    if(!ok)release();
                }
            }
            release();
        }
        if(candidate.status!=Status.READY)return candidate.status;
        if(candidate.effects!=0)return Status.CONFLICT;
        Engine pending=host.create(candidate.id,target);
        try{
            if(!valid.getAsBoolean())return Status.IDLE;
            // AudioFlinger can create an orphan chain if the track has just gone away.
            BtSession after=host.read();
            if(after.status!=Status.READY)return after.status;
            if(!candidate.same(after))return Status.IDLE;
            if(after.effects!=1)return after.effects>1?Status.CONFLICT:Status.UNKNOWN;
            synchronized(this){
                if(!valid.getAsBoolean())return Status.IDLE;
                pending.enable();
                if(!pending.controlled())return Status.CONFLICT;
                session=after;
                curve=target;
                engine=pending;
                pending=null;
            }
            return Status.READY;
        }finally{
            if(pending!=null)pending.close();
        }
    }

    synchronized String details(){return session==null?"":"Сессия "+session.id+" · "+ProEq.db(session.rate/1000f)+" кГц";}
}
