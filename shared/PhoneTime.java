package dev.univ.nyanui;

public final class PhoneTime {
    public static boolean fresh(long received,long now) {
        return received>=0 && now>=received && now-received<=60000;
    }
    // The two epochs are 31 years apart. Use the Android 9 platform release
    // as a lower bound, never the (possibly reset) head unit wall clock.
    static final long APPLE=978307200L, ANDROID_P=1533513600L;
    public static long unix(long seconds) {
        if(seconds<ANDROID_P-APPLE || seconds>=ANDROID_P+APPLE)return -1;
        return seconds<ANDROID_P ? seconds+APPLE : seconds;
    }
}
