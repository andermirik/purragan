package dev.univ.nyanplay;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import android.os.RemoteException;

/** Registration and read-only music session lookup. It never gives another application a CarService binder. */
public final class CarBrokerService extends Service {
    private static final String DESCRIPTOR="dev.univ.nyanplay.CAR_BROKER";
    private final Binder registration=new Binder() {
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
            if(code==INTERFACE_TRANSACTION){reply.writeString(DESCRIPTOR);return true;}
            if(code!=1 && code!=2 && code!=3)return super.onTransact(code,data,reply,flags);
            if(Binder.getCallingUid()!=1000)throw new SecurityException("Car broker requires the OEM process");
            data.enforceInterface(DESCRIPTOR);
            int protocol=data.readInt();
            String token=data.readString();
            IBinder relay=data.readStrongBinder();
            if(data.dataAvail()!=0)throw new IllegalArgumentException("Unexpected car broker data");
            if(code==3){
                int id=CarServiceAdapter.registered(protocol,token,relay)?BluetoothEqService.musicSession():0;
                reply.writeNoException();
                reply.writeInt(id);
                return true;
            }
            if(code==1)CarServiceAdapter.register(protocol,token,relay);
            else CarServiceAdapter.invalidate(protocol,token,relay);
            reply.writeNoException();
            return true;
        }
    };
    @Override public IBinder onBind(Intent intent){return registration;}
}
