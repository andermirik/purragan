// Android 9 @SystemApi declarations from this vehicle. Never package these classes.
package android.net;
public class ConnectivityManager {
    public Network[] getAllNetworks(){throw new UnsupportedOperationException();}
    public NetworkCapabilities getNetworkCapabilities(Network n){throw new UnsupportedOperationException();}
    public abstract static class OnStartTetheringCallback {
        public void onTetheringStarted() {}
        public void onTetheringFailed() {}
    }
    public void stopTethering(int type) { throw new UnsupportedOperationException(); }
    public void startTethering(int type, boolean showProvisioningUi, OnStartTetheringCallback cb,
                               android.os.Handler handler) { throw new UnsupportedOperationException(); }
}
