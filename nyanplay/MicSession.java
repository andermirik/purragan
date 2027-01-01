package dev.univ.nyanplay;

import android.content.Context;
import java.util.function.BooleanSupplier;

// The HFP client owns its recorder. Only the assistant and the meter open AudioRecord.
// Publish call edges immediately, even while a worker is waiting for the DSP service.
final class MicSession implements AutoCloseable {
    private static final Object DSP=new Object();
    private static volatile MicSession owner;
    private static volatile boolean call;
    private final Context context;
    private final Runnable interrupt;
    private volatile boolean interrupted,preparing;

    private MicSession(Context context,Runnable interrupt){
        this.context=context;
        this.interrupt=interrupt;
    }
    static synchronized MicSession claim(Context context,Runnable interrupt){
        if(call || owner!=null)return null;
        return owner=new MicSession(context,interrupt);
    }
    static void bluetooth(boolean active){
        MicSession previous;
        synchronized(MicSession.class){
            call=active;
            previous=owner;
            if(!active || previous==null || previous.interrupted)return;
            previous.interrupted=true;
        }
        previous.interrupt.run();
    }
    boolean current(){return owner==this && !interrupted;}
    static boolean inCall(){return call;}
    static boolean prepared(){return assistant;}
    private static volatile boolean assistant;
    // Serialized on the voice worker, independent of the short-lived recording lease.
    static void assistant(Context c,boolean on,BooleanSupplier valid){
        if(!valid.getAsBoolean() || assistant==on)return;
        assistant=on;
        sync(c,valid);
    }
    static synchronized boolean active(){return call || owner!=null && !owner.interrupted;}

    // All DSP transactions run on workers. Re-evaluate the owner after queued work
    // and after binding, so a delayed close cannot remove a new session's profile.
    static void sync(Context c,BooleanSupplier valid){
        synchronized(DSP){
            if(!valid.getAsBoolean())return;
            boolean requested=active();
            HfpDsp.update(c,requested,()->valid.getAsBoolean() && requested==active());
        }
    }
    void prepare(BooleanSupplier valid){
        preparing=true;
        sync(context,()->current() && valid.getAsBoolean());
    }
    // Record immediately. A pending DSP transaction must never delay the first frame.
    void prepareVoice(BooleanSupplier valid){
        if(HfpDsp.choice(context)!=0)
            java.util.concurrent.CompletableFuture.runAsync(()->prepare(valid));
    }
    @Override public void close(){
        synchronized(MicSession.class){
            if(owner!=this)return;
            owner=null;
            if(call)return;
        }
        if(assistant){
            if(preparing || HfpDsp.pending(context))
                java.util.concurrent.CompletableFuture.runAsync(()->sync(context,()->!active()));
        }else sync(context,()->!active());
    }
}
