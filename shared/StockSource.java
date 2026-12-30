package dev.univ.nyanui;

import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;
import android.os.ResultReceiver;

/** Only a one-shot confirmation. The receiver supplies no path or command. */
public final class StockSource {
    private StockSource() {}
    public static final String API="dev.univ.nyanplay.StockSource";
    public static final int CHECK=IBinder.FIRST_CALL_TRANSACTION;
    public static final int TIMEOUT_MS=5000;

    public static boolean request(IBinder owner,ResultReceiver callback) {
        Parcel data=Parcel.obtain();
        try {
            data.writeInterfaceToken(API);
            callback.writeToParcel(data,0);
            return owner.transact(CHECK,data,null,IBinder.FLAG_ONEWAY);
        } catch(RemoteException | RuntimeException unavailable){return false;}
        finally {data.recycle();}
    }
}
