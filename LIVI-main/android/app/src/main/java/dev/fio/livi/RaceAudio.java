// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.media.AudioManager;
import android.media.session.PlaybackState;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;

/** Restores only the race ringtone's interrupted Bluetooth session. */
final class RaceAudio {
    private static final String TAG="NyanRace";
    private static final String TRACK="is_track_mode";
    private static final String AVRCP="android.bluetooth.avrcp-controller.profile.action.TRACK_EVENT";
    private static final String PLAYBACK="android.bluetooth.avrcp-controller.profile.extra.PLAYBACK";
    private static final String CONNECTION="android.bluetooth.avrcp-controller.profile.action.CONNECTION_STATE_CHANGED";
    private static final String A2DP="android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED";
    private static final String HFP="android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED";
    private static final String SOURCE_API="com.incall.serversdk.source.ISourceManager";
    private static final String SOURCE_CALLBACK="com.incall.serversdk.source.ISourceCallback";
    private static final String MUSIC_API="com.incall.serversdk.bluetooth.music.IBluetoothMusicManager";
    private final Context context;
    private final AudioManager audio;
    private final java.util.function.Consumer<Boolean> musicState;
    private Session session;
    // The Bluetooth controller can be recreated without disconnecting the phone.
    private AtomicLong playerWake=new AtomicLong();
    // A reply may already be queued on the audio thread when the UI loses
    // and regains focus. Reject it until that thread has handled both events.
    private volatile int projectionVersion;
    private IBinder reader;
    void sourceReader(IBinder service) {
        if(reader==service)return;
        int version=++projectionVersion;
        reader=service;
        Session current=session;
        if(current!=null)current.worker.post(()->{
            current.tracks.player.sourceReader(service);
            current.handledVersion=version;
        });
    }
    void newProjection(){playerWake=new AtomicLong();}
    final ChanganAudio channel;
    private volatile boolean foreground,focused,skipTone;
    private volatile boolean autoPlay,pendingPlay;
    void autoplay(boolean enabled) {
        if(enabled && !autoPlay)pendingPlay=true;
        if(!enabled)pendingPlay=false;
        autoPlay=enabled;
    }
    void skipTone(boolean skip){skipTone=skip;}
    void windowFocus(boolean hasFocus) {
        if(focused==hasFocus)return;
        focused=hasFocus;
        projectionChanged();
    }
    private void projectionChanged() {
        Session current=session;
        boolean visible=foreground && focused;
        int version=++projectionVersion;
        if(current!=null)current.worker.post(()->{
            current.tracks.projectionChanged(visible);
            current.handledVersion=version;
        });
    }
    void foreground(boolean visible){
        if(foreground!=visible) {
            foreground=visible;
            projectionChanged();
        }
        if(!visible)cancelWheel();
        Session current=session;
        if(visible && current!=null)current.worker.post(current::autoplay);
    }
    private final Handler main=new Handler(android.os.Looper.getMainLooper());
    private int attempts;

    RaceAudio(Context context,java.util.function.Consumer<Boolean> musicState) {
        this.context=context.getApplicationContext();
        this.musicState=musicState;
        channel=new ChanganAudio(this.context,()->{
            Session current=session;
            if(current!=null)current.worker.post(()->{
                current.autoplay();
                current.tracks.projectionChanged(foreground && focused);
            });
        });
        audio=context.getSystemService(AudioManager.class);
    }

    // Keep active while the race screen briefly covers an existing Bluetooth projection.
    void follow(boolean active) {
        if(!active)channel.follow(false);
        if(active && session==null) {
            if(attempts==0)pendingPlay=autoPlay;
            attempts++;
            session=new Session();
            session.tracks.player.sourceReader(reader);
            session.start();
        } else if(!active && session!=null) {
            Session old=session;
            session=null;
            attempts=0;
            old.close();
        }
    }

    // Call before every explicit play, pause, stop, next or previous action handled by Purragan.
    void userTransport() {
        pendingPlay=false;
        Session current=session;
        if(current!=null)current.worker.post(()->{current.policy.cancel();current.worker.removeCallbacks(current);current.worker.removeCallbacks(current.reclaim);});
    }

    private volatile int wheelGeneration;
    void cancelWheel(){wheelGeneration++;}

    void wheel(android.view.KeyEvent event) {
        Session owner=session;
        if(owner==null || !foreground || !owner.transportReady || event.isCanceled()
                || event.getRepeatCount()!=0 || event.isLongPress()) {cancelWheel();return;}
        boolean down=event.getAction()==android.view.KeyEvent.ACTION_DOWN;
        int code=event.getKeyCode(),device=event.getDeviceId(),generation=wheelGeneration;
        long start=event.getDownTime(),time=event.getEventTime();
        owner.worker.post(()->owner.press(down,code,device,generation,start,time));
    }

    boolean blocked(){return session!=null && session.blocked;}

    boolean transportReady() {
        return session!=null && session.transportReady;
    }

    private final class Session implements Runnable {
        final HandlerThread thread=new HandlerThread("nyan-race-audio");
        final Handler worker=startThread(thread);
        final RaceResume policy=new RaceResume();
        final StockTrack tracks=new StockTrack(context,worker,this::canRefreshTrack,this::playingNow,this::canWakePlayer,playerWake);
        // Source callbacks can arrive on Binder while a confirmation is ahead
        // of both a departure from BT and a return in the audio queue.
        final AtomicInteger pendingRoutes=new AtomicInteger();
        int handledVersion=projectionVersion;
        boolean canWakePlayer() {
            if(pendingRoutes.get()!=0 || handledVersion!=projectionVersion || !foreground || !focused || policy.waiting() || !canRefreshTrack())return false;
            try {
                if(!channel.bluetoothNow() || !musicPlaying() || interrupted()
                        || sourceValue()!=RaceResume.BLUETOOTH || done || !foreground || !focused)return false;
                return handledVersion==projectionVersion && pendingRoutes.get()==0;
            } catch(RemoteException | RuntimeException unavailable){return false;}
        }
        boolean playingNow() {
            try {return !done && musicPlaying();}
            catch(RemoteException | RuntimeException unavailable){return false;}
        }
        boolean canRefreshTrack() {
            if(done || !ready || blocked || !transportReady)return false;
            try {
                return !interrupted() && sourceValue()==RaceResume.BLUETOOTH
                        && integer(music,MUSIC_API,3)==2 && integer(music,MUSIC_API,2)!=0 && !done;
            } catch(RemoteException | RuntimeException unavailable){return false;}
        }
        void followTracks() {
            tracks.follow(ready && !done && !blocked && transportReady && policy.source()==RaceResume.BLUETOOTH);
        }
        volatile boolean done;
        boolean receiverRegistered,observerRegistered,callbackRegistered,ready;
        boolean hfp;
        volatile boolean blocked;
        void updateProtection() {
            int id=policy.source();
            // Only latch states with a corresponding end event. AudioManager
            // can still report MODE_IN_CALL briefly after HFP disconnect.
            boolean protect=hfp || tts() || (id>=10 && id<=16) || id==19 || id==20;
            if(protect==blocked){followTracks();return;}
            blocked=protect;
            followTracks();
            if(ready){
                boolean playing=playingNow();
                tracks.protection(protect,playing);
                publish(playing);
            }
        }
        IBinder source,music;
        BluetoothDevice phone;
        final Runnable retry=()->{
            if(session!=this)return;
            session=null;
            follow(true);
        };


        volatile boolean transportReady;
        private IBinder idlePlayer;
        private int key,deviceId,pressGeneration;
        private long pressedAt;

        void press(boolean down,int code,int device,
                   int generation,long start,long time) {
            IBinder first=idlePlayer;
            idlePlayer=null;
            if(done || blocked || !foreground || !transportReady || generation!=wheelGeneration)return;
            if(!down && (first==null || key!=code || deviceId!=device || pressedAt!=start
                    || generation!=pressGeneration || time-start>=android.view.ViewConfiguration.getLongPressTimeout()))return;
            try {
                IBinder idle=tracks.player.idle();
                if(idle==null || interrupted() || !channel.bluetoothNow() || sourceValue()!=RaceResume.BLUETOOTH)return;
                if(down) {
                    idlePlayer=idle;
                    key=code; deviceId=device; pressedAt=start; pressGeneration=generation;
                    return;
                }
                if(first!=idle || integer(music,MUSIC_API,3)!=2 || integer(music,MUSIC_API,2)==0)return;
                int op;
                switch(code) {
                    case 85: op=musicPlaying()?9:8;break;
                    case 126: if(musicPlaying())return;op=8;break;
                    case 127: if(!musicPlaying())return;op=9;break;
                    case 87: op=11;break;
                    case 88: op=12;break;
                    default:return;
                }
                if(done || !foreground || generation!=wheelGeneration || interrupted()
                        || SystemClock.uptimeMillis()-time>=android.view.ViewConfiguration.getLongPressTimeout())return;
                call(music,MUSIC_API,op,null).recycle();
            } catch(RemoteException|RuntimeException unavailable) {
                Log.w(TAG,"Wheel command unavailable");
            }
        }
        private int checksLeft;
        private final Runnable recheck=()->{
            if(done || transportReady)return;
            checkTransport();
            if(transportReady && !done) {
                publishPlayback();
                autoplay();
            }
        };
        // A profile broadcast can precede the OEM service's state update.
        void refreshTransport() {
            worker.removeCallbacks(recheck);
            checksLeft=3;
            checkTransport();
        }
        void publishPlayback() {
            try {publish(musicPlaying());}
            catch(RemoteException|RuntimeException unavailable){publish(false);}
        }
        void checkTransport() {
            try {
                // Both the media stream and the remote controls must be connected.
                transportReady=integer(music,MUSIC_API,3)==2 && integer(music,MUSIC_API,2)!=0;
            } catch(RemoteException|RuntimeException unavailable) {
                transportReady=false;
                Log.w(TAG,"Bluetooth profile state unavailable");
            }
            followTracks();
            if(!done && !transportReady && checksLeft-- > 0)worker.postDelayed(recheck,1000);
        }

        // SourceType 1,3..9,17,18 are ordinary media. Never take focus from
        // telephony, announcements, vehicle audio, navigation or a camera.
        final Runnable reclaim=()->{
            if(done || !foreground || !ready || policy.waiting() || tracks.player.settling())return;
            try {
                if(!interrupted() && musicPlaying() && sourceValue()==policy.source()
                        && foreground && !done)call(source,SOURCE_API,1,RaceResume.BLUETOOTH).recycle();
            } catch(RemoteException|RuntimeException unavailable) {
                Log.w(TAG,"Bluetooth priority unavailable");
            }
        };
        final Binder callback=new Binder() {
            @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) throws RemoteException {
                if(code==INTERFACE_TRANSACTION){reply.writeString(SOURCE_CALLBACK);return true;}
                if(code!=1)return super.onTransact(code,data,reply,flags);
                data.enforceInterface(SOURCE_CALLBACK);
                int current=data.readInt(),previous=data.readInt();
                if(current!=previous)pendingRoutes.incrementAndGet();
                worker.post(()->{
                    if(current!=previous)pendingRoutes.decrementAndGet();
                    if(!done && ready) {
                        if(current==policy.source())return;
                        idlePlayer=null;
                        worker.removeCallbacks(reclaim);
                        policy.sourceChanged(current,previous,SystemClock.elapsedRealtime());
                        updateProtection();
                        boolean media=current==1 || (current>=3 && current<=9) || current==17 || current==18;
                        if(foreground && previous==RaceResume.BLUETOOTH && media
                                && !tracks.player.settling() && !policy.waiting())
                            worker.postDelayed(reclaim,current==RaceResume.RINGTONE?RaceResume.MODE_EVENT_WINDOW_MS:0);
                        scheduleRecovery();
                        if(current==RaceResume.BLUETOOTH)autoplay();
                    }
                });
                reply.writeNoException();
                return true;
            }
        };
        final ContentObserver observer=new ContentObserver(worker) {
            @Override public void onChange(boolean selfChange) {
                if(done || !ready)return;
                updateProtection();
                policy.modeChanged(Settings.System.getString(context.getContentResolver(),TRACK),SystemClock.elapsedRealtime());
                scheduleRecovery();
                autoplay();
            }
        };
        final BroadcastReceiver receiver=new BroadcastReceiver() {
            @Override public void onReceive(Context c,Intent intent) {
                if(done || !ready)return;
                // Metadata can arrive between DOWN and UP without changing the route.
                if(!AVRCP.equals(intent.getAction()))idlePlayer=null;
                if(HFP.equals(intent.getAction())) {
                    hfp=intent.getIntExtra("android.bluetooth.profile.extra.STATE",0)!=0;
                    updateProtection();
                    if(hfp){policy.cancel();worker.removeCallbacks(reclaim);}
                    else autoplay();
                    return;
                }
                if(CONNECTION.equals(intent.getAction()) || A2DP.equals(intent.getAction())) {
                    if(intent.getIntExtra("android.bluetooth.profile.extra.STATE",0)!=2) {
                        worker.removeCallbacks(reclaim);
                        policy.cancel();
                        policy.playback(false);
                        phone=null;
                        tracks.disconnected();
                        worker.removeCallbacks(recheck);
                        transportReady=false;
                        followTracks();
                        publish(false);
                        return;
                    }
                    refreshTransport();
                    publishPlayback();
                    autoplay();
                    return;
                }
                BluetoothDevice device=intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if(device!=null && phone!=null && !device.equals(phone)) {idlePlayer=null;policy.cancel();return;}
                if(device!=null)phone=device;
                if(intent.hasExtra(PLAYBACK)) {
                    PlaybackState state=intent.getParcelableExtra(PLAYBACK);
                    if(state!=null) {
                        boolean playing=state.getState()==PlaybackState.STATE_PLAYING;
                        try {
                            // requestSource(4) precedes its asynchronous callback. Read it here
                            // to preserve causality if AVRCP PAUSE reaches this queue first.
                            if(!playing && policy.source()==RaceResume.BLUETOOTH && sourceValue()==RaceResume.RINGTONE) {
                                policy.sourceChanged(RaceResume.RINGTONE,RaceResume.BLUETOOTH,SystemClock.elapsedRealtime());
                                followTracks();
                            }
                        } catch(RemoteException|RuntimeException error) {
                            policy.cancel();
                            Log.w(TAG,"race source read "+error.getClass().getSimpleName());
                        }
                        if(!playing)worker.removeCallbacks(reclaim);
                        tracks.playback(playing);
                        policy.playback(playing);
                        scheduleRecovery();
                        publish(playing);
                    }
                }
            }
        };

        void start() {
            worker.post(()->{
                try {
                    IBinder manager=(IBinder)Class.forName("android.os.ServiceManager")
                            .getMethod("getService",String.class).invoke(null,"com.incall.SVR_MNG_SERVICE");
                    tracks.clusterManager=manager;
                    tracks.projectionReady=()->!done && foreground && focused;
                    source=server(manager,"com.incall.SOURCE_SERVICE");
                    music=server(manager,"com.incall.bluetooth.music");
                    if(source==null || music==null)throw new RemoteException();
                    if(!SOURCE_API.equals(source.getInterfaceDescriptor()) || !MUSIC_API.equals(music.getInterfaceDescriptor()))
                        throw new RemoteException();
                    if(done)return;
                    sourceCallback(3);
                    callbackRegistered=true;
                    IntentFilter filter=new IntentFilter(AVRCP);
                    filter.addAction(HFP);
                    filter.addAction(CONNECTION);
                    filter.addAction(A2DP);
                    context.registerReceiver(receiver,filter,android.Manifest.permission.BLUETOOTH,worker);
                    receiverRegistered=true;
                    context.getContentResolver().registerContentObserver(Settings.System.getUriFor(TRACK),false,observer);
                    context.getContentResolver().registerContentObserver(Settings.System.getUriFor("com.iflytek.autofly.tts.state"),false,observer);
                    observerRegistered=true;
                    boolean playing=musicPlaying();
                    policy.initialize(sourceValue(),playing,Settings.System.getString(context.getContentResolver(),TRACK));
                    refreshTransport();
                    updateProtection();
                    ready=true;
                    followTracks();
                    publish(playing);
                    autoplay();
                } catch(ReflectiveOperationException|RemoteException|RuntimeException error) {
                    Log.w(TAG,"race recovery unavailable "+error.getClass().getSimpleName());
                    cleanup();
                    main.post(()->{
                        if(session==this && attempts<3)main.postDelayed(retry,1000);
                    });
                }
            });
        }

        void publish(boolean playing) {
            if(!done)musicState.accept(playing);
        }
        void autoplay() {
            if(done || !ready || !foreground || !pendingPlay || interrupted())return;
            try {
                if(blocked || !transportReady || !channel.bluetoothNow() || sourceValue()!=RaceResume.BLUETOOTH)return;
                pendingPlay=false;
                if(musicPlaying())return;
                if(!done && autoPlay && foreground && !interrupted() && sourceValue()==RaceResume.BLUETOOTH)
                    call(music,MUSIC_API,8,null).recycle();
            } catch(RemoteException|RuntimeException error) {
                Log.w(TAG,"Bluetooth autoplay was not confirmed");
            }
        }
        // IncallVehicleSetting stops and releases its player on LOSS_TRANSIENT.
        // Never hold focus while requesting Bluetooth playback.
        private final AudioManager.OnAudioFocusChangeListener toneFocus=change->{};
        private final Runnable toneReady=this::interruptTone;
        private void interruptTone() {
            if(done || !skipTone || !policy.canSkip(SystemClock.elapsedRealtime()))return;
            try {
                if(interrupted() || sourceValue()!=RaceResume.RINGTONE)return;
                // The mode notification can arrive before Android reports the
                // player active. Never request focus just because the mode changed.
                if(!audio.isMusicActive()) {
                    worker.postDelayed(toneReady,100);
                    return;
                }
                if(done || !policy.claimSkip(SystemClock.elapsedRealtime()))return;
                if(audio.requestAudioFocus(toneFocus,AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                    try {policy.focusGranted(SystemClock.elapsedRealtime());scheduleResume();}
                    finally {audio.abandonAudioFocus(toneFocus);}
                }
            } catch(RemoteException|RuntimeException unavailable) {
                Log.w(TAG,"Super Race tone could not be interrupted");
            }
        }
        void scheduleRecovery() {
            worker.removeCallbacks(toneReady);
            scheduleResume();
            interruptTone();
        }
        void scheduleResume() {
            worker.removeCallbacks(this);
            if(policy.waiting())worker.postDelayed(this,Math.max(0,policy.dueAt()-SystemClock.elapsedRealtime()));
        }

        int sourceValue() throws RemoteException {return integer(source,SOURCE_API,5);}
        boolean musicPlaying() throws RemoteException {return integer(music,MUSIC_API,5)!=0;}
        boolean interrupted() {
            return hfp || audio==null || audio.getMode()!=AudioManager.MODE_NORMAL || tts();
        }
        boolean tts() {
            return Settings.System.getInt(context.getContentResolver(),"com.iflytek.autofly.tts.state",0)==1;
        }

        public void run() {
            if(done || !ready || !policy.waiting())return;
            try {
                if(policy.resume(SystemClock.elapsedRealtime(),sourceValue(),musicPlaying(),interrupted(),audio.isMusicActive())) {
                    if(done || interrupted() || sourceValue()!=RaceResume.RINGTONE || musicPlaying())return;
                    // The stock player applies its own focus and Bluetooth mute bookkeeping.
                    call(source,SOURCE_API,1,RaceResume.BLUETOOTH).recycle();
                    if(done || interrupted() || sourceValue()!=RaceResume.BLUETOOTH || musicPlaying())return;
                    call(music,MUSIC_API,8,null).recycle();
                    Log.i(TAG,"restored Bluetooth after race tone");
                } else if(policy.waiting())worker.postDelayed(this,200);
            } catch(RemoteException|RuntimeException error) {
                policy.cancel();
                Log.w(TAG,"race recovery failed "+error.getClass().getSimpleName());
            }
        }
        void sourceCallback(int operation) throws RemoteException {
            Parcel data=Parcel.obtain(),reply=Parcel.obtain();
            try {
                data.writeInterfaceToken(SOURCE_API);
                data.writeStrongBinder(callback);
                if(!source.transact(operation,data,reply,0))throw new RemoteException();
                reply.readException();
            } finally {data.recycle();reply.recycle();}
        }
        void close(){done=true;main.removeCallbacks(retry);worker.post(this::cleanup);}
        void cleanup() {
            done=true;
            policy.cancel();
            tracks.close();
            worker.removeCallbacksAndMessages(null);
            if(observerRegistered){context.getContentResolver().unregisterContentObserver(observer);observerRegistered=false;}
            if(receiverRegistered){context.unregisterReceiver(receiver);receiverRegistered=false;}
            if(callbackRegistered){
                try {sourceCallback(4);}catch(RemoteException|RuntimeException error){Log.w(TAG,"source listener release "+error.getClass().getSimpleName());}
                callbackRegistered=false;
            }
            thread.quitSafely();
        }
    }

    private static Handler startThread(HandlerThread thread) {
        thread.start();
        return new Handler(thread.getLooper());
    }

    static IBinder server(IBinder manager,String name) throws RemoteException {
        if(manager==null)return null;
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try {
            if(!"com.incall.serversdk.server.ISvrManager".equals(manager.getInterfaceDescriptor()))throw new RemoteException();
            data.writeInterfaceToken("com.incall.serversdk.server.ISvrManager");
            data.writeString(name);
            if(!manager.transact(6,data,reply,0))throw new RemoteException();
            reply.readException();
            return reply.readStrongBinder();
        } finally {data.recycle();reply.recycle();}
    }
    private static int integer(IBinder service,String descriptor,int op) throws RemoteException {
        Parcel reply=call(service,descriptor,op,null);
        try {return reply.readInt();}finally{reply.recycle();}
    }
    private static Parcel call(IBinder service,String descriptor,int op,Integer arg) throws RemoteException {
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try {
            data.writeInterfaceToken(descriptor);
            if(arg!=null)data.writeInt(arg);
            if(!service.transact(op,data,reply,0))throw new RemoteException();
            reply.readException();
            return reply;
        } catch(RemoteException|RuntimeException error){reply.recycle();throw error;}
        finally {data.recycle();}
    }
}
