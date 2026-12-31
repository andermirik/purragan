package android.car.hardware.property;
public abstract class CarPropertyManager {
    public interface CarPropertyEventListener {
        void onChangeEvent(android.car.hardware.CarPropertyValue value);
        void onErrorEvent(int property,int area);
    }
    public abstract boolean registerListener(CarPropertyEventListener listener,int property,float rate)throws Exception;
    public abstract void unregisterListener(CarPropertyEventListener listener,int property);
    public abstract <T>android.car.hardware.CarPropertyValue<T> getProperty(Class<T> type,int property,int area)throws Exception;
    public abstract <T>android.car.hardware.CarPropertyValue<T> getProperty(int property,int area)throws Exception;
    public abstract <T>void setProperty(Class<T> type,int property,int area,T value)throws Exception;
}
