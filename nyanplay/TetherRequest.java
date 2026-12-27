package dev.univ.nyanplay;
import android.content.Context;
import android.net.ConnectivityManager;
import android.os.Handler;
import android.provider.Settings;

final class TetherRequest {
    static void start(Context context, Handler handler, Runnable failed) {
        if (!Settings.System.canWrite(context)) {
            failed.run();
            return;
        }
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) {
            failed.run();
            return;
        }
        manager.startTethering(0, true, new ConnectivityManager.OnStartTetheringCallback() {
            @Override public void onTetheringFailed() { failed.run(); }
        }, handler);
    }
}
