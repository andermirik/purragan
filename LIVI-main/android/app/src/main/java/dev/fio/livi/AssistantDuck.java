package dev.fio.livi;

import android.os.IBinder;
import android.os.RemoteException;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Owned by the main thread. A late release cannot end a newer voice session. */
final class AssistantDuck {
    private final IntConsumer gain;
    private final Consumer<Runnable> main;
    private IBinder owner;
    private IBinder.DeathRecipient death;

    AssistantDuck(IntConsumer gain,Consumer<Runnable> main){
        this.gain=gain;
        this.main=main;
    }

    void update(IBinder session,int percent){
        if(session==null)return;
        if(percent==0){
            if(owner==session)clear();
            return;
        }
        if(owner==session)return;
        IBinder.DeathRecipient lost=()->main.accept(()->update(session,0));
        try{session.linkToDeath(lost,0);}
        catch(RemoteException gone){return;}
        unlink();
        owner=session;
        death=lost;
        gain.accept(percent);
    }

    private void unlink(){
        if(owner==null)return;
        try{owner.unlinkToDeath(death,0);}
        catch(java.util.NoSuchElementException gone){/* Death already delivered. */}
        owner=null;
        death=null;
    }

    void clear(){
        if(owner==null)return;
        unlink();
        gain.accept(0);
    }
}
