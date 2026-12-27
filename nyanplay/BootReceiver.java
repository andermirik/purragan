package dev.univ.nyanplay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;

// Prepare networking independently of opening the projection task.
public final class BootReceiver extends BroadcastReceiver {
    static final String ACTION_BOOT_HU="android.intent.action.ACTION_BOOT_HU";
    @Override public void onReceive(Context c,Intent intent) {
        String action=intent==null?null:intent.getAction();
        boolean updated=Intent.ACTION_MY_PACKAGE_REPLACED.equals(action);
        if ((!Intent.ACTION_BOOT_COMPLETED.equals(action) && !ACTION_BOOT_HU.equals(action) && !updated)
                || Build.VERSION.SDK_INT!=28) return;
        Context app=c.getApplicationContext();
        SuperRaceService.sync(app);
        HfpGainService.sync(app,!updated);
        // An already running EQ service has its own protected HU wake receiver.
        boolean cold=Intent.ACTION_BOOT_COMPLETED.equals(action);
        BluetoothEqService.sync(app,cold,cold?BluetoothEqService.BOOT:updated?"Обновление приложения":
                intent.getBooleanExtra("internet_return",false)?"Возврат из обновлений":BluetoothEqService.WAKE);
        IsgMemory.sync(app);
        LocalWifiService.watch(app);
        // Package replacement kills the old registered wake receiver. Re-arm it
        // without treating an update as ignition or opening/playing anything.
        if(updated)return;
        if(InternetSession.active(app)) {
            InternetSession.request(app,false,PlaySettings.boot(app));
            return;
        }
        String wired=Settings.Global.getString(app.getContentResolver(),"carplay_connect_status");
        if (wired!=null && !"invalid".equals(wired)) {
            LocalWifiService.bootNote(app,"Пропущено: активен проводной CarPlay");
            return;
        }
        if(PlaySettings.localWifi(app) && !PlaySettings.phoneHotspotTest(app)) {
            LocalWifiService.bootNote(app,"Подготавливаем точку 5 ГГц");
            try { LocalWifiService.boot(app); }
            catch(RuntimeException denied) {
                LocalWifiService.bootNote(app,"Android не запустил службу Wi-Fi ("+denied.getClass().getSimpleName()+")");
            }
            if(PlaySettings.boot(app))open(app);
            return;
        }
        LocalWifiService.bootNote(app,PlaySettings.boot(app)?"Запрошено открытие Purragan":
                PlaySettings.phoneHotspotTest(app)?"Точка iPhone, автозапуск выключен":"Выбран режим 2,4 ГГц");
        if (PlaySettings.boot(app)) {
            LocalWifiService.watch(app);
            open(app);
            return;
        }
        if (PlaySettings.phoneHotspotTest(app) || MainActivity.hotspot()
                || !Settings.System.canWrite(app)) return;
        PendingResult result=goAsync();
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable check=()->{
            Log.i("Purragan", MainActivity.hotspot()?"boot: AP ready":"boot: AP unavailable");
            result.finish();
        };
        handler.postDelayed(check,6500);
        try {
            TetherRequest.start(app,handler,()->Log.i("Purragan","boot: start rejected"));
        } catch (RuntimeException | LinkageError unavailable) {
            handler.removeCallbacks(check);
            Log.i("Purragan","boot: service unavailable");
            result.finish();
        }
    }

    private static void open(Context app) {
        try {
            // The OEM welcome window retains its own higher window layer.
            // MainActivity waits for LocalWifiService and resumes when it is revealed.
            app.startActivity(new Intent(app,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch(RuntimeException denied) {
            LocalWifiService.bootNote(app,"Android не открыл Purragan ("+denied.getClass().getSimpleName()+")");
        }
    }
}
