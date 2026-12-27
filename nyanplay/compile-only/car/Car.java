package android.car;
// Compile-time signatures of the optional UNI-V Android 9 library.
public abstract class Car {
    public Car(android.content.Context c,ICar service,android.os.Handler handler){}
    public static native Car createCar(android.content.Context c,android.content.ServiceConnection connection);
    public abstract void connect();
    public abstract void disconnect();
    public abstract Object getCarManager(String service);
}
