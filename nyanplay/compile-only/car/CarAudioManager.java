package android.car.media;

// Compile only. Implemented by the head unit's android.car library.
public abstract class CarAudioManager {
    public abstract int getVolumeGroupIdForUsage(int usage) throws Exception;
    public abstract int[] getUsagesForVolumeGroupId(int group) throws Exception;
    public abstract int getGroupMinVolume(int group) throws Exception;
    public abstract int getGroupMaxVolume(int group) throws Exception;
    public abstract int getGroupVolume(int group) throws Exception;
    public abstract void setGroupVolume(int group,int index,int flags) throws Exception;
    public abstract int getEqMode() throws Exception;
    public abstract float getEqBandFreq(int band) throws Exception;
    public abstract void setEqMode(int mode) throws Exception;
    public abstract void setEqBandFreq(int band,float value) throws Exception;
}
