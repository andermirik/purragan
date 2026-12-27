package android.car.hardware;
public abstract class CarSensorManager {
    public abstract CarSensorEvent getLatestSensorEvent(int sensor)throws Exception;
}
