package dev.univ.nyanplay;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ResultReceiver;
import android.os.SystemClock;
import dev.univ.nyanui.StockSource;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Attached only to the existing signed Bluetooth-session binding. */
final class StockSourceBinder extends Binder {
    private final Context app;
    private final BooleanSupplier active;
    private static final AtomicBoolean reading=new AtomicBoolean();

    StockSourceBinder(Context app,BooleanSupplier active) {
        this.app=app;
        this.active=active;
    }

    @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) throws RemoteException {
        if(code!=StockSource.CHECK)return super.onTransact(code,data,reply,flags);
        data.enforceInterface(StockSource.API);
        if(!active.getAsBoolean() || (flags&FLAG_ONEWAY)==0)return false;
        int uid=Binder.getCallingUid();
        PackageManager pm=app.getPackageManager();
        try {
            if(uid!=pm.getApplicationInfo(ReceiverInstaller.PACKAGE,0).uid
                    || pm.checkSignatures(uid,android.os.Process.myUid())!=PackageManager.SIGNATURE_MATCH)return false;
        } catch(PackageManager.NameNotFoundException unavailable){return false;}
        ResultReceiver result=ResultReceiver.CREATOR.createFromParcel(data);
        if(data.dataAvail()!=0 || !reading.compareAndSet(false,true))return false;
        long deadline=SystemClock.elapsedRealtime()+StockSource.TIMEOUT_MS;
        new Thread(()->{
            boolean allowed=false;
            try {
                BooleanSupplier valid=()->active.getAsBoolean() && SystemClock.elapsedRealtime()<deadline;
                String dir=pm.getApplicationInfo(StockPreference.PACKAGE,0).dataDir;
                String command="if [ \"$(id -u)\" != 0 ]; then echo "+StockPreference.HEADER+" ROOT_REQUIRED; else CLASSPATH="
                        +DeviceShell.quote(app.getApplicationInfo().sourceDir)
                        +" /system/bin/app_process /system/bin dev.univ.nyanplay.StockPreference "
                        +DeviceShell.quote(dir)+"; fi";
                String answer=DeviceShell.query(app,command,StockPreference.HEADER,4,valid,
                        ()->deadline-SystemClock.elapsedRealtime());
                allowed=StockPreference.YES.equals(answer) && valid.getAsBoolean();
            } catch(Exception unavailable){ /* No confirmation. Keep observing passively. */ }
            finally {reading.set(false);}
            result.send(allowed?1:0,null);
        },"nyan-stock-source").start();
        return true;
    }
}
