// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.*;
import android.media.AudioManager;
import android.os.*;
import android.provider.Settings;
import android.util.Log;

final class ChanganAudio {
    private static final String TAG="NyanAudio";
    private static final String PACKAGE="com.iflytek.autofly.platformservice";
    private static final String API="com.iflytek.autofly.audioservice.aidl.IAudioServiceAIDL";
    // UNI-V AudioService maps channel 10 to media source 2 (Bluetooth).
    private static final int GET=28, SWITCH=26, BT=10;
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile Connection current;
    private int attempts;

    private final Runnable onSelected;
    ChanganAudio(Context context,Runnable onSelected) {
        this.context=context;
        this.onSelected=onSelected;
    }

    // Select the system channel once for a paused phone. A return from settings
    // must not steal a source the driver chose after that initial selection.
    private volatile boolean selected;
    // Read the channel again on each wheel event. A past SWITCH is not proof
    // of the current route after a call or a manual change.
    boolean bluetoothNow() throws RemoteException {
        Connection c=current;
        IBinder service=c==null?null:c.service;
        return selected && service!=null && !c.done && call(service,GET)==BT
                && current==c && !c.done;
    }

    void projection(boolean connected,boolean visible,boolean transportReady,boolean blocked) {
        if(!connected || !transportReady)selected=false;
        if(!connected || !visible || !transportReady || blocked) {
            stop();
            if(!connected || !transportReady || blocked)attempts=0;
        } else follow(true);
    }

    private void stop() {
        Connection old=current;
        current=null;
        if(old!=null)old.close();
    }

    void follow(boolean active) {
        if(!active) {
            stop();
            selected=false;
            attempts=0;
        } else if(current==null && attempts<3) {
            attempts++;
            Connection c=new Connection();
            current=c;
            Intent service=new Intent("com.iflytek.autofly.audioservice")
                    .setClassName(PACKAGE,PACKAGE+".AudioService");
            try {
                c.bound=context.bindService(service,c,Context.BIND_AUTO_CREATE);
                if(c.bound)main.postDelayed(c,5000);
                else {Log.w(TAG,"audio service unavailable");c.failed();}
            } catch(SecurityException denied) {Log.w(TAG,"audio service denied");c.failed();}
        }
    }

    private boolean interrupted() {
        return context.getSystemService(AudioManager.class).getMode()!=AudioManager.MODE_NORMAL
                || Settings.System.getInt(context.getContentResolver(),"com.iflytek.autofly.tts.state",0)==1;
    }

    private final class Connection implements ServiceConnection,Runnable {
        boolean bound;
        volatile IBinder service;
        volatile boolean done;
        final Runnable retry=()->{
            if(current!=this)return;
            current=null;
            follow(true);
        };
        void close() {
            main.removeCallbacks(this);
            main.removeCallbacks(retry);
            done=true;
            if(bound) {bound=false;context.unbindService(this);}
        }
        void failed() {
            close();
            if(current==this && attempts<3)main.postDelayed(retry,1000);
        }
        public void run() {Log.w(TAG,"audio service timeout");failed();}
        public void onServiceDisconnected(ComponentName name) {failed();}
        public void onServiceConnected(ComponentName name,IBinder service) {
            if(done || current!=this)return;
            main.removeCallbacks(this);
            new Thread(()->{
                boolean completed=false;
                try {
                    if(!API.equals(service.getInterfaceDescriptor())) {
                        Log.w(TAG,"unexpected audio interface");return;
                    }
                    if(selected){completed=true;return;}
                    for(int attempt=0;attempt<10 && !done && current==this;attempt++) {
                        if(interrupted()) {
                            Thread.sleep(500);continue;
                        }
                        int channel=call(service,GET);
                        if(channel==BT) {completed=true;Log.i(TAG,"Bluetooth already selected");return;}
                        if(channel < -1 || channel==9 || channel==11 || (channel>=13 && channel<=15)
                                || channel==19 || channel==20 || channel==22) {
                            if(attempt==0)Log.i(TAG,"source preserved "+channel);
                            Thread.sleep(500);continue;
                        }
                        if(done || current!=this || interrupted())return;
                        int result=call(service,SWITCH);
                        int after=call(service,GET);
                        Log.i(TAG,"Bluetooth source "+channel+" -> "+after+" result "+result);
                        completed=after==BT;
                        return;
                    }
                } catch(RemoteException | RuntimeException error) {
                    Log.w(TAG,"audio service: "+error.getClass().getSimpleName());
                } catch(InterruptedException stopped) {Thread.currentThread().interrupt();}
                finally {
                    boolean success=completed;
                    main.post(()->{
                        if(done || current!=this)return;
                        if(!success){failed();return;}
                        selected=true;
                        attempts=0;
                        this.service=service;
                        onSelected.run();
                    });
                }
            },"nyan-bt-source").start();
        }
    }

    private static int call(IBinder service,int operation) throws RemoteException {
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try {
            data.writeInterfaceToken(API);
            if(operation==SWITCH)data.writeInt(BT);
            if(!service.transact(operation,data,reply,0))throw new RemoteException();
            reply.readException();
            return reply.readInt();
        } finally {reply.recycle();data.recycle();}
    }
}
