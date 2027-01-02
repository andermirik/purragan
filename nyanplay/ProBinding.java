package dev.univ.nyanplay;

import java.util.function.BooleanSupplier;
import static dev.univ.nyanplay.BtSession.Status;

/** Single-worker lifetime. A session number is a short-lived observation, never a preference. */
final class ProBinding {
    interface Engine {
        int handle();
        boolean controlled();
        boolean ownsEffect();
        boolean protectedBands();
        int matchedBands(ProEq target);
        void enable();
        void duck(int percent);
        void update(ProEq previous,ProEq next);
        void close();
    }
    interface Host {
        BtSession read() throws Exception;
        Engine create(int session,int rate,ProEq curve);
    }

    private Engine engine;
    private BtSession session;
    private ProEq curve;
    private int lift;
    private int ducked;
    private boolean retryWithoutDuck;
    synchronized boolean duck(int percent){
        if(ducked==percent)return true;
        ducked=percent;
        try{
            if(engine!=null)engine.duck(percent);
            if(percent==0 && retryWithoutDuck){
                retryWithoutDuck=false;
                return engine!=null;
            }
            return true;
        }catch(RuntimeException | LinkageError failure){
            // Even a partially applied stereo change must not leave the music quiet.
            // If replacement also fails, retry once after the command at normal gain.
            retryWithoutDuck=percent>0;
            release();
            return false;
        }
    }

    synchronized void release(){
        if(engine!=null)engine.close();
        engine=null;
        session=null;
        curve=null;
        lift=0;
    }
    synchronized boolean owns(Engine candidate){return engine==candidate;}
    Status attach(Host host,ProEq target,BooleanSupplier valid)throws Exception{
        return attach(host,target,valid,false);
    }
    Status attach(Host host,ProEq target,BooleanSupplier valid,boolean verify)throws Exception{
        if(!valid.getAsBoolean())return Status.IDLE;
        // Never hold the effect lock during a potentially slow metadata request.
        BtSession candidate=host.read();
        synchronized(this){
            if(!valid.getAsBoolean())return Status.IDLE;
            // The HU may drop the entire effect chain on wake but reuse the
            // same process and session number. Re-read before creating a replacement.
            boolean same=candidate.same(session);
            boolean controlled=same && engine.controlled();
            if(same && (!candidate.contains(engine.handle()) || !controlled && engine.ownsEffect())){
                release();
                candidate=null;
            }else if(same){
                boolean ok=false;
                try{
                    if(!controlled)return Status.CONFLICT;
                    if(target==ProEq.Profile.FLAT.eq)lift=0;
                    ProEq applied=target.compensated(lift);
                    if(!applied.same(curve))engine.update(curve,applied);
                    if(!engine.controlled())return Status.CONFLICT;
                    if(!verify || engine.matchedBands(applied)==ProEq.COUNT){
                        curve=applied;
                        ok=true;
                        return Status.READY;
                    }
                    // A wake can leave an enabled but reset effect on the same session.
                    // Drop only our own handle, then sample the session again below.
                }finally{
                    if(!ok)release();
                }
                candidate=null;
            }else release();
        }
        if(candidate==null)return attach(host,target,valid,false);
        if(candidate.status!=Status.READY)return candidate.status;
        if(candidate.processorBusy)return Status.CONFLICT;
        Engine pending=host.create(candidate.id,candidate.rate,target);
        try{
            if(!valid.getAsBoolean())return Status.IDLE;
            // AudioFlinger can create an orphan chain if the track has just gone away.
            BtSession after=host.read();
            if(after.status!=Status.READY)return after.status;
            if(!candidate.same(after))return Status.IDLE;
            if(!after.contains(pending.handle()))return after.processorBusy?Status.CONFLICT:Status.UNKNOWN;
            if(!pending.ownsEffect())return Status.CONFLICT;
            synchronized(this){
                if(!valid.getAsBoolean())return Status.IDLE;
                if(ducked>0){
                    try{pending.duck(ducked);}
                    catch(RuntimeException | LinkageError failure){
                        retryWithoutDuck=true;
                        throw failure;
                    }
                }
                pending.enable();
                if(!pending.controlled())return Status.CONFLICT;
                session=after;
                curve=target;
                retryWithoutDuck=false;
                engine=pending;
                pending=null;
            }
            return Status.READY;
        }finally{
            if(pending!=null)pending.close();
        }
    }

    synchronized int sessionId(){return session==null?0:session.id;}
    synchronized ProEq applied(){return curve;}
    synchronized boolean attached(){return engine!=null;}
    synchronized boolean protectedBands(){return engine!=null && engine.protectedBands();}

    // A media volume event never starts a session or touches the vehicle DSP.
    synchronized int step(ProEq base,int goal){
        if(engine==null || !engine.protectedBands())return 0;
        if(lift==goal)return lift;
        int next=lift+Integer.signum(goal-lift);
        ProEq adjusted=base.compensated(next);
        try{
            if(!engine.controlled()){release();return 0;}
            if(!adjusted.same(curve))engine.update(curve,adjusted);
            curve=adjusted;
            lift=next;
            return lift;
        }catch(RuntimeException | LinkageError failure){
            release();
            throw failure;
        }
    }

    synchronized String inspect(BtSession sample,ProEq target){
        if(sample.status!=Status.READY)return sample.status.message;
        if(!sample.same(session) || engine==null)return "На текущем потоке нет EQ Purragan";
        if(!sample.contains(engine.handle()) || !engine.controlled())return "Нет контроля над эффектом сессии";
        int count=engine.matchedBands(target.compensated(lift));
        if(count<0)return "Параметры обработки отличаются от профиля";
        return "Bluetooth  ·  "+count+" из "+ProEq.COUNT+" полос совпадают\n"+details();
    }

    synchronized String details(){return session==null?"":"Сессия "+session.id+" · "+ProEq.db(session.rate/1000f)+" кГц";}
}
