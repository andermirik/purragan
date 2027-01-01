package dev.univ.nyanplay;

import android.content.Context;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Shared, on-demand access to the installed OEM SDK. Invoke manager operations on a worker. */
final class CarServiceAdapter implements AutoCloseable {
    enum Status { CONNECTING, CONNECTED, DENIED, UNAVAILABLE, DISCONNECTED, CLOSED }
    interface Listener { void changed(); }

    private static final Object LOCK=new Object();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final ExecutorService CLEANUP=Executors.newSingleThreadExecutor(task->{
        Thread thread=new Thread(task,"purragan-car-cleanup");thread.setDaemon(true);return thread;
    });
    private static Shared shared;
    private static long nextGeneration;
    private final Shared owner;
    private final Listener listener;
    private final List<Runnable> cleanups=new ArrayList<>();
    private boolean closed;

    private CarServiceAdapter(Shared owner,Listener listener){this.owner=owner;this.listener=listener;}

    static CarServiceAdapter open(Context context,Listener listener) {
        Context app=context.getApplicationContext();
        CarServiceAdapter adapter;
        synchronized(LOCK) {
            if(shared==null)shared=new Shared(app);
            adapter=new CarServiceAdapter(shared,listener);
            shared.clients.add(adapter);
            if(shared.token!=null) {
                try {SuperRaceService.carAdapter(app,true,false);}
                catch(RuntimeException failure) {
                    shared.status=Status.UNAVAILABLE;
                    log("start",failure);
                }
            }
        }
        adapter.notifyChanged();
        return adapter;
    }

    boolean isConnected(){synchronized(LOCK){return !closed && connected(owner);}}
    static boolean transportConnected(){synchronized(LOCK){return shared!=null && connected(shared);}}
    private static boolean connected(Shared owner){return owner.session!=null && owner.session.relay.isBinderAlive();}
    long generation(){synchronized(LOCK){return owner.generation;}}
    Status status(){synchronized(LOCK){return closed?Status.CLOSED:owner.status;}}

    Object manager(String name)throws Exception {
        if(name==null || name.isEmpty())throw new IllegalArgumentException("Service name is required");
        return session().manager(name);
    }

    <T>T manager(String name,Class<T> type)throws Exception{return type.cast(manager(name));}

    android.car.Car car()throws Exception{return session().car;}

    <T>android.car.hardware.CarPropertyValue<T> read(Class<T> type,int property,int area)throws Exception {
        return manager("property",android.car.hardware.property.CarPropertyManager.class)
                .getProperty(type,property,area);
    }

    // Dispatches once. A return or exception does not prove the vehicle's resulting state.
    <T>void set(Class<T> type,int property,int area,T value)throws Exception {
        manager("property",android.car.hardware.property.CarPropertyManager.class)
                .setProperty(type,property,area,value);
    }

    // Native SDK listener/ownership lifetimes belong to their caller. Capture
    // the same manager and listener here; cleanup runs once before final revoke.
    void onClose(Runnable cleanup) {
        if(cleanup==null)throw new NullPointerException("cleanup");
        synchronized(LOCK) {
            if(closed)throw new IllegalStateException("Car adapter is closed");
            cleanups.add(cleanup);
        }
    }

    private NativeSession session() {
        synchronized(LOCK) {
            if(closed)throw new IllegalStateException("Car adapter is closed");
            if(owner.session==null)throw new IllegalStateException("Car adapter is "+owner.status);
            return owner.session;
        }
    }

    @Override public void close() {
        NativeSession old=null;
        List<Runnable> release;
        synchronized(LOCK) {
            if(closed)return;
            closed=true;
            release=new ArrayList<>(cleanups);
            cleanups.clear();
            owner.clients.remove(this);
            if(owner.clients.isEmpty() && shared==owner) {
                shared=null;
                old=owner.session;
                owner.session=null;
                owner.status=Status.CLOSED;
                owner.generation=++nextGeneration;
                if(owner.tokenFile.exists() && !owner.tokenFile.delete())
                    Log.w("Purragan","Car broker token cleanup failed");
                // Keep this ordering serialized with open(): closing an old client
                // must not remove the next session's token or supervisor demand.
                try {SuperRaceService.carAdapter(owner.app,false,old==null && owner.token!=null);}
                catch(RuntimeException failure){log("stop",failure);}
            }
        }
        final NativeSession dispose=old;
        CLEANUP.execute(()->{
            for(Runnable cleanup:release)try{cleanup.run();}
                catch(RuntimeException | LinkageError failure){log("client cleanup",failure);}
            if(dispose!=null)dispose.dispose(true);
        });
    }

    /** Called only by CarBrokerService after its Binder identity check. */
    static void register(int protocol,String token,IBinder relay) {
        NativeSession previous=null;
        NativeSession incoming=null;
        RuntimeException rejected=null;
        List<CarServiceAdapter> changed;
        synchronized(LOCK) {
            Shared current=authenticated(protocol,token);
            if(relay==null)throw new IllegalArgumentException("Car relay is required");
            if(current.session!=null && current.session.relay.equals(relay))return;
            previous=current.session;
            current.session=null;
            current.generation=++nextGeneration;
            try {
                incoming=new NativeSession(current,relay);
                relay.linkToDeath(incoming.death,0);
                current.session=incoming;
                current.status=Status.CONNECTED;
            } catch(SecurityException failure) {
                current.status=Status.DENIED;log("register",failure);
                rejected=new SecurityException("Car SDK denied relay registration");
            } catch(Exception | LinkageError failure) {
                current.status=Status.UNAVAILABLE;log("register",failure);
                rejected=new IllegalStateException("Car SDK registration failed: "+failure.getClass().getSimpleName());
            }
            changed=new ArrayList<>(current.clients);
        }
        if(previous!=null){final NativeSession old=previous;CLEANUP.execute(()->old.dispose(false));}
        if(rejected!=null) {
            final NativeSession failed=incoming;
            CLEANUP.execute(()->{if(failed!=null)failed.dispose(true);else revoke(relay);});
        }
        notifyChanged(changed);
        if(rejected!=null)throw rejected;
    }

    static boolean registered(int protocol,String token,IBinder relay) {
        synchronized(LOCK){
            Shared owner=authenticated(protocol,token);
            return connected(owner) && owner.session.relay.equals(relay);
        }
    }

    static void invalidate(int protocol,String token,IBinder relay) {
        Shared current;
        synchronized(LOCK){current=authenticated(protocol,token);}
        lost(current,relay);
    }

    private static Shared authenticated(int protocol,String token) {
        if(protocol!=1)throw new IllegalArgumentException("Unsupported car broker protocol");
        Shared current=shared;
        if(current==null || current.token==null || token==null || !MessageDigest.isEqual(
                current.token.getBytes(StandardCharsets.US_ASCII),token.getBytes(StandardCharsets.US_ASCII)))
            throw new SecurityException("Car broker session is not authorized");
        return current;
    }

    private static void lost(Shared current,IBinder relay) {
        NativeSession previous;
        List<CarServiceAdapter> changed;
        synchronized(LOCK) {
            if(shared!=current || current.session==null || !current.session.relay.equals(relay))return;
            previous=current.session;
            current.session=null;
            current.status=Status.DISCONNECTED;
            current.generation=++nextGeneration;
            changed=new ArrayList<>(current.clients);
        }
        CLEANUP.execute(()->previous.dispose(false));
        notifyChanged(changed);
    }

    /** Supervisor outcomes describe setup only; successful Binder registration owns CONNECTED. */
    static void transportStatus(String code) {
        List<CarServiceAdapter> changed;
        synchronized(LOCK) {
            if(shared==null || shared.session!=null || shared.token==null)return;
            Status next;
            if("ROOT_REQUIRED".equals(code)||"ROOT_UNAVAILABLE".equals(code))next=Status.DENIED;
            else if("WAIT_TARGET".equals(code)||"LOCKED".equals(code))next=Status.CONNECTING;
            else if("READY_ENABLED".equals(code)||"READY_DISABLED".equals(code))return;
            else next=Status.UNAVAILABLE;
            if(shared.status==next)return;
            shared.status=next;
            changed=new ArrayList<>(shared.clients);
        }
        notifyChanged(changed);
    }

    private void notifyChanged() {
        if(listener==null)return;
        MAIN.post(()->{
            synchronized(LOCK){if(closed)return;}
            listener.changed();
        });
    }
    private static void notifyChanged(List<CarServiceAdapter> clients){for(CarServiceAdapter c:clients)c.notifyChanged();}
    private static void log(String operation,Throwable failure) {
        Log.w("Purragan","Car adapter "+operation+" "+failure.getClass().getSimpleName());
    }
    private static void revoke(IBinder relay) {
        Parcel request=Parcel.obtain(),reply=Parcel.obtain();
        try {
            request.writeInterfaceToken("android.car.ICar");
            if(!relay.transact(100,request,reply,0))Log.w("Purragan","Car relay revoke was not handled");
            else reply.readException();
        } catch(Exception failure){log("revoke",failure);}
        finally {reply.recycle();request.recycle();}
    }

    private static final class Shared {
        final Context app;
        final File tokenFile;
        final List<CarServiceAdapter> clients=new ArrayList<>();
        String token;
        NativeSession session;
        long generation=++nextGeneration;
        Status status=Status.CONNECTING;
        Shared(Context app) {
            this.app=app;
            tokenFile=new File(app.getFilesDir(),"car-broker.token");
            File temporary=new File(app.getFilesDir(),"car-broker.token.tmp");
            try {
                byte[] bytes=new byte[32];new SecureRandom().nextBytes(bytes);
                StringBuilder hex=new StringBuilder();
                for(byte value:bytes)hex.append(String.format(java.util.Locale.ROOT,"%02x",value&255));
                try(FileOutputStream output=new FileOutputStream(temporary)) {
                    output.write(hex.toString().getBytes(StandardCharsets.US_ASCII));
                    output.getFD().sync();
                }
                android.system.Os.chmod(temporary.getAbsolutePath(),0600);
                if(!temporary.renameTo(tokenFile))throw new java.io.IOException("Cannot publish session token");
                token=hex.toString();
            } catch(Exception failure) {
                status=Status.UNAVAILABLE;
                if(temporary.exists() && !temporary.delete())Log.w("Purragan","Car broker temporary cleanup failed");
                if(tokenFile.exists() && !tokenFile.delete())Log.w("Purragan","Car broker token cleanup failed");
                log("prepare",failure);
            }
        }
    }

    // Resolve the optional OEM library only after a relay arrives. The regular
    // application startup and disabled ISG do not construct any Android Car API.
    private static final class NativeSession {
        final IBinder relay;
        final Context app;
        final android.car.ICar remote;
        final android.car.Car car;
        final IBinder.DeathRecipient death;
        private Object input;
        NativeSession(Shared owner,IBinder relay)throws Exception {
            this.relay=relay;
            app=owner.app;
            remote=android.car.ICar.Stub.asInterface(relay);
            car=android.car.Car.class.getConstructor(Context.class,android.car.ICar.class,Handler.class)
                    .newInstance(owner.app,remote,MAIN);
            death=()->lost(owner,relay);
        }
        synchronized Object manager(String name)throws Exception {
            boolean inputName="input".equals(name)||"wt_car_input".equals(name);
            if(inputName && input!=null)return input;
            Object value=car.getCarManager(name);
            // car_inputkey has its own SDK factory and callback interface.
            // Only use the legacy alias fallback for callers of the legacy API.
            if(value==null && inputName) {
                if(input==null) {
                    IBinder binder=remote.getCarService("car_inputkey");
                    if(binder!=null)input=Class.forName("android.car.input.CarInputManager")
                            .getConstructor(IBinder.class,Context.class,Handler.class)
                            .newInstance(binder,app,MAIN);
                }
                value=input;
            }
            if(value==null)throw new UnsupportedOperationException("Car service unavailable: "+name);
            return value;
        }
        void dispose(boolean revoke) {
            try {relay.unlinkToDeath(death,0);}
            catch(RuntimeException failure){log("unlink",failure);}
            try {
                if(input!=null)try{input.getClass().getMethod("onCarDisconnected").invoke(input);}
                    catch(Exception failure){log("input disconnect",failure);}
                car.disconnect();
            } catch(RuntimeException failure){log("disconnect",failure);}
            finally {if(revoke)CarServiceAdapter.revoke(relay);}
        }
    }
}
