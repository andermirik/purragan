package android.car.media;

// Compile only. Implemented by the head unit's android.car library.
public abstract class CarAudioManager {
    public abstract int getEqMode() throws Exception;
    public abstract float getEqBandFreq(int band) throws Exception;
    public abstract void setEqMode(int mode) throws Exception;
    public abstract void setEqBandFreq(int band,float value) throws Exception;
}
