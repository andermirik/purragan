package android.car.hardware.property;
public abstract class CarPropertyManager {
    public abstract <T>android.car.hardware.CarPropertyValue<T> getProperty(Class<T> type,int property,int area)throws Exception;
    public abstract <T>void setProperty(Class<T> type,int property,int area,T value)throws Exception;
}
