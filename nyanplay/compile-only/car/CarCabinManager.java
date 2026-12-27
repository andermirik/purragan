package android.car.hardware.cabin;
public abstract class CarCabinManager {
    public abstract int getIntProperty(int property,int area)throws Exception;
    public abstract void setIntProperty(int property,int area,int value)throws Exception;
}
