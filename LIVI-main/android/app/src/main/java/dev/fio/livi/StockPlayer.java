// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.*;
import android.os.*;
import android.util.Log;
import dev.univ.nyanui.StockSource;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicLong;

// Keep the observer passive. A separate short bind can wake MediaGroup once
// per projection without asking Android to keep restarting a crashed player.
final class StockPlayer {
    private static final String API="com.iflytek.autofly.mediarpc.IRemoteInterface";
    private static final String MUSIC="com.iflytek.autofly.mediarpc.MusicParcel";
    private static final int AUDIO=14, TYPE=17, SOURCE=18;
    enum Status { CURRENT, STALE, IDLE, OTHER, UNKNOWN }
    private final Context context;
    private final Handler worker;
    private final Runnable changed;
    private Binding binding;
    private boolean active;
    private Wake wake;
    private IBinder reader;
    private ResultReceiver pending;
    // Shared across audio route changes in one projection: 0 unused,
    // -1 attempted, or the end of the quiet period after a successful bind.
    private final AtomicLong quietUntil;
    private static final int WAKE_TIMEOUT_MS=5000;
    private int attempts;
    private final Runnable retry=()->connect(true);

    StockPlayer(Context context,Handler worker,Runnable changed,AtomicLong quietUntil) {
        this.quietUntil=quietUntil;
        this.context=context;
        this.worker=worker;
        this.changed=changed;
    }

    private final class Binding implements ServiceConnection {
        IBinder service;
        // Invalidate a queued source confirmation before dispatching to the worker.
        volatile boolean suppressWake;
        public void onServiceConnected(ComponentName n,IBinder b) {
            suppressWake=true;
            worker.post(()->{
                if(binding!=this || service==b)return;
                service=b;
                cancelWake();
                attempts=0;
                changed.run();
            });
        }
        public void onServiceDisconnected(ComponentName n) {
            suppressWake=true;
            worker.post(()->{
                if(binding!=this)return;
                cancelWake();
                service=null;
                suppressWake=false;
                changed.run();
            });
        }
        public void onBindingDied(ComponentName n) {
            suppressWake=true;
            worker.post(()->{
                if(binding!=this)return;
                release();
                changed.run();
                if(attempts<3)worker.postDelayed(retry,1000);
            });
        }
    }

    void follow(boolean enabled) {
        if(active==enabled)return;
        active=enabled;
        attempts=0;
        worker.removeCallbacks(retry);
        if(enabled)connect(false);else release();
    }

    private static Intent remoteService() {
        return new Intent(API).setClassName("com.iflytek.autofly.mediagroup",
                "com.iflytek.autofly.remote.RemoteService");
    }

    private void connect(boolean reconnect) {
        if(!active || binding!=null)return;
        Binding next=new Binding();
        attempts++;
        try {
            // With flags=0 Android can notify us when the OEM starts its
            // service. Waiting for that notification requires no polling.
            binding=next;
            if(context.bindService(remoteService(),next,0)){
                if(reconnect)changed.run();
                return;
            }
            release();
            if(attempts<3)worker.postDelayed(retry,1000);
        } catch(RuntimeException denied){release();}
    }

    boolean canWake() {
        return active && binding!=null && !binding.suppressWake && !connected() && reader!=null && quietUntil.get()==0;
    }

    void sourceReader(IBinder service) {
        if(reader==service)return;
        cancelWake();
        reader=service;
        if(canWake())changed.run();
    }

    // One asynchronous read per projection. Never reuse an earlier confirmation.
    void checkSource(BooleanSupplier valid) {
        if(!canWake() || !quietUntil.compareAndSet(0,-1))return;
        long expires=SystemClock.elapsedRealtime()+StockSource.TIMEOUT_MS;
        IBinder owner=reader;
        pending=new ResultReceiver(worker) {
            @Override protected void onReceiveResult(int code,Bundle ignored) {
                if(pending!=this)return;
                pending=null;
                if(code!=1 || !active || binding==null || connected() || owner!=reader
                        || SystemClock.elapsedRealtime()>=expires || !valid.getAsBoolean()
                        || !owner.isBinderAlive() || binding.suppressWake || SystemClock.elapsedRealtime()>=expires)return;
                wakeOnce();
            }
        };
        if(!StockSource.request(owner,pending))pending=null;
    }

    boolean settling() {return SystemClock.elapsedRealtime()<quietUntil.get();}

    // MainApplication may restore the OEM's saved source by itself. Do not
    // counter it with a channel request, even after this short bind ends.
    private void wakeOnce() {
        wake=new Wake();
        try {
            if(context.bindService(remoteService(),wake,Context.BIND_AUTO_CREATE)){
                quietUntil.set(SystemClock.elapsedRealtime()+WAKE_TIMEOUT_MS);
                worker.postDelayed(wake,WAKE_TIMEOUT_MS);
                Log.i("NyanAudio","Stock player background bind requested");
                return;
            }
        } catch(RuntimeException denied){Log.w("NyanAudio","Stock player bind unavailable");}
        cancelWake();
    }

    private final class Wake implements ServiceConnection,Runnable {
        public void onServiceConnected(ComponentName n,IBinder b){worker.post(this);}
        public void onServiceDisconnected(ComponentName n){worker.post(this);}
        public void onBindingDied(ComponentName n){worker.post(this);}
        public void onNullBinding(ComponentName n){worker.post(this);}
        public void run(){if(wake==this)cancelWake();}
    }

    void cancelWake() {
        pending=null;
        Wake old=wake;
        if(old==null)return;
        wake=null;
        worker.removeCallbacks(old);
        try {context.unbindService(old);}catch(RuntimeException ignored){}
    }

    private void release() {
        cancelWake();
        Binding old=binding;
        binding=null;
        if(old!=null)try {context.unbindService(old);}catch(RuntimeException ignored){}
    }

    boolean connected() {return binding!=null && binding.service!=null;}

    private IBinder remote() throws RemoteException {
        IBinder b=binding==null?null:binding.service;
        return b!=null && API.equals(b.getInterfaceDescriptor())?b:null;
    }

    // SOURCE_NULL can also mean radio. DEFAULT alone has media type -1.
    IBinder idle() throws RemoteException {
        IBinder b=remote();
        return b!=null && "01".equals(query(b,SOURCE)) && Integer.valueOf(-1).equals(query(b,TYPE))?b:null;
    }

    Status status(String title,String artist,String album) {
        try {
            IBinder b=remote();
            if(b==null)return Status.UNKNOWN;
            String source=(String)query(b,SOURCE);
            if(source==null)return Status.UNKNOWN;
            if("01".equals(source) && Integer.valueOf(-1).equals(query(b,TYPE)))return Status.IDLE;
            if(!"26".equals(source))return Status.OTHER;
            String[] now=(String[])query(b,AUDIO);
            if(now==null)return Status.UNKNOWN;
            // The first AVRCP notification can be missing. Replay only if
            // the confirmed Bluetooth player has no title of its own.
            if(title==null || title.isEmpty())
                return now[0]==null || now[0].isEmpty()?Status.STALE:Status.CURRENT;
            return title.equals(now[0]) && (artist==null || artist.isEmpty() || artist.equals(now[1]))
                    && (album==null || album.isEmpty() || album.equals(now[2]))
                    ?Status.CURRENT:Status.STALE;
        } catch(RemoteException | RuntimeException unavailable){return Status.UNKNOWN;}
    }

    private static Object query(IBinder b,int op) throws RemoteException {
        Parcel request=Parcel.obtain(),reply=Parcel.obtain();
        try {
            request.writeInterfaceToken(API);
            if(op==AUDIO)request.writeInt(0); // MediaGroup MUSIC, only after confirming Bluetooth
            if(!b.transact(op,request,reply,0))throw new RemoteException();
            reply.readException();
            if(op==SOURCE)return reply.readString();
            if(op==TYPE)return reply.readInt();
            return readMusic(reply);
        } finally {reply.recycle();request.recycle();}
    }

    // This HU's Android 9 AudioParcel contains a serialized Class followed
    // by a MusicParcel. Skip the former without loading or deserializing it.
    private static String[] readMusic(Parcel in) {
        if(in.readInt()!=1 || in.readInt()!=0 || in.readInt()!=21
                || !"java.lang.Class".equals(in.readString()))return null;
        int size=in.readInt();
        if(size<=0 || size>in.dataAvail()-4)return null;
        in.setDataPosition(in.dataPosition()+((size+3)&~3));
        int kind=in.readInt();
        if(kind==-1)return new String[]{null,null,null}; // AudioParcel with no current track
        if(kind!=4 || !MUSIC.equals(in.readString()))return null;
        in.readInt(); // index
        String album=in.readString();
        in.readString(); // duration
        in.readString(); // cover
        String artist=in.readString(),title=in.readString();
        return "26".equals(in.readString())?new String[]{title,artist,album}:null;
    }
}
