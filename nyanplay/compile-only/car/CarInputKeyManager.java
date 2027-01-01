package android.car.hardware.inputKey;

// These spellings are part of the installed OEM SDK.
public class CarInputKeyManager {
    public interface KeyEventListener { void onKeyEvent(int code,CarKeyEvent event); }
    public native void registerKeyEventListerer(KeyEventListener listener);
    public native void unRegisterKeyEventListerer(KeyEventListener listener);
}
