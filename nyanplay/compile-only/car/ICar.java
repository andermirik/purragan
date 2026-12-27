package android.car;
public interface ICar extends android.os.IInterface {
    android.os.IBinder getCarService(String service);
    int getCarConnectionType();
    void setCarServiceHelper(android.os.IBinder helper);
    abstract class Stub extends android.os.Binder implements ICar {
        public static native ICar asInterface(android.os.IBinder binder);
    }
}
