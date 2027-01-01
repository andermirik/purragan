package dev.univ.nyanplay;

import android.car.hardware.inputKey.CarInputKeyManager;
import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.KeyEvent;
import dev.univ.nyanui.NyanHome;
import java.util.concurrent.Executor;

// The OEM can route CALL and ENDCALL to a system handler before Activity.dispatchKeyEvent.
final class PhoneKey {
    private volatile CarServiceAdapter car;
    void start(Context context,Executor worker){
        if(car!=null)return;
        Context app=context.getApplicationContext();
        Subscription subscription=new Subscription();
        car=CarServiceAdapter.open(app,()->{
            CarServiceAdapter owner=car;
            if(owner!=null)worker.execute(()->subscription.listen(app,owner));
        });
        car.onClose(subscription::release);
    }

    private final class Subscription {
        private long subscribed=-1;
        private Runnable unregister;

        synchronized void release(){
            if(unregister==null)return;
            Runnable remove=unregister;
            unregister=null;
            subscribed=-1;
            try{remove.run();}
            catch(RuntimeException | LinkageError unavailable){
                Log.w("Purragan","Wheel call key disconnected");
            }
        }

        synchronized void listen(Context app,CarServiceAdapter owner){
            long generation=owner.generation();
            if(owner!=car || generation==subscribed)return;
            release();
            if(!owner.isConnected())return;
            try{
                CarInputKeyManager keys=owner.manager("car_inputkey",CarInputKeyManager.class);
                CarInputKeyManager.KeyEventListener listener=(code,event)->{
                    if((code!=KeyEvent.KEYCODE_ENDCALL && code!=KeyEvent.KEYCODE_CALL) || event==null || event.getKeyCode()!=code
                            || event.getAction()!=KeyEvent.ACTION_UP || owner!=car
                            || owner.generation()!=generation || !owner.isConnected())return;
                    app.sendBroadcast(new Intent(code==KeyEvent.KEYCODE_CALL?NyanHome.ANSWER_CALL:NyanHome.END_CALL).setPackage("dev.fio.livi")
                            .putExtra("when",android.os.SystemClock.uptimeMillis()),"dev.fio.livi.NYAN_CONTROL");
                };
                keys.registerKeyEventListerer(listener);
                unregister=()->keys.unRegisterKeyEventListerer(listener);
                subscribed=generation;
                if(owner!=car || owner.generation()!=generation)release();
            }catch(Exception | LinkageError unavailable){
                Log.w("Purragan","Wheel call key unavailable: "+unavailable.getClass().getSimpleName());
            }
        }
    }

    void stop(){
        CarServiceAdapter old=car;
        car=null;
        if(old!=null)old.close();
    }
}
