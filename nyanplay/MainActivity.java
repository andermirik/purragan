package dev.univ.nyanplay;

import android.app.Activity;
import dev.univ.nyanui.NyanDialog;
import android.content.Intent;
import android.os.Handler;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.net.*;
import java.util.Collections;

public final class MainActivity extends Activity {
    private NyanDialog choice;
    private dev.univ.nyanui.NyanHome home;
    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        dev.univ.nyanui.NyanHome.foreground(this,true);
        if(!BootReceiver.servicesPrepared(getIntent())){
            VoiceHints.attach(this);
            VoiceService.sync(this);
            SuperRaceService.sync(this);
            HfpGainService.sync(this);
            BluetoothEqService.sync(this,false);
            IsgMemory.sync(this);
            LocalWifiService.watch(this);
        }
        home=new dev.univ.nyanui.NyanHome(this,false);
        setContentView(home);
    }
    private final Handler timer=new Handler();
    private final Runnable internetWait=()->{if(this.active && !this.leaving && !isFinishing() && !isDestroyed())begin();};
    private boolean localRequested;
    private boolean leaving;
    // Only a successful handoff transfers ownership of the voice hint.
    private boolean receiverStarted;
    private boolean active;
    private boolean installingReceiver;
    private String receiverError;

    private boolean mayContinue() {
        if(BootReceiver.allowed(this,getIntent()))return true;
        leaving=true;
        finish();
        return false;
    }

    private void prepareReceiver() {
        home.status("Подготавливаем встроенный приёмник…");
        if(installingReceiver)return;
        installingReceiver=true;
        ReceiverInstaller.ensure(this,error->{
            installingReceiver=false;
            receiverError=error;
            if(!active || isFinishing() || isDestroyed())return;
            if(!mayContinue())return;
            if(error==null)resumeConnection();else receiverFailure();
        });
    }

    private void receiverFailure() {
        BootReceiver.end(getIntent(),"Ошибка подготовки приёмника");
        // The retry and the Android installer are explicit user actions.
        setIntent(new Intent(this,MainActivity.class));
        if(choice!=null)choice.dismiss();
        choice=new NyanDialog(this,"Установка приёмника",receiverError);
        choice.setOnCancelListener(d->finish());
        choice.action("Повторить",false,()->{receiverError=null;prepareReceiver();});
        if(ReceiverInstaller.manualAvailable())choice.action("Установить",true,()->{
            try {
                if(!getPackageManager().canRequestPackageInstalls()) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
                    return;
                }
                startActivity(new Intent(Intent.ACTION_INSTALL_PACKAGE,
                        Uri.parse("content://dev.univ.nyanplay.receiver/receiver.apk"))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
            } catch(RuntimeException denied) {
                home.failure("Android не открыл установщик приёмника");
            }
        });
        choice.show();
    }
    private boolean requested;
    private boolean failed;
    private int attempt;
    private int checks;
    private final Runnable waitForAp=new Runnable() {
        public void run() {
            if (!active || leaving || isFinishing() || isDestroyed() || !mayContinue()) return;
            if(InternetSession.active(MainActivity.this)){begin();return;}
            if(localRequested && LocalWifiService.isBusy()) {
                home.status(LocalWifiService.last(MainActivity.this));
                timer.postDelayed(this,500);
                return;
            }
            if(localRequested && LocalWifiService.phase(MainActivity.this)==NetworkUi.ERROR) {
                getIntent().putExtra("startup_failed",true);
                networkFailure();return;
            }
            if (hotspot()) {
                connect(true);
                return;
            }
            if(localRequested) {
                String status=LocalWifiService.last(MainActivity.this);
                home.status(status);
                if(!LocalWifiService.isBusy() || checks++>=100) { networkFailure(); return; }
                timer.postDelayed(this,500);
                return;
            }
            if (failed || checks++ >= 30) {
                networkFailure();
                return;
            }
            timer.postDelayed(this,500);
        }
    };
    static boolean hotspot() {
        try {
            NetworkInterface ap=NetworkInterface.getByName("ap0");
            if (ap!=null && ap.isUp())
                for (InetAddress a: Collections.list(ap.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return true;
        } catch (SocketException | SecurityException ignored) {}
        return false;
    }
    private void connect(boolean system) {
        if(!mayContinue())return;
        if(InternetSession.active(this)){begin();return;}
        if (leaving) return;
        leaving=true;
        timer.removeCallbacks(waitForAp);
        if (choice!=null) choice.dismiss();
        boolean phone=PlaySettings.phoneHotspotTest(this);
        Intent receiver=new Intent().setClassName("dev.fio.livi",phone?
            "dev.fio.livi.PhoneJoin":"dev.fio.livi.LiviActivity");
        if (getPackageManager().resolveActivity(receiver,0)==null) {
            failureSettings("receiver");
            return;
        }
        receiver.putExtra("system_tether",system);
        receiver.putExtra("iphone_hotspot_test", PlaySettings.phoneHotspotTest(this));
        PlaySettings.receiverOptions(this,receiver);
        BootReceiver.handoff(getIntent(),receiver);
        try { startActivity(receiver); receiverStarted=true; }
        catch (SecurityException | android.content.ActivityNotFoundException e) {
            failureSettings("receiver");
            return;
        }
        finish();
    }
    private void settings(Intent intent) {
        if (intent.resolveActivity(getPackageManager())!=null) startActivity(intent);
        else finish();
    }

    private void networkFailure() {failureSettings("network");}

    private void failureSettings(String reason) {
        BootReceiver.end(getIntent(),"Ошибка открытия: "+reason);
        leaving=true;
        startActivity(new Intent(this,PlaySettings.class).putExtra("connection_failure",reason));
        finish();
    }

    private void showOptions(String message) {
        BootReceiver.end(getIntent(),"Открыт выбор подключения");
        setIntent(new Intent(this,MainActivity.class));
        if (choice!=null) choice.dismiss();
        boolean allowed=Settings.System.canWrite(this);
        choice=new NyanDialog(this,allowed?"Точка Wi-Fi не запустилась":"Доступ к настройкам",message);
        choice.setOnCancelListener(d->finish());
        if(!LocalWifiService.isBusy() && hotspot())choice.action("Использовать текущую сеть",false,()->connect(true));
        else if(!LocalWifiService.isBusy())choice.action("2,4 ГГц",false,()->{
            if(!LocalWifiService.isBusy())connect(false);
        });
        choice.action("Настройки", false, () -> startActivity(new Intent(this, PlaySettings.class)));
        if (!allowed) {
            choice.action("Разрешить",true,()->settings(new Intent(
                Settings.ACTION_MANAGE_WRITE_SETTINGS,Uri.parse("package:"+getPackageName()))));
        } else if (Build.VERSION.SDK_INT==28) {
            choice.action("Повторить",true,()->{
                if (!active || leaving) return;
                getIntent().removeExtra("startup_failed");
                timer.removeCallbacks(waitForAp);
                localRequested=false;
                requested=false;
                checks=0;
                failed=false;
                if(PlaySettings.localWifi(this) && !PlaySettings.phoneHotspotTest(this)
                        && !LocalWifiService.isBusy())LocalWifiService.start(this);
                begin();
            });
        }
        choice.show();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        BootReceiver.end(getIntent(),"Заставка открыта повторно");
        setIntent(intent);
        if(active)BootReceiver.focus(this,getIntent(),hasWindowFocus());
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(active && !leaving)BootReceiver.focus(this,getIntent(),focused);
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if(!receiverStarted)BootReceiver.leave(getIntent());
    }

    @Override protected void onResume() {
        super.onResume();
        dev.univ.nyanui.NyanHome.foreground(this,true);
        active=true;
        BootReceiver.focus(this,getIntent(),hasWindowFocus());
        if(!mayContinue() || installingReceiver)return;
        if(!ReceiverInstaller.installed(this)) {
            if(receiverError!=null)receiverFailure();else prepareReceiver();
            return;
        }
        receiverError=null;
        resumeConnection();
    }

    private void resumeConnection() {
        if(getIntent().getBooleanExtra("show_options",false)) {
            getIntent().removeExtra("show_options");
            showOptions(LocalWifiService.last(this));
            return;
        }
        if(getIntent().getBooleanExtra("startup_failed",false)) {
            if(PlaySettings.localWifi(this) && !PlaySettings.phoneHotspotTest(this)
                    && !LocalWifiService.isBusy() && LocalWifiService.phase(this)!=NetworkUi.READY) {
                networkFailure();
                return;
            }
            getIntent().removeExtra("startup_failed");
        }
        localRequested=false; requested=false; failed=false; checks=0;
        begin();
    }

    private void begin() {
        if (leaving || !mayContinue()) return;
        if(InternetSession.active(this)) {
            if(LocalWifiService.internetSwitching()) {
                home.status(InternetSession.status(this));
                timer.postDelayed(internetWait,500);
            } else if(!InternetSession.ready(this) || hotspot()) {
                home.failure(InternetSession.status(this));
                home.primary("Повторить подключение",()->{InternetSession.request(this,true,true);timer.postDelayed(internetWait,500);});
            } else {
                leaving=true;
                InternetSession.open(this);
                finish();
            }
            return;
        }
        home.busy();
        if (choice!=null) choice.dismiss();
        if (PlaySettings.phoneHotspotTest(this)) {
            if (hotspot() && PlaySettings.join(this) && Settings.System.canWrite(this)) {
                try {
                    getSystemService(android.net.ConnectivityManager.class).stopTethering(0);
                } catch (RuntimeException | LinkageError unavailable) {
                    home.failure("Выключите точку ГУ в настройках Android");
                }
            }
            connect(false);
            return;
        }
        if(LocalWifiService.isBusy()) {
            localRequested=true;
            home.status(LocalWifiService.last(this));
            timer.postDelayed(waitForAp,500);
            return;
        }
        if(Build.VERSION.SDK_INT==28 && !LocalWifiService.prepared(this)
                && Settings.System.canWrite(this) && new ShellPassword(this).saved()) {
            LocalWifiService.prepare(this,PlaySettings.localWifi(this)?1:0);
            localRequested=true;
            home.status(LocalWifiService.last(this));
            timer.postDelayed(waitForAp,500);
            return;
        }
        if (hotspot()) {
            connect(true);
            return;
        }
        if (PlaySettings.localWifi(this)) {
            if(!localRequested) { LocalWifiService.start(this); localRequested=true; }
            home.status(LocalWifiService.last(this));
            timer.postDelayed(waitForAp,1000);
            return;
        }
        if (!Settings.System.canWrite(this)) {
            failureSettings("permission");
            return;
        }
        if (Build.VERSION.SDK_INT!=28) {
            networkFailure();
            return;
        }
        if (choice!=null) choice.dismiss();
        home.status("Включаем точку автомобиля…");
        if (!requested) {
            requested=true;
            int current=++attempt;
            try {
                TetherRequest.start(this,timer,()->{
                    if (current==attempt) failed=true;
                });
            } catch (RuntimeException | LinkageError unavailable) {
                failed=true;
            }
        }
        timer.post(waitForAp);
    }
    @Override protected void onPause() {
        timer.removeCallbacks(internetWait);
        active=false;
        timer.removeCallbacks(waitForAp);
        if(!receiverStarted) {
            BootReceiver.splash(this,getIntent(),false);
            dev.univ.nyanui.NyanHome.foreground(this,false);
        }else dev.univ.nyanui.NyanHome.handoff();
        super.onPause();
    }
    @Override protected void onDestroy() {
        if(isFinishing() && !receiverStarted)BootReceiver.end(getIntent(),"Заставка закрыта");
        if (choice!=null) choice.dismiss();
        super.onDestroy();
    }
}
