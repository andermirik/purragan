package android.car.hardware;
public class CarPropertyValue<T> {
    public static final int STATUS_AVAILABLE=0,STATUS_UNAVAILABLE=1,STATUS_ERROR=2;
    public native int getPropertyId();
    public native int getAreaId();
    public native int getStatus();
    public native long getTimestamp();
    public native T getValue();
}
