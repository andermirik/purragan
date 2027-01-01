package dev.univ.nyanplay;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class ReceiverInstaller {
    static final String PACKAGE = "dev.fio.livi";
    static final int VERSION = 110096;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static volatile boolean verifiedArchive;
    static boolean manualAvailable() { return verifiedArchive; }

    static boolean sameSigner(Signature[] first, Signature[] second) {
        return first != null && second != null && first.length > 0 && second.length > 0
                && new HashSet<>(Arrays.asList(first)).equals(new HashSet<>(Arrays.asList(second)));
    }

    // Updated during installation, assistant activation and settings resume.
    // The steering-wheel callback must not perform package queries.
    static volatile boolean ready;
    static boolean installed(Context context) {
        try {
            PackageManager manager = context.getPackageManager();
            PackageInfo receiver = manager.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES);
            PackageInfo own = manager.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
            return ready=receiver.versionCode >= VERSION && sameSigner(receiver.signatures, own.signatures);
        } catch (PackageManager.NameNotFoundException missing) { return ready=false; }
    }

    // A null error continues startup. Manual installation is offered only for
    // the already verified private APK and only when root installation failed.
    static void ensure(Context context, Consumer<String> result) {
        Context app = context.getApplicationContext();
        worker.execute(() -> {
            String error;
            try { error = install(app); }
            catch (Exception failure) { error = "Не удалось подготовить приёмник (" + failure.getClass().getSimpleName() + ")"; }
            final String message = error;
            main.post(() -> result.accept(message));
        });
    }

    static File archive(Context context) { return new File(context.getFilesDir(), "receiver.apk"); }

    private static String install(Context context) throws Exception {
        if (installed(context)) return null;
        verifiedArchive = false;
        PackageManager manager = context.getPackageManager();
        PackageInfo own = manager.getPackageInfo(context.getPackageName(), PackageManager.GET_SIGNATURES);
        try {
            PackageInfo old = manager.getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES);
            if (!sameSigner(old.signatures, own.signatures)) return "Подпись установленного приёмника отличается";
        } catch (PackageManager.NameNotFoundException missing) { /* First install. */ }
        File temporary = new File(context.getFilesDir(), "receiver.tmp");
        try (InputStream input = context.getAssets().open("receiver.apk");
                FileOutputStream output = new FileOutputStream(temporary)) {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            output.getFD().sync();
        }
        PackageInfo embedded = manager.getPackageArchiveInfo(temporary.getAbsolutePath(), PackageManager.GET_SIGNATURES);
        if (embedded == null || !PACKAGE.equals(embedded.packageName) || embedded.versionCode != VERSION
                || !sameSigner(embedded.signatures, own.signatures)) {
            temporary.delete();
            return "Проверка вложенного приёмника не пройдена";
        }
        File apk = archive(context);
        if (!temporary.renameTo(apk)) throw new IllegalStateException();
        verifiedArchive = true;
        String command = "if [ \"$(id -u)\" != 0 ]; then echo NYAN_RECEIVER ROOT_REQUIRED; "
                + "elif pm install -r -S " + apk.length() + " < " + DeviceShell.quote(apk.getAbsolutePath())
                + " >/dev/null 2>&1; then echo NYAN_RECEIVER INSTALLED; else echo NYAN_RECEIVER INSTALL_FAILED; fi";
        DeviceShell.run(context, command, "NYAN_RECEIVER", 60, () -> true);
        return installed(context) ? null : "Подтвердите установку встроенного приёмника в Android";
    }
}
