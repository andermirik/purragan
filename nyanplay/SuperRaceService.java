package dev.univ.nyanplay;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

// The foreground service supervises an on-device injector. The target process
// owns the resident hook and completes its active transition even after disable.
public final class SuperRaceService extends Service {
    static final String KEY = "super_race_hook";
    private static volatile String status = "Перехват ещё не проверен";
    private static volatile String musicStatus="Автовоспроизведение штатного Bluetooth ещё не проверено";
    private static boolean running;
    private static volatile boolean launchUi;
    private static volatile boolean carAdapter;
    private final HandlerThread thread = new HandlerThread("nyan-super-race");
    private Handler worker;
    private volatile boolean closed;
    private boolean registered;
    private String previousCode;
    private String previousMusicCode;

    private static boolean suppressAutoplay(Context context) {
        return !context.getSharedPreferences(PlaySettings.PREFERENCES,0).getBoolean("bt_on_open",false);
    }

    static boolean enabled(Context context) {
        return context.getSharedPreferences(PlaySettings.PREFERENCES, 0).getBoolean(KEY, true);
    }

    static String label() { return status; }
    static String musicLabel() { return musicStatus; }

    private static boolean disablingDone(String result) {
        // These paths have already persisted disabled, even if the OEM process
        // is absent or incompatible. LOCKED/ROOT_REQUIRED do not prove that.
        return "DISABLED".equals(result)||"READY_DISABLED".equals(result)||"WAIT_TARGET".equals(result)
                ||"UPDATE_REBOOT".equals(result)||"WRONG_BUILD".equals(result);
    }

    static void carAdapter(Context context,boolean needed) {
        carAdapter=needed;
        if(!needed && !running)return;
        try {context.startForegroundService(new Intent(context,SuperRaceService.class));}
        catch(RuntimeException failure){
            Log.w("Purragan","Car adapter supervisor "+failure.getClass().getSimpleName());
            CarServiceAdapter.transportStatus("COMPONENT_MISSING");
        }
    }

    static void launchUi(Context context,boolean visible) {
        launchUi=visible;
        if(!visible && !running)return;
        try {context.startForegroundService(new Intent(context,SuperRaceService.class));}
        catch(RuntimeException failure){status="Android не запустил сервис автомобиля";}
    }

    static synchronized void sync(Context context) {
        android.content.SharedPreferences prefs = context.getSharedPreferences(PlaySettings.PREFERENCES, 0);
        if (!enabled(context) && !suppressAutoplay(context) && !running && !prefs.getBoolean("hook_requested", false)) return;
        if (enabled(context) || suppressAutoplay(context)) prefs.edit().putBoolean("hook_requested", true).apply();
        try { context.startForegroundService(new Intent(context, SuperRaceService.class)); }
        catch (RuntimeException failure) { status = "Android не запустил перехват Super Race"; }
    }

    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (BootReceiver.ACTION_BOOT_HU.equals(intent.getAction())) {
                scheduleNow();
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        thread.start();
        worker = new Handler(thread.getLooper());
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("super_race", "Super Race", NotificationManager.IMPORTANCE_LOW));
        startForeground(63, new Notification.Builder(this, "super_race")
                .setSmallIcon(getApplicationInfo().icon).setContentTitle("Purragan")
                .setContentText("Проверка перехвата Super Race").build());
        registerReceiver(wake, new IntentFilter(BootReceiver.ACTION_BOOT_HU),
                android.Manifest.permission.REBOOT, null);
        registered = true;
        running = true;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        scheduleNow();
        return START_STICKY;
    }

    private void scheduleNow() {
        // All scheduling lives on one queue, including refreshes received during a running check.
        worker.post(()->{
            if(closed)return;
            // A new power/settings event retries a static incompatibility or
            // reconciles a previously disabled target. Idle checks do not hash
            // an unused OEM APK repeatedly.
            previousMusicCode=null;
            previousCode=null;
            worker.removeCallbacks(check);
            worker.post(check);
        });
    }

    private final Runnable check = new Runnable() {
        @Override public void run() {
            if (closed) return;
            if(!enabled(SuperRaceService.this) && !suppressAutoplay(SuperRaceService.this) && !launchUi && !carAdapter &&
                    !getSharedPreferences(PlaySettings.PREFERENCES,0).getBoolean("hook_requested",false)) {
                stopSelf();
                return;
            }
            // The native Binder owns health and reconnection. With no other
            // policy pending, a healthy adapter needs no root reconciliation.
            if(carAdapter && CarServiceAdapter.transportConnected()
                    && !enabled(SuperRaceService.this) && !suppressAutoplay(SuperRaceService.this)
                    && !launchUi && !getSharedPreferences(PlaySettings.PREFERENCES,0).getBoolean("hook_requested",false)) {
                worker.postDelayed(this,10000);
                return;
            }
            String code;
            String sent=null;
            try {
                File directory = assets();
                sent=enabled(SuperRaceService.this)?"1":"0";
                if("1".equals(sent) || suppressAutoplay(SuperRaceService.this)) {
                    synchronized(SuperRaceService.class) {
                        getSharedPreferences(PlaySettings.PREFERENCES,0).edit().putBoolean("hook_requested",true).apply();
                    }
                }
                code = execute(directory,sent);
            } catch (Exception failure) {
                code = "COMPONENT_MISSING";
            }
            if (closed) return;
            synchronized(SuperRaceService.class) {
                if("0".equals(sent) && !enabled(SuperRaceService.this) && !suppressAutoplay(SuperRaceService.this) &&
                        disablingDone(previousMusicCode) && disablingDone(code)) {
                    getSharedPreferences(PlaySettings.PREFERENCES,0).edit().putBoolean("hook_requested",false).apply();
                }
            }
            status = describe(code);
            if (!code.equals(previousCode)) {
                previousCode = code;
                Log.i("Purragan", "Super Race " + code);
            }
            // These launcher results already persisted 'disabled', or found no target process.
            if (!enabled(SuperRaceService.this) && !suppressAutoplay(SuperRaceService.this)
                    && !launchUi && !carAdapter && disablingDone(code) && disablingDone(previousMusicCode)) stopSelf();
            else if (!"COMPONENT_MISSING".equals(code)) worker.postDelayed(this, 10000);
            else stopSelf();
        }
    };

    private File assets() throws Exception {
        File directory = new File(getFilesDir(), "race-hook");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException();
        long updated = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
        File marker = new File(directory, "installed-" + updated);
        if (marker.isFile()) return directory;
        for (String name : new String[]{"frida-inject", "hook.js", "media-hook.js", "car-bridge.dex", "launch.sh", "race-in.wav", "race-out.wav"}) {
            File temporary = new File(directory, name + ".tmp");
            try (InputStream input = getAssets().open("frida/" + name);
                    FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[16384];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                output.getFD().sync();
            }
            if (!temporary.renameTo(new File(directory, name))) throw new IllegalStateException();
        }
        if (!marker.createNewFile()) throw new IllegalStateException();
        return directory;
    }

    private String execute(File directory, String desired) throws Exception {
        String launcher="/system/bin/sh " + DeviceShell.quote(new File(directory,"launch.sh").getAbsolutePath())
                + " " + DeviceShell.quote(directory.getAbsolutePath());
        String music=previousMusicCode;
        if(!"WRONG_BUILD".equals(music) && !("DISABLED".equals(music) && !suppressAutoplay(this)))
            music=DeviceShell.run(this,launcher+" "+(suppressAutoplay(this)?"1":"0")+" 0 0 media",
                    "NYAN_HOOK",20,()->!closed);
        if(!music.equals(previousMusicCode)) {
            previousMusicCode=music;
            Log.i("Purragan","Music autoplay policy "+music);
        }
        musicStatus="READY_ENABLED".equals(music)?"Автовоспроизведение штатного Bluetooth заблокировано":
                "READY_DISABLED".equals(music)||"DISABLED".equals(music)?"Автовоспроизведение штатного Bluetooth разрешено":
                "WAIT_TARGET".equals(music)?"Автовоспроизведение: ожидаем штатный плеер":
                "WRONG_BUILD".equals(music)?"Автовоспроизведение: версия штатного плеера отличается":
                "Автовоспроизведение: защита не подтверждена ("+music+")";
        String command = launcher + " " + desired
                + " " + (getSharedPreferences(PlaySettings.PREFERENCES,0).getBoolean("super_race_sound",true)?"1":"0")
                + " " + ((launchUi||carAdapter)?"1":"0");
        if("0".equals(desired) && !launchUi && !carAdapter && "DISABLED".equals(previousCode))return "DISABLED";
        String result=DeviceShell.run(this, command, "NYAN_HOOK", 20, () -> !closed);
        if(carAdapter)CarServiceAdapter.transportStatus(result);
        return result;
    }

    static String describe(String code) {
        switch (code) {
            case "READY_ENABLED": return "Перехват Super Race подтверждён";
            case "READY_DISABLED": case "DISABLED": return "Перехват выключен, текущий выход завершит штатные действия";
            case "WAIT_TARGET": return "Ожидаем штатное приложение автомобиля";
            case "LOCKED": return "Перехват запускается";
            case "ROOT_REQUIRED": case "ROOT_UNAVAILABLE": return "Для перехвата нужен доступ root UID 0";
            case "WRONG_BUILD": return "Версия штатного приложения отличается от проверенной";
            case "UPDATE_REBOOT": return "Новая версия перехвата применится после перезагрузки ГУ";
            case "COMPONENT_MISSING": return "В сборке отсутствует Android-компонент Frida";
            default: return "Перехват не подтверждён (" + code + ")";
        }
    }

    @Override public void onDestroy() {
        closed = true;
        running = false;
        if (registered) unregisterReceiver(wake);
        worker.removeCallbacksAndMessages(null);
        thread.quitSafely();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
