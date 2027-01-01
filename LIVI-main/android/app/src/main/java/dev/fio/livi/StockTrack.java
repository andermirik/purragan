// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.content.*;
import android.os.*;
import android.util.Log;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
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
    private final BooleanSupplier allowed,playing,canWake;
    private final Runnable recover=()->checkPlayer(true),verify=()->checkPlayer(false);
    private boolean started,paused,retryStart;
    private final Runnable refresh=this::request;
    private Binding binding;
    private boolean active,closed,subscribed;
    private int failures;
    private IBinder service;
    private Listener listener;
    private Object[] last;

    // MediaGroup CURRENT describes its cache only. The 281RU cluster service
    // receives a separate, one-way-in-effect notification with no display ACK.
    IBinder clusterManager;
    BooleanSupplier projectionReady;
    private static final String DOUBLE_API="com.incall.serversdk.interactive.IDouInteractiveManager";
    private final Runnable publish=this::publishCluster;
    private Object[] clusterTrack;
    private int attempts;
    private boolean submitted,hidden;
    private static final String DOUBLE_SERVICE="com.incall.double.INTERACTIVE_SERVICE";
    private IBinder lastTarget;
    // Keep this window across track changes and pause. At expiry only the
    // current song can be replayed. A pending initial send already covers it.
    private final Runnable warmup=()->{
        if(!submitted || clusterTrack==null || closed)return;
        submitted=false;
        attempts=0;
        if(eligible() && projectionReady.getAsBoolean())publishCluster();
    };
    private ClusterListener connection;
    private long sourceId;

    // Service availability is observable. Readiness of the CAN/socket behind
    // that service is not. An accepted send must not suppress a later reconnect.
    private static final class ClusterListener extends Binder {
        static final String API="com.incall.serversdk.server.ISvrConnListener";
        volatile StockTrack owner;
        boolean connected;
        ClusterListener(StockTrack owner){this.owner=owner;}
        @Override protected boolean onTransact(int op,Parcel data,Parcel reply,int flags)throws RemoteException{
            if(op==INTERFACE_TRANSACTION){reply.writeString(API);return true;}
            if(op!=1)return super.onTransact(op,data,reply,flags);
            data.enforceInterface(API);
            boolean up=data.readInt()!=0;
            StockTrack current=owner;
            if(current!=null)current.worker.post(()->{
                if(current.connection!=this || current.closed || connected==up)return;
                connected=up;
                current.worker.removeCallbacks(current.warmup);
                current.lastTarget=null;
                current.submitted=false;
                current.worker.removeCallbacks(current.publish);
                if(up)current.resumeCluster();
            });
            if(reply!=null)reply.writeNoException();
            return true;
        }
    }

    private void watchCluster(boolean register){
        if(register){
            if(connection!=null)return;
            connection=new ClusterListener(this);
        }else{
            if(connection==null)return;
            connection.owner=null;
        }
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{
            data.writeInterfaceToken("com.incall.serversdk.server.ISvrManager");
            data.writeString(DOUBLE_SERVICE);
            data.writeStrongBinder(connection);
            if(!clusterManager.transact(register?4:5,data,reply,0))throw new RemoteException();
            reply.readException();
        }catch(RemoteException | RuntimeException unavailable){
            Log.w("NyanAudio","Cluster connection listener unavailable");
        }finally{
            if(!register)connection=null;
            data.recycle();reply.recycle();
        }
    }

    private void queueCluster(Object[] track){
        if(!active || closed || clusterManager==null)return;
        if(clusterTrack!=null && java.util.Objects.equals(clusterTrack[0],track[0])
                && java.util.Objects.equals(clusterTrack[1],track[1]))return;
        worker.removeCallbacks(publish);
        clusterTrack=track[0]==null || ((String)track[0]).trim().isEmpty()?null:track;
        submitted=false;
        sourceId=10000000+System.currentTimeMillis()%10000000;
        resumeCluster();
    }

    private void resumeCluster(){
        if(submitted || clusterTrack==null)return;
        attempts=0;
        scheduleCluster();
    }

    private void scheduleCluster(){
        worker.removeCallbacks(publish);
        if(clusterTrack!=null && (!paused || interruptedPlayback) && !submitted && attempts<3 && projectionReady.getAsBoolean())worker.postDelayed(publish,1000);
    }

    private boolean eligible(){
        return active && !closed && (!paused || interruptedPlayback) && subscribed && listener!=null && !listener.pauseQueued
                && service!=null && service.isBinderAlive();
    }

    private void publishCluster(){
        if(clusterTrack==null || !eligible() || !projectionReady.getAsBoolean())return;
        attempts++;
        try{
            watchCluster(true);
            IBinder target=RaceAudio.server(clusterManager,DOUBLE_SERVICE);
            if(target!=null && DOUBLE_API.equals(target.getInterfaceDescriptor())){
                String title=(String)clusterTrack[0];
                String message=new org.json.JSONObject()
                        .put("sourceID",sourceId)
                        .put("sourceType",20).put("playStatus",2)
                        .put("songName",title).put("programName",title)
                        .put("singerName",clusterTrack[1]==null?"":clusterTrack[1]).toString();
                // Recheck the live BT route and projection after the service lookup.
                if(canWake.getAsBoolean() && eligible() && listener.pendingTracks.get()==0){
                    // canWake has rechecked live playback and the current source.
                    // An HFP pause may have no matching AVRCP start event.
                    if(paused && interruptedPlayback){
                        interruptedPlayback=paused=false;
                        started=true;
                    }
                    Parcel data=Parcel.obtain(),reply=Parcel.obtain();
                    try{
                        data.writeInterfaceToken(DOUBLE_API);
                        data.writeString(message);
                        if(target.transact(37,data,reply,0)){
                            reply.readException();
                            connection.connected=true;
                            submitted=true;
                            if(lastTarget!=target){
                                lastTarget=target;
                                worker.removeCallbacks(warmup);
                                worker.postDelayed(warmup,5000);
                            }
                            Log.i("NyanAudio","Cluster metadata submitted");
                            return;
                        }
                    }finally{data.recycle();reply.recycle();}
                }
            }
        }catch(RemoteException | RuntimeException | org.json.JSONException unavailable){
            Log.w("NyanAudio","Cluster metadata unavailable");
        }
        scheduleCluster();
    }

    StockTrack(Context context,Handler worker,BooleanSupplier allowed,
               BooleanSupplier playing,BooleanSupplier canWake,AtomicLong playerWake) {
        this.context=context;
        this.worker=worker;
        this.allowed=allowed;
        this.playing=playing;
        this.canWake=canWake;
        player=new StockPlayer(context,worker,this::playerChanged,playerWake);
    }

    // Only the session worker changes state. Keep one subscription across
    // calls and temporary source changes, even when CarPlay loses focus.
    void follow(boolean enabled) {
        if(closed || enabled==active)return;
        active=enabled;
        player.follow(enabled);
        // Keep a reported pause through a call or temporary source change.
        cancelChecks();
        worker.removeCallbacks(refresh);
        failures=0;
        if(!active)return;
        // The cluster clears its music field for a call. AVRCP need not emit
        // another event for the same song. A real disconnect clears last.
        if(last!=null && listener!=null && listener.pendingTracks.get()==0)queueCluster(last);
        if(binding==null)request();
        else if(service!=null && !subscribed)request();
        else if(subscribed && player.canWake())playerChanged();
    }

    private boolean interruptedPlayback;

    void protection(boolean blocked,boolean playingNow){
        // AVRCP pause can arrive before HFP. Only actual playback on the
        // current route may clear it, regardless of the notification order.
        if(blocked)interruptedPlayback=true;
        else{
            if(interruptedPlayback && playingNow && paused && listener!=null && !listener.pauseQueued && canWake.getAsBoolean())
                playback(true);
            if(!paused)interruptedPlayback=false;
        }
    }

    void playback(boolean running) {
        if(running || (active && !paused))interruptedPlayback=false;
        if(closed || (running?started:paused))return;
        started=running;
        paused=!running;
        if(paused){
            // A projected call may pause playback without opening Bluetooth SCO.
            submitted=false;
            player.cancelWake();
            worker.removeCallbacks(publish);
        }
        else resumeCluster();
        playerChanged();
    }

    void disconnected() {
        interruptedPlayback=started=paused=false;
        last=null;
        cancelChecks();
    }

    private void cancelChecks() {
        worker.removeCallbacks(publish);
        clusterTrack=null;
        player.cancelWake();
        worker.removeCallbacks(recover);
        worker.removeCallbacks(verify);
    }

    // One settled check per change. A late connection or start supersedes
    // the queued title check. Never broadcast a replay just to read status.
    void projectionChanged(boolean visible) {
        if(!visible){
            hidden=true;
            player.cancelWake();
            worker.removeCallbacks(publish);
        }else{
            if(hidden)submitted=false;
            hidden=false;
            resumeCluster();
        }
        if(!subscribed)return;
        if(!visible && !player.connected())worker.removeCallbacks(recover);
        if(visible && (player.canWake() || player.connected()))playerChanged();
    }

    private void playerChanged() {scheduleCheck(1000);}

    private void scheduleCheck(int delay) {
        worker.removeCallbacks(recover);
        worker.removeCallbacks(verify);
        retryStart=true;
        if(closed || !active || paused)return;
        if(player.connected())worker.postDelayed(recover,delay);
        else if(player.canWake() && subscribed)worker.postDelayed(recover,1000);
    }

    private void checkPlayer(boolean repair) {
        if(closed || !active || paused || !subscribed)return;
        boolean cold=!player.connected();
        if(cold && (!repair || !player.canWake()))return;
        if(listener==null || listener.pauseQueued)return;
        if(!cold && !allowed.getAsBoolean())return;
        if(cold ? !canWake.getAsBoolean() : !playing.getAsBoolean()) {
            // A2DP can settle late without sending a separate start event.
            if(repair && retryStart) {
                retryStart=false;
                worker.postDelayed(recover,1500);
            }
            return;
        }
        if(cold){
            player.checkSource(()->active && !closed && !paused && subscribed && canWake.getAsBoolean()
                    && listener!=null && !listener.pauseQueued && service!=null && service.isBinderAlive());
            return;
        }
        StockPlayer.Status status=last==null?player.status(null,null,null):
                player.status((String)last[0],(String)last[1],(String)last[2]);
        Log.i("NyanAudio","Stock metadata "+(repair?"check ":"result ")+status);
        boolean missing=last==null || last[0]==null || "".equals(last[0]);
        // RemoteService may bind before MediaGroup has initialized its player.
        // One late sample, never a polling loop or a source/play command.
        if(status==StockPlayer.Status.CURRENT || status==StockPlayer.Status.OTHER)return;
        if(repair)worker.postDelayed(verify,2000);
        if((status==StockPlayer.Status.STALE || (repair && !missing && status==StockPlayer.Status.IDLE))
                && allowed.getAsBoolean() && playing.getAsBoolean() && !listener.pauseQueued){
            listener.replaying=true;
            try{transact(REGISTER);}
            finally{listener.replaying=false;}
        }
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
            if(listener==null)listener=new Listener(this);
            if(transact(REGISTER)){
                subscribed=true;
                resumeCluster();
                failures=0;
                // An earlier attempt may have delivered the track but lost
                // its reply. The repeated callback is then a duplicate.
                if(player.connected() || player.canWake())scheduleCheck(500);
                return;
            }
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
        // A confirmation may be ahead of the pause on the worker queue.
        volatile boolean pauseQueued,replaying;
        final AtomicLong pendingTracks=new AtomicLong();
        Listener(StockTrack owner){this.owner=owner;}
        @Override protected boolean onTransact(int op,Parcel data,Parcel reply,int flags) throws RemoteException {
            if(op==INTERFACE_TRANSACTION){reply.writeString(CALLBACK);return true;}
            if(op<1 || op>6)return super.onTransact(op,data,reply,flags);
            data.enforceInterface(CALLBACK);
            StockTrack current=owner;
            if(current!=null && (op==1 || op==2)) {
                if(op==1)pauseQueued=true;
                current.worker.post(()->{
                    if(current.listener==this)current.playback(op==2);
                    if(op==1)pauseQueued=false;
                });
            } else if(current!=null && op==AVRCP && data.readInt()==1 && data.readInt()!=0) {
                Object[] track={data.readString(),data.readString(),data.readString(),data.readLong()};
                boolean replay=replaying;
                pendingTracks.incrementAndGet();
                current.worker.post(()->{
                    pendingTracks.decrementAndGet();
                    if(current.listener!=this)return;
                    current.queueCluster(track);
                    if(replay)current.last=track; // already followed by verify, never request another replay
                    else current.changed(track);
                });
            }
            if(reply!=null)reply.writeNoException();
            return true;
        }
    }

    private void changed(Object[] track) {
        if(Arrays.equals(last,track))return;
        last=track;
        scheduleCheck(500);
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
        // Metadata service lifetime is independent of the phone profile.
        cancelChecks();
        worker.removeCallbacks(refresh);
        if(listener!=null)listener.owner=null;
        // The service may have accepted the token even if we lost its reply.
        if(listener!=null && service!=null)transact(UNREGISTER);
        subscribed=false;
        service=null;
        listener=null;
        last=null;
    }

    void close() {
        closed=true;
        worker.removeCallbacks(warmup);
        watchCluster(false);
        player.follow(false);
        detach();
        unbind();
    }
}
