// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.*;
import android.os.*;
import android.util.Log;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/** UNI-V BluetoothService replays its current AVRCP record to all music
 * listeners on registration, including registration of an existing token.
 * The player can miss the first event while its Bluetooth channel opens. */
final class StockTrack {
    private static final String PKG="com.iflytek.autofly.platformservice";
    private static final String API="com.iflytek.autofly.bluetoothservice.aidl.IBluetoothServiceAIDL";
    private static final String CALLBACK=API+"MusicListener";
    private static final int REGISTER=1, UNREGISTER=2, MUSIC=2, AVRCP=4;
    private final Context context;
    private final Handler worker;
    final StockPlayer player;
    private final BooleanSupplier allowed,playing;
    private final Runnable recover=()->checkPlayer(true),verify=()->checkPlayer(false);
    private boolean started,paused,retryStart;
    private final Runnable refresh=this::request;
    private Binding binding;
    private boolean active,closed,subscribed;
    private int failures;
    private IBinder service;
    private Listener listener;
    private Object[] last;

    StockTrack(Context context,Handler worker,BooleanSupplier allowed,BooleanSupplier playing) {
        this.context=context;
        this.worker=worker;
        this.allowed=allowed;
        this.playing=playing;
        player=new StockPlayer(context,worker,this::playerChanged);
    }

    // Only the session worker changes state. Keep one subscription across
    // calls and temporary source changes, even when CarPlay loses focus.
    void follow(boolean enabled) {
        if(closed || enabled==active)return;
        active=enabled;
        player.follow(enabled);
        resetPlayback();
        worker.removeCallbacks(refresh);
        failures=0;
        if(!active)return;
        if(binding==null)request();
        else if(service!=null)defer();
    }

    void playback(boolean running) {
        if(!active || closed || (running?started:paused))return;
        started=running;
        paused=!running;
        playerChanged();
    }

    private void resetPlayback() {
        started=paused=false;
        worker.removeCallbacks(recover);
        worker.removeCallbacks(verify);
    }

    // Only at start/reconnect. Let the usual AVRCP event and its echo
    // settle first. Neither progress nor individual songs poll MediaGroup.
    private void playerChanged() {
        worker.removeCallbacks(recover);
        worker.removeCallbacks(verify);
        retryStart=started;
        if(!closed && active && !paused && player.connected() && last!=null)
            worker.postDelayed(recover,1000);
    }

    private void checkPlayer(boolean repair) {
        if(closed || !active || paused || !subscribed || !player.connected()
                || last==null || last[0]==null || "".equals(last[0]))return;
        if(!allowed.getAsBoolean() || !playing.getAsBoolean()) {
            // The start event can precede the HU's playing state.
            if(repair && retryStart) {
                retryStart=false;
                worker.postDelayed(recover,1000);
            }
            return;
        }
        StockPlayer.Status status=player.status((String)last[0],(String)last[1]);
        Log.i("NyanAudio","Stock metadata "+(repair?"check ":"result ")+status);
        if(repair && (status==StockPlayer.Status.STALE || status==StockPlayer.Status.IDLE)
                && allowed.getAsBoolean() && playing.getAsBoolean() && transact(REGISTER))
            worker.postDelayed(verify,500);
    }

    private void request() {
        if(closed || !active)return;
        if(binding==null) {
            Intent intent=new Intent("com.iflytek.autofly.bluetoothservice")
                    .setClassName(PKG,PKG+".BluetoothService");
            Binding next=new Binding();
            try {
                if(context.bindService(intent,next,Context.BIND_AUTO_CREATE)) {
                    binding=next;
                    worker.postDelayed(next,5000);
                    return;
                }
            } catch(RuntimeException denied){Log.w("NyanAudio","Stock metadata unavailable");}
        } else if(service==null)return;
        else if(allowed.getAsBoolean()) {
            subscribed=true; // Release our own token even when the reply is lost.
            if(transact(REGISTER)){failures=0;return;}
        }
        retry();
    }

    private void retry() {
        // During startup the Bluetooth service and the audio route can lag
        // their connection events. No polling once registration succeeds.
        if(active && ++failures<3)worker.postDelayed(refresh,1000);
    }

    private final class Binding implements ServiceConnection,Runnable {
        public void onServiceConnected(ComponentName name,IBinder remote) {
            worker.post(()->{
                if(binding!=this || remote==service)return;
                worker.removeCallbacks(this);
                detach();
                try {
                    if(!API.equals(remote.getInterfaceDescriptor())){unbind();return;}
                } catch(RemoteException | RuntimeException unavailable){run();return;}
                service=remote;
                listener=new Listener(StockTrack.this);
                if(active)request();
            });
        }

        public void onServiceDisconnected(ComponentName name) {
            worker.post(()->{
                if(binding!=this)return;
                // The old service is dead. Allow Android to reconnect it.
                service=null;
                detach();
                worker.removeCallbacks(this);
                worker.postDelayed(this,5000);
            });
        }

        @Override public void run() {
            if(binding!=this || service!=null)return;
            unbind();
            retry();
        }
    }

    private void unbind() {
        Binding old=binding;
        binding=null;
        if(old==null)return;
        worker.removeCallbacks(old);
        try {context.unbindService(old);}
        catch(RuntimeException ignored){Log.w("NyanAudio","Stock metadata already detached");}
    }

    // The service calls back synchronously while holding its listener lock.
    // Never call it from Binder. Position updates (type 2) need no worker task.
    private static final class Listener extends Binder {
        volatile StockTrack owner;
        Listener(StockTrack owner){this.owner=owner;}
        @Override protected boolean onTransact(int op,Parcel data,Parcel reply,int flags) throws RemoteException {
            if(op==INTERFACE_TRANSACTION){reply.writeString(CALLBACK);return true;}
            if(op<1 || op>6)return super.onTransact(op,data,reply,flags);
            data.enforceInterface(CALLBACK);
            StockTrack current=owner;
            if(current!=null && (op==1 || op==2)) {
                current.worker.post(()->{
                    if(current.listener==this)current.playback(op==2);
                });
            } else if(current!=null && op==AVRCP && data.readInt()==1 && data.readInt()!=0) {
                Object[] track={data.readString(),data.readString(),data.readString(),data.readLong()};
                current.worker.post(()->{
                    if(current.listener==this)current.changed(track);
                });
            }
            if(reply!=null)reply.writeNoException();
            return true;
        }
    }

    private void changed(Object[] track) {
        if(Arrays.equals(last,track))return;
        boolean initial=last==null || last[0]==null || "".equals(last[0]);
        last=track;
        worker.removeCallbacks(verify);
        if(initial)playerChanged();
        worker.removeCallbacks(refresh);
        // The player can miss even the initial snapshot at cold start.
        // The equality check above rejects the echo of our own request.
        if(active && track[0]!=null && !"".equals(track[0]))defer();
    }

    private void defer() {
        worker.removeCallbacks(refresh);
        worker.postDelayed(refresh,500);
    }

    private boolean transact(int op) {
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try {
            data.writeInterfaceToken(API);
            data.writeStrongBinder(listener);
            data.writeInt(MUSIC);
            if(!service.transact(op,data,reply,0))throw new RemoteException();
            reply.readException();
            if(reply.readInt()==0)return true;
            Log.w("NyanAudio","Stock metadata request rejected");
        } catch(RemoteException | RuntimeException unavailable) {
            Log.w("NyanAudio","Stock metadata request unavailable");
        } finally {data.recycle();reply.recycle();}
        return false;
    }

    private void detach() {
        resetPlayback();
        worker.removeCallbacks(refresh);
        if(listener!=null)listener.owner=null;
        if(subscribed && service!=null)transact(UNREGISTER);
        subscribed=false;
        service=null;
        listener=null;
        last=null;
    }

    void close() {
        closed=true;
        player.follow(false);
        detach();
        unbind();
    }
}
