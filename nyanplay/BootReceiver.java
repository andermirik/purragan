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
        boolean ipo=ACTION_BOOT_HU.equals(action) || intent.getIntExtra("_mode",0)==1;
        if(!updated)LocalWifiService.coldBoot(app);
        if(!ipo && Intent.ACTION_BOOT_COMPLETED.equals(action))LocalWifiService.clearBootPair(app);
        long now=android.os.SystemClock.elapsedRealtime();
        boolean power=!updated && !intent.getBooleanExtra("internet_return",false);
        // IPO sends a separate ordered BOOT_COMPLETED. Its queue may drain
        // after the normal debounce window, even after the driver pressed Home.
        boolean paired=power && LocalWifiService.pairedBoot(app,ACTION_BOOT_HU.equals(action),
                ipo && Intent.ACTION_BOOT_COMPLETED.equals(action));
        if(paired){
            // The first wake process may have died before the registered
            // screen receiver was created. Restore it without reopening.
            VoiceHints.attach(app);
            LocalWifiService.watch(app);
            screenOn(app);
            return;
        }
        if(power && lastPower>=0 && now-lastPower<WAIT){
            screenOn(app);
            return;
        }
        if(updated || Intent.ACTION_BOOT_COMPLETED.equals(action))VoiceHints.attach(app);
        if(power)CarClock.restore(app);
        SuperRaceService.sync(app);
        HfpGainService.sync(app,!updated);
        // An already running EQ service has its own protected HU wake receiver.
        boolean cold=Intent.ACTION_BOOT_COMPLETED.equals(action) && !ipo;
        BluetoothEqService.sync(app,cold,cold?BluetoothEqService.BOOT:updated?"Обновление приложения":
                intent.getBooleanExtra("internet_return",false)?"Возврат из обновлений":BluetoothEqService.WAKE);
        IsgMemory.sync(app);
        VoiceService.sync(app);
        LocalWifiService.watch(app);
        // Package replacement kills the old registered wake receiver. Re-arm it
        // without treating an update as ignition or opening/playing anything.
        if(updated)return;
        cancelOpening();
        if(power){
            lastPower=-1;
            LocalWifiService.pending(app,-1);
        }
        if(InternetSession.active(app)) {
            // Let the exit callback recheck wired CarPlay and the current preference.
            if(power)lastPower=now;
            InternetSession.request(app,false,false);
            return;
        }
        if (wired(app)) {
            LocalWifiService.bootNote(app,"Пропущено: активен проводной CarPlay");
            if(power && PlaySettings.boot(app)){
                // The wired app may clear its previous state after the HU wake.
                wiredCheck=()->{
                    wiredCheck=null;
                    if(!wired(app) && PlaySettings.boot(app) && !InternetSession.active(app)
                            && startupWindow(app))
                        onReceive(app,new Intent(ACTION_BOOT_HU));
                };
                main.postDelayed(wiredCheck,WAIT);
            }
            return;
        }
        if(power)lastPower=now;
        if(PlaySettings.localWifi(app) && !PlaySettings.phoneHotspotTest(app)) {
            LocalWifiService.bootNote(app,"Подготавливаем точку 5 ГГц");
            try { LocalWifiService.boot(app); }
            catch(RuntimeException denied) {
                networkFinished(app,lastPower,"Android не запустил службу Wi-Fi ("+denied.getClass().getSimpleName()+")");
            }
            if(PlaySettings.boot(app))requestOpen(app,ipo && power);
            return;
        }
        LocalWifiService.bootNote(app,PlaySettings.boot(app)?"Запрошено открытие Purragan":
                PlaySettings.phoneHotspotTest(app)?"Точка iPhone, автозапуск выключен":"Выбран режим 2,4 ГГц");
        if (PlaySettings.boot(app)) {
            requestOpen(app,ipo && power);
            return;
        }
        if (PlaySettings.phoneHotspotTest(app) || MainActivity.hotspot()
                || !Settings.System.canWrite(app)) return;
        PendingResult result=goAsync();
        Handler handler=new Handler(Looper.getMainLooper());
        Runnable check=()->{
            Log.i("Purragan", MainActivity.hotspot()?"boot: AP ready":"boot: AP unavailable");
            if(result!=null)result.finish();
        };
        handler.postDelayed(check,6500);
        try {
            TetherRequest.start(app,handler,()->Log.i("Purragan","boot: start rejected"));
        } catch (RuntimeException | LinkageError unavailable) {
            handler.removeCallbacks(check);
            Log.i("Purragan","boot: service unavailable");
            if(result!=null)result.finish();
        }
    }

    private static boolean wired(Context app) {
        String state=Settings.Global.getString(app.getContentResolver(),"carplay_connect_status");
        return state!=null && !"invalid".equals(state);
    }

    // All callbacks run on the main looper. One retry belongs to this power
    // event only. A late Wi-Fi result must never reopen a dismissed activity.
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final int WAIT=6500;
    private static volatile long lastPower=-1;
    private static final String ATTEMPT="dev.univ.nyanplay.boot_attempt";
    private static long sequence=android.os.SystemClock.elapsedRealtime();
    private static Opening opening;
    private static String windowStatus,networkStatus;

    static long currentPower(){return lastPower;}

    static void returnFromInternet(Context app,long power) {
        if(power<0 || power!=lastPower)return;
        new BootReceiver().onReceive(app,new Intent(ACTION_BOOT_HU).putExtra("internet_return",true));
    }

    static void powerOff() {
        lastPower=-1;
        cancelOpening();
    }

    private static Runnable wiredCheck;
    static void cancelOpening() {
        if(wiredCheck!=null){main.removeCallbacks(wiredCheck);wiredCheck=null;}
        if(opening!=null){
            main.removeCallbacks(opening);
            if(opening.deferred)LocalWifiService.pending(opening.app,-1);
        }
        opening=null;
        windowStatus=null;
        networkStatus=null;
    }

    // A user launch never inherits an automatic attempt, even with singleTop.
    static boolean servicesPrepared(Intent source){
        return owns(source) && opening.synced;
    }

    private static boolean owns(Intent source) {
        return opening!=null && source.getLongExtra(ATTEMPT,0)==opening.id;
    }

    static boolean allowed(Context app,Intent source) {
        if(source.getLongExtra(ATTEMPT,0)==0){
            if(opening!=null || wiredCheck!=null)cancelOpening();
            if(LocalWifiService.pending(app)>=0)LocalWifiService.pending(app,-1);
            return true;
        }
        if(!owns(source))return false;
        if(lastPower>=0 && PlaySettings.boot(app) && !InternetSession.active(app) && !wired(app))return true;
        opening.finish("Автооткрытие отменено");
        return false;
    }

    static void leave(Intent source){
        if(owns(source))opening.onReceiveResult(2,null);
    }

    static void end(Intent source,String status) {
        if(owns(source))opening.finish(status);
    }

    static void focus(Context app,Intent source,boolean focused) {
        splash(app,source,focused);
        if(owns(source) && !opening.forwarded)opening.resumed=true;
    }

    static void splash(Context app,Intent source,boolean visible) {
        if(!owns(source) || opening.forwarded)return;
        opening.resumed=visible;
        if(visible) {
            main.removeCallbacks(opening);
            windowStatus="Открыта заставка, ждём приёмник";
            saveStatus(app);
        } else opening.arm();
    }

    static void handoff(Intent source,Intent receiver) {
        if(!owns(source))return;
        opening.resumed=false;
        opening.forwarded=true;
        dev.univ.nyanui.OpeningResult.attach(receiver,opening);
        windowStatus="Ждём окно приёмника";
        saveStatus(opening.app);
        opening.arm();
    }

    static void networkFinished(Context app,long power,String result) {
        if(power<0 || power!=lastPower)return;
        networkStatus=result;
        saveStatus(app);
    }

    private static void saveStatus(Context app) {
        String window=openingStatus(app);
        LocalWifiService.bootNote(app,networkStatus==null?window:networkStatus+". "+window);
    }

    static String openingStatus(Context app) {
        return windowStatus!=null?windowStatus:
                PlaySettings.boot(app)?"Автооткрытие не подтверждено":"Автооткрытие выключено";
    }

    private static void requestOpen(Context app,boolean ipo) {
        opening=new Opening(app);
        opening.synced=true;
        if(!ipo && LocalWifiService.interactive(app)){opening.launch();return;}
        LocalWifiService.pending(app,lastPower);
        opening.deferred=true;
        windowStatus="Ждём включения экрана и завершения заставки ГУ";
        saveStatus(app);
        screenOn(app);
    }

    static void screenOn(Context context){
        Context app=context.getApplicationContext();
        if(!LocalWifiService.interactive(app))return;
        if(opening==null){
            long power=LocalWifiService.pending(app);
            if(power<0)return;
            lastPower=power;
            opening=new Opening(app);
            opening.deferred=true;
        }
        // IPO starts WelcomeActivity after the boot animation (2 s + 500 ms on this HU).
        if(opening.deferred && !opening.scheduled){
            opening.initialTop=topWindow(app);
            opening.scheduled=true;
            main.postDelayed(opening,3000);
        }
    }

    private static boolean startupWindow(Context app){
        return startupWindow(topWindow(app));
    }

    private static String topWindow(Context app){
        return Settings.Global.getString(app.getContentResolver(),"top_app_window_package");
    }

    private static boolean startupWindow(String top){
        return "com.iflytek.autofly.launcher/.recommend.RecommendMainActivity".equals(top)
                || "com.iflytek.autofly.launcher/com.iflytek.autofly.launcher.recommend.RecommendMainActivity".equals(top)
                || "com.incall.welscreen/com.incall.activity.WelcomeActivity".equals(top)
                || "com.incall.welscreen/.activity.WelcomeActivity".equals(top);
    }

    private static final class Opening extends android.os.ResultReceiver implements Runnable {
        final Context app;
        final long id=++sequence;
        boolean retried,forwarded,resumed,deferred,scheduled,afterWake;
        String initialTop;
        int waiting,leaveChecks;
        boolean leaving,synced;
        Opening(Context app){super(main);this.app=app;}

        void arm() {
            main.removeCallbacks(this);
            main.postDelayed(this,WAIT);
        }

        void finish(String status) {
            main.removeCallbacks(this);
            if(deferred)LocalWifiService.pending(app,-1);
            opening=null;
            windowStatus=status;
            saveStatus(app);
        }

        @Override protected void onReceiveResult(int code,android.os.Bundle data) {
            if(opening!=this || (!forwarded && code!=2))return;
            if(code==2 && afterWake){
                leaving=true;
                leaveChecks=0;
                main.removeCallbacks(this);
                main.postDelayed(this,200);
                return;
            }
            if(code==1 && afterWake){
                main.removeCallbacks(this);
                main.postDelayed(this,800);
                return;
            }
            finish(code==1?"Окно приёмника открыто":"Выход из приёмника");
        }

        @Override public void run() {
            if(opening!=this)return;
            if(leaving){
                String visible=topWindow(app);
                if((visible==null || visible.isEmpty()) && leaveChecks++<1){
                    main.postDelayed(this,200);
                    return;
                }
                leaving=false;
                if(visible==null || !visible.startsWith("com.incall.welscreen/")){
                    finish("Выход из приёмника");
                    return;
                }
                resumed=false;
            }
            if(deferred){
                if(LocalWifiService.pending(app)!=lastPower || !PlaySettings.boot(app)
                        || InternetSession.active(app) || wired(app)){
                    finish("Автооткрытие отменено");
                    return;
                }
                if(!LocalWifiService.interactive(app)){scheduled=false;return;}
                String top=topWindow(app);
                if(top!=null && top.startsWith("com.incall.welscreen/") && waiting++<6){
                    main.postDelayed(this,1000);
                    return;
                }
                if(top!=null && !top.isEmpty() && !startupWindow(top)
                        && (top.startsWith("dev.fio.livi/") || !top.equals(initialTop))){
                    finish(top.startsWith("dev.fio.livi/")?"Приёмник уже открыт":"На экране другое приложение");
                    return;
                }
                LocalWifiService.pending(app,-1);
                deferred=false;
                afterWake=true;
                waiting=0;
                launch();
                return;
            }
            String top=topWindow(app);
            if(afterWake && forwarded){
                if(top!=null && top.startsWith("dev.fio.livi/")){
                    finish("Окно приёмника открыто");
                    return;
                }
            }
            if(retried) {
                if(!resumed)finish("После двух запросов окно не подтверждено");
                return;
            }
            if(!PlaySettings.boot(app) || InternetSession.active(app) || wired(app)) {
                finish("Повторное открытие отменено");
                return;
            }
            // AppListActivity is in the launcher package too. Only retry
            // over the two actual startup windows seen on this head unit.
            if((top==null || top.isEmpty() || top.startsWith("com.incall.welscreen/"))
                    && waiting++<6){
                main.postDelayed(this,1000);
                return;
            }
            if(!startupWindow(top)) {
                // An overlay can take focus without pausing the launcher.
                if(resumed)return;
                finish("Окно не подтверждено, повтор пропущен");
                return;
            }
            // Invalidate the previous receiver callback even within one wake.
            opening=new Opening(app);
            opening.synced=synced;
            opening.afterWake=afterWake;
            opening.retried=true;
            opening.launch();
        }

        void launch() {
            try {
                app.startActivity(new Intent(app,MainActivity.class).putExtra(ATTEMPT,id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                windowStatus=retried?"Повторный запрос открытия, ждём окно":"Запрошено открытие Purragan";
            } catch(RuntimeException denied) {
                windowStatus="Android не открыл Purragan ("+denied.getClass().getSimpleName()+")";
                if(retried){finish(windowStatus);return;}
            }
            saveStatus(app);
            arm();
        }
    }
}
