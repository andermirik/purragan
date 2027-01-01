package dev.univ.nyanplay.car;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Binder;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

/** Runs inside the admitted OEM process. Vehicle operations stay native Binder calls. */
public final class CarServiceBroker {
    private static final String APP="dev.univ.nyanplay";
    private static final String CAR="android.car.ICar";
    private static final String REGISTRY="dev.univ.nyanplay.CAR_BROKER";
    private static final File TOKEN=new File("/data/local/tmp/nyanplay-hook/control/car-token");
    private static volatile CarServiceBroker instance;
    private final Context context;
    private final Handler worker;
    private final Object lock=new Object();
    private final Binding car=new Binding(true), registry=new Binding(false);
    private String nonce,revokedNonce;
    private int appUid;
    private Generation current;

    public static synchronized void start(Context context) {
        if(instance!=null)return;
        if(!"com.incall.apps.vehiclesetting".equals(context.getPackageName()))
            throw new SecurityException("Unexpected car broker process");
        instance=new CarServiceBroker(context.getApplicationContext());
    }

    private CarServiceBroker(Context context) {
        this.context=context;
        HandlerThread thread=new HandlerThread("purragan-car-broker");
        thread.start();
        worker=new Handler(thread.getLooper());
        worker.post(watch);
    }

    private static void warn(String operation,Exception failure) {
        Log.w("PurraganCar",operation+" "+failure.getClass().getSimpleName());
    }

    private static String readToken() throws Exception {
        if(!TOKEN.exists())return null;
        if(Files.isSymbolicLink(TOKEN.toPath()) || !TOKEN.isFile()
                || !TOKEN.getCanonicalFile().equals(TOKEN.getAbsoluteFile()) || TOKEN.length()>256)
            throw new SecurityException("Invalid car broker token file");
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        try(FileInputStream in=new FileInputStream(TOKEN)) {
            byte[] buffer=new byte[257];
            int count;
            while((count=in.read(buffer))!=-1) {
                if(data.size()+count>256)throw new SecurityException("Oversized car broker token");
                data.write(buffer,0,count);
            }
        }
        String value=new String(data.toByteArray(),StandardCharsets.US_ASCII).trim();
        return value.matches("[A-Za-z0-9_-]{16,256}")?value:null;
    }

    // Connected sessions do no token polling, process launches or vehicle reads.
    private final Runnable watch=new Runnable() {
        @Override public void run() {
            try {
                synchronized(lock){if(current!=null)return;}
                // Before registration the app has no relay to revoke. Its last
                // client can disappear while either bind awaits a callback.
                String token=readToken();
                if(nonce!=null && !nonce.equals(token)){
                    park(nonce);
                    return;
                }
                if(nonce==null && token!=null && !token.equals(revokedNonce)) {
                    appUid=context.getPackageManager().getApplicationInfo(APP,0).uid;
                    nonce=token;
                }
                if(nonce!=null) {
                    registry.bind();
                    car.bind();
                    publish();
                }
            } catch(Exception failure) {warn("Broker connection",failure);}
            synchronized(lock){if(current!=null)return;}
            worker.removeCallbacks(this);
            worker.postDelayed(this,1000);
        }
    };

    private void schedule() {
        worker.removeCallbacks(watch);
        worker.post(watch);
    }

    private void publish() {
        if(nonce==null || registry.target==null || car.target==null)return;
        synchronized(lock) {
            if(current!=null && current.target==car.target && current.nonce.equals(nonce))return;
        }
        invalidateCurrent(true);
        Generation next;
        try {next=new Generation(nonce,appUid,car.target);}
        catch(RemoteException failure) {warn("Broker target",failure);return;}
        synchronized(lock) {current=next;}
        try {
            notifyRegistry(1,next);
        } catch(Exception failure) {
            warn("Broker registration",failure);
            synchronized(lock) {if(current==next)current=null;next.invalidate();}
            // A rejected nonce must not generate a perpetual registration loop.
            park(next.nonce);
        }
    }

    public static int musicSession(){
        CarServiceBroker broker=instance;
        if(broker==null)return 0;
        Generation generation;
        synchronized(broker.lock){generation=broker.current;}
        if(generation==null)return 0;
        try{return broker.notifyRegistry(3,generation);}
        catch(Exception unavailable){return 0;}
    }

    private int notifyRegistry(int code,Generation generation) throws RemoteException {
        IBinder target=registry.target;
        if(target==null)return 0;
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try {
            data.writeInterfaceToken(REGISTRY);
            data.writeInt(1);
            data.writeString(generation.nonce);
            data.writeStrongBinder(generation.top);
            if(!target.transact(code,data,reply,0))throw new RemoteException("Registry protocol unavailable");
            reply.readException();
            return code==3?reply.readInt():0;
        } finally {reply.recycle();data.recycle();}
    }

    private void lost(boolean targetCar,IBinder previous) {
        Binding binding=targetCar?car:registry;
        if(binding.target!=previous)return;
        binding.clearTarget();
        invalidateCurrent(targetCar);
        if(!targetCar && nonce!=null) {
            // The app died. An old nonce must not reconnect an obsolete session.
            park(nonce);
        } else schedule();
    }

    private void invalidateCurrent(boolean notify) {
        Generation old;
        synchronized(lock) {old=current;current=null;if(old!=null)old.invalidate();}
        if(old!=null && notify)try {notifyRegistry(2,old);}
        catch(Exception failure) {warn("Broker invalidation",failure);}
    }

    private void revoke(Generation generation) {
        synchronized(lock) {
            if(current!=generation)return;
            generation.invalidate();
            current=null;
        }
        worker.post(()->{
            try {notifyRegistry(2,generation);}
            catch(Exception failure) {warn("Broker revocation",failure);}
            // A later generation may already have superseded the revoked one.
            if(generation.nonce.equals(nonce))park(generation.nonce);
        });
    }

    private void park(String token) {
        revokedNonce=token;
        nonce=null;
        synchronized(lock) {
            if(current!=null){current.invalidate();current=null;}
        }
        car.unbind();
        registry.unbind();
        schedule();
    }

    private final class Binding {
        final boolean targetCar;
        boolean bound;
        Connection connection;
        volatile IBinder target;
        IBinder.DeathRecipient death;
        Binding(boolean targetCar){this.targetCar=targetCar;}
        void bind() {
            if(bound)return;
            Intent intent=targetCar?new Intent(CAR).setComponent(
                    new ComponentName("com.android.car","com.android.car.CarService")):
                    new Intent().setComponent(new ComponentName(APP,APP+".CarBrokerService"));
            Connection attempt=new Connection();
            connection=attempt;
            try {
                bound=context.bindService(intent,attempt,Context.BIND_AUTO_CREATE);
                if(!bound)connection=null;
            } catch(RuntimeException failure) {connection=null;throw failure;}
        }
        void clearTarget() {
            if(target!=null && death!=null)target.unlinkToDeath(death,0);
            target=null;death=null;
        }
        void unbind() {
            if(target!=null)invalidateCurrent(true);
            clearTarget();
            Connection previous=connection;
            connection=null;
            if(!bound)return;
            bound=false;
            try {context.unbindService(previous);}
            catch(RuntimeException failure) {warn("Broker unbind",failure);}
        }
        // Android may deliver an already queued callback after unbind. Each bind
        // gets a distinct listener so it cannot attach to a later app session.
        final class Connection implements ServiceConnection {
            boolean owns(){return bound && connection==this && nonce!=null;}
            @Override public void onServiceConnected(ComponentName name,IBinder service) {
                worker.post(()->{
                    if(!owns())return;
                    if(target==service){publish();return;}
                    if(target!=null) {
                        // A replacement may arrive without onServiceDisconnected.
                        // Invalidate before changing target or publish would keep
                        // the old generation and its stale manager cache alive.
                        invalidateCurrent(true);
                        clearTarget();
                    }
                    target=service;
                    death=()->worker.post(()->{if(owns())lost(targetCar,service);});
                    try {service.linkToDeath(death,0);publish();}
                    catch(RemoteException failure) {warn("Broker link",failure);lost(targetCar,service);}
                });
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                worker.post(()->{if(owns() && target!=null)lost(targetCar,target);});
            }
            @Override public void onBindingDied(ComponentName name) {
                worker.post(()->{
                    if(!owns())return;
                    if(target!=null)lost(targetCar,target);
                    // Registry loss may have parked and unbound both listeners.
                    if(connection!=this)return;
                    unbind();
                    schedule();
                });
            }
            @Override public void onNullBinding(ComponentName name) {
                worker.post(()->{
                    if(!owns())return;
                    unbind();
                    // A service which consistently returns null must not cause
                    // an immediate bind/callback loop on either process.
                    worker.removeCallbacks(watch);
                    worker.postDelayed(watch,1000);
                });
            }
        }
    }

    final class Generation {
        final String nonce;
        final int uid;
        final IBinder target;
        final Top top;
        final Map<IBinder,Forward> managers=new HashMap<>();
        boolean valid=true;
        Generation(String nonce,int uid,IBinder target)throws RemoteException {
            this.nonce=nonce;this.uid=uid;this.target=target;
            if(!CAR.equals(target.getInterfaceDescriptor()))throw new RemoteException("Unexpected car interface");
            top=new Top(this);
        }
        void invalidate(){valid=false;managers.clear();}
        void check()throws RemoteException {
            if(Binder.getCallingUid()!=uid)throw new SecurityException("Car broker caller denied");
            synchronized(lock) {
                if(!valid || current!=this)throw new RemoteException("Car broker session closed");
            }
        }
        IBinder wrap(IBinder binder)throws RemoteException {
            if(binder==null)return null;
            synchronized(lock) {
                if(!valid || current!=this)throw new RemoteException("Car broker session closed");
                Forward result=managers.get(binder);
                if(result==null) {result=new Forward(this,binder);managers.put(binder,result);}
                return result;
            }
        }
    }

    final class Top extends Binder {
        final Generation generation;
        Top(Generation generation){this.generation=generation;attachInterface(null,CAR);}
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
            generation.check();
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString(CAR);return true;}
            data.enforceInterface(CAR);
            if(code==100) {
                revoke(generation);
                if(reply!=null)reply.writeNoException();
                return true;
            }
            if(code!=2 && code!=3)throw new SecurityException("Internal CarService operation");
            if(reply==null || (flags&FLAG_ONEWAY)!=0)throw new IllegalArgumentException("Car request needs reply");
            long identity=Binder.clearCallingIdentity();
            try {
                if(code==2) {
                    String name=data.readString();
                    Parcel request=Parcel.obtain(),response=Parcel.obtain();
                    try {
                        request.writeInterfaceToken(CAR);request.writeString(name);
                        if(!generation.target.transact(2,request,response,0))return false;
                        response.readException();
                        IBinder manager=generation.wrap(response.readStrongBinder());
                        reply.writeNoException();reply.writeStrongBinder(manager);
                        return true;
                    } finally {response.recycle();request.recycle();}
                }
                data.setDataPosition(0);
                return generation.target.transact(code,data,reply,flags);
            } finally {Binder.restoreCallingIdentity(identity);}
        }
    }

    final class Forward extends Binder {
        final Generation generation;
        final IBinder target;
        Forward(Generation generation,IBinder target)throws RemoteException {
            this.generation=generation;this.target=target;
            attachInterface(null,target.getInterfaceDescriptor());
        }
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
            generation.check();
            long identity=Binder.clearCallingIdentity();
            try {return target.transact(code,data,reply,flags);}
            finally {Binder.restoreCallingIdentity(identity);}
        }
    }
}
