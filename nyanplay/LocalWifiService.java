package dev.univ.nyanplay;

import android.app.*;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.Intent;
import android.os.*;
import android.provider.Settings;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

public final class LocalWifiService extends Service {
    private static final java.util.concurrent.ExecutorService networkWorker=
            java.util.concurrent.Executors.newSingleThreadExecutor(task->{Thread thread=new Thread(task,"nyan-network");thread.setDaemon(true);return thread;});
    private static volatile boolean internetSwitching;
    private static volatile long internetGeneration;
    static boolean internetSwitching(){return internetSwitching;}
    static volatile boolean running;
    private static volatile boolean watching;
    private static final String SHUTDOWN_HU="android.intent.action.ACTION_SHUTDOWN_HU";
    private SharedPreferences startupPreferences;
    // A sticky service can be recreated between the IPO broadcast and display wake.
    private static final String PENDING="opening_since";
    static void pending(Context c,long since){
        SharedPreferences.Editor editor=c.getSharedPreferences(STORE,0).edit();
        if(since<0)editor.remove(PENDING);
        else editor.putLong(PENDING,since).putInt("opening_boot",Settings.Global.getInt(c.getContentResolver(),"boot_count",-1));
        editor.apply();
    }
    static long pending(Context c){
        SharedPreferences prefs=c.getSharedPreferences(STORE,0);
        long since=prefs.getLong(PENDING,-1);
        if(since<0)return -1;
        long age=SystemClock.elapsedRealtime()-since;
        if(age>=0 && prefs.getInt("opening_boot",-2)==Settings.Global.getInt(c.getContentResolver(),"boot_count",-1))
            return since;
        pending(c,-1);
        return -1;
    }
    static boolean pairedBoot(Context c,boolean hu,boolean completed){
        SharedPreferences prefs=c.getSharedPreferences(STORE,0);
        int boot=Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
        boolean paired=completed && prefs.getInt("hu_completion_boot",-2)==boot;
        if(hu)prefs.edit().putInt("hu_completion_boot",boot).apply();
        return paired;
    }
    static void clearBootPair(Context c){
        c.getSharedPreferences(STORE,0).edit().remove("hu_completion_boot").apply();
    }
    static boolean interactive(Context c){return c.getSystemService(PowerManager.class).isInteractive();}

    private static final String WAIT_WAKE="waiting_for_hu_wake";
    static void coldBoot(Context app){
        app.getSharedPreferences(PlaySettings.PREFERENCES,MODE_PRIVATE).edit().remove(WAIT_WAKE).apply();
    }
    private final Handler wakeTimer=new Handler(Looper.getMainLooper());
    private final Runnable screenWake=()->{
        if(startupPreferences.getBoolean(WAIT_WAKE,false))
            this.wakeReceiver.onReceive(this,new Intent(BootReceiver.ACTION_BOOT_HU));
    };
    private final BroadcastReceiver wakeReceiver=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent intent) {
            String action=intent.getAction();
            wakeTimer.removeCallbacks(screenWake);
            if(Intent.ACTION_SCREEN_ON.equals(action)){
                BootReceiver.screenOn(LocalWifiService.this);
                if(startupPreferences.getBoolean(WAIT_WAKE,false))wakeTimer.postDelayed(screenWake,1500);
            } else if(SHUTDOWN_HU.equals(action)) {
                startupPreferences.edit().putBoolean(WAIT_WAKE,true).apply();
                BootReceiver.powerOff();
                pending(LocalWifiService.this,-1);
                clearBootPair(LocalWifiService.this);
                bootNote(LocalWifiService.this,"ГУ выключено, следующего сигнала включения пока нет");
            } else if(BootReceiver.ACTION_BOOT_HU.equals(action)) {
                startupPreferences.edit().remove(WAIT_WAKE).apply();
                VoiceHints.attach(LocalWifiService.this);
                if(PlaySettings.boot(LocalWifiService.this) || InternetSession.active(LocalWifiService.this))
                    new BootReceiver().onReceive(LocalWifiService.this,intent);
                else if(ProfileDsp.manual(LocalWifiService.this)!=0)
                    BluetoothEqService.sync(LocalWifiService.this,false,BluetoothEqService.WAKE);
            }
        }
    };
    private final SharedPreferences.OnSharedPreferenceChangeListener startupListener=(prefs,key)->{
        if(WAIT_WAKE.equals(key) && !prefs.contains(WAIT_WAKE))wakeTimer.removeCallbacks(screenWake);
        if("boot".equals(key) && !PlaySettings.boot(this)) {
            BootReceiver.cancelOpening();
            pending(this,-1);
            bootNote(this,"Автооткрытие выключено");
            if(!isBusy())stopIdle(0);
        }
    };

    private static boolean needsWake(Context c){
        return PlaySettings.boot(c) || InternetSession.active(c) || ProfileDsp.manual(c)!=0
                || VoiceHints.present(c);
    }
    static void watch(Context context) {
        if(needsWake(context)==watching)return;
        try {context.startForegroundService(new Intent(context,LocalWifiService.class).putExtra("watch",true));}
        catch(RuntimeException denied) {
            bootNote(context,"Android не запустил ожидание включения ГУ ("+denied.getClass().getSimpleName()+")");
            android.util.Log.w("Purragan","startup service "+denied.getClass().getSimpleName());
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        startupPreferences=getSharedPreferences(PlaySettings.PREFERENCES,MODE_PRIVATE);
        startupPreferences.registerOnSharedPreferenceChangeListener(startupListener);
        IntentFilter filter=new IntentFilter(BootReceiver.ACTION_BOOT_HU);
        filter.addAction(SHUTDOWN_HU);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        // The OEM sends these only to registered receivers, from system_server.
        registerReceiver(wakeReceiver,filter,android.Manifest.permission.REBOOT,null);
    }

    private void foreground(String status) {
        startForeground(61,new Notification.Builder(this,"wifi_prepare")
                .setSmallIcon(getApplicationInfo().icon).setContentTitle("Purragan")
                .setContentText(status).build());
    }

    private void showWatch() {
        foreground(InternetSession.active(this)?"Интернет через iPhone · CarPlay приостановлен":
                PlaySettings.boot(this)?"Автооткрытие CarPlay включено":
                ProfileDsp.manual(this)!=0?"Восстановление звука Sony":"Ожидание включения ГУ");
    }

    private void stopIdle(int id) {
        watching=needsWake(this);
        if(watching)showWatch();
        else {
            stopForeground(true);
            if(id==0)stopSelf();else stopSelf(id);
        }
    }

    @Override public void onDestroy() {
        internetGeneration++;
        internetSwitching=false;
        watching=false;
        wakeTimer.removeCallbacks(screenWake);
        unregisterReceiver(wakeReceiver);
        startupPreferences.unregisterOnSharedPreferenceChangeListener(startupListener);
        super.onDestroy();
    }

    private int targetBand=1;
    private boolean checking;
    private static volatile boolean queued;
    private static volatile int queuedPhase;
    private String checkedResult;
    // Only the matching wake can publish diagnostics or request a follow-up.
    private static volatile long pendingPower=-1;
    private long requestPower=-1;


    static void bootNote(Context c,String message) {
        int count=Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
        c.getSharedPreferences(STORE,0).edit().putInt("startup_count",count)
                .putString("startup_status",message).apply();
    }

    static String bootStatus(Context c) {
        android.content.SharedPreferences prefs=c.getSharedPreferences(STORE,0);
        int count=Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
        return count==prefs.getInt("startup_count",-2)?prefs.getString("startup_status","Нет данных"):
                "Для этой загрузки нет отметки о запуске";
    }
    private static volatile boolean trialBusy;
    static boolean isBusy() {return running || queued || internetSwitching || trialBusy;}
    static synchronized boolean trial(Runnable work){
        if(isBusy())return false;
        trialBusy=true;
        networkWorker.execute(()->{
            try{work.run();}
            finally{trialBusy=false;}
        });
        return true;
    }

    static void check(Context context) {check(context,false);}
    static void refreshState(Context context) {check(context,true);}

    private static void check(Context context,boolean force) {
        if(isBusy() || InternetSession.active(context) || PlaySettings.phoneHotspotTest(context))return;
        int band=PlaySettings.localWifi(context)?1:0;
        if(!force && phase(context)==NetworkUi.ERROR && checkedBand(context)==band)return;
        invalidate(context,"Параметры точки ещё не проверены");
        if(!MainActivity.hotspot() || !new ShellPassword(context).saved())return;
        enqueue(context,new Intent(context,LocalWifiService.class).putExtra("check",true)
                .putExtra("band",PlaySettings.localWifi(context)?1:0));
    }

    private static synchronized void enqueue(Context context,Intent request) {
        if(InternetSession.active(context))return;
        if(isBusy())return;
        queuedPhase=request.getBooleanExtra("check",false)?NetworkUi.CHECKING:NetworkUi.APPLYING;
        queued=true;
        try {context.startForegroundService(request);}
        catch(RuntimeException denied) {queued=false;throw denied;}
    }

    static void invalidate(Context context,String message) {
        int boot=Settings.Global.getInt(context.getContentResolver(),"boot_count",-1);
        context.getSharedPreferences(STORE,0).edit().putInt("phase",NetworkUi.UNKNOWN)
                .putInt("boot",boot).putString("status",message).apply();
    }

    static void observe(Context context,boolean ap,boolean busy) {
        if(!busy && !ap && phase(context)==NetworkUi.READY)
            invalidate(context,"Точка остановлена. Нажмите «Применить» для запуска");
    }

    static int phase(Context context) {
        if(queued)return queuedPhase;
        android.content.SharedPreferences prefs=context.getSharedPreferences(STORE,0);
        int boot=Settings.Global.getInt(context.getContentResolver(),"boot_count",-1);
        if(boot!=prefs.getInt("boot",-2))return NetworkUi.UNKNOWN;
        int phase=prefs.getInt("phase",NetworkUi.UNKNOWN);
        if(!isBusy() && (phase==NetworkUi.APPLYING || phase==NetworkUi.CHECKING))return NetworkUi.UNKNOWN;
        return phase;
    }

    static int checkedBand(Context context) {
        return context.getSharedPreferences(STORE,0).getInt("band",-1);
    }
    static volatile ShellLogin pending;
    static void prepare(Context context) {
        enqueue(context,new Intent(context,LocalWifiService.class).putExtra("manual",true));
    }

    static void prepare(Context context,int band) {
        enqueue(context,new Intent(context,LocalWifiService.class)
                .putExtra("manual",true).putExtra("band",band));
    }

    private byte[] requestPassword(ShellPassword password) {
        if(password.saved()) return password.read();
        ShellLogin login=new ShellLogin();
        pending=login;
        try {
            save("Введите пароль ADB shell");
            byte[] line=login.await();
            if(line!=null) password.stage(line);
            return line;
        } catch(InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return null;
        } finally { pending=null; }
    }

    private boolean ready() {
        if(requestPower>=0 && requestPower!=BootReceiver.currentPower())return false;
        if(InternetSession.active(this))return false;
        if((PlaySettings.localWifi(this)?1:0)!=targetBand || PlaySettings.phoneHotspotTest(this)) {
            fail("Режим подключения изменён. Подготовка отменена");
            return false;
        }
        String wired=Settings.Global.getString(getContentResolver(),"carplay_connect_status");
        if(!checking && wired!=null && !"invalid".equals(wired)) {
            fail("Активен проводной CarPlay");
            return false;
        }
        if(!checking && !Settings.System.canWrite(this)) {
            fail("Разрешите Purragan изменение системных настроек");
            return false;
        }
        return true;
    }
    static final String STORE="local_wifi_result";

    static void start(Context context) {
        enqueue(context,new Intent(context,LocalWifiService.class));
    }

    static synchronized void boot(Context context) {
        if(InternetSession.active(context))return;
        pendingPower=BootReceiver.currentPower();
        if(isBusy() || pendingPower<0)return;
        try {enqueue(context,new Intent(context,LocalWifiService.class).putExtra("boot",true));}
        catch(RuntimeException denied){pendingPower=-1;throw denied;}
    }

    static String last(Context context) {
        android.content.SharedPreferences prefs=context.getSharedPreferences(STORE,0);
        int boot=Settings.Global.getInt(context.getContentResolver(),"boot_count",-1);
        return boot==prefs.getInt("boot",-1)?prefs.getString("status","Ожидает проверки"):"Ожидает проверки";
    }

    static boolean prepared(Context context) {
        android.content.SharedPreferences prefs=context.getSharedPreferences(STORE,0);
        return prefs.getBoolean("prepared",false) || prefs.contains("network_name");
    }

    private void save(String value) {record(checking?NetworkUi.CHECKING:NetworkUi.APPLYING,value);}
    private void fail(String value) {record(checking?NetworkUi.UNKNOWN:NetworkUi.ERROR,value);}
    private void success(String value) {
        if(!prepared(this)) getSharedPreferences(STORE,0).edit().putBoolean("prepared",true).apply();
        record(NetworkUi.READY,value);
    }
    private void record(int phase,String value) {
        int boot=Settings.Global.getInt(getContentResolver(),"boot_count",-1);
        getSharedPreferences(STORE,0).edit().putString("status",value).putInt("boot",boot)
                .putInt("phase",phase).putInt("band",targetBand).apply();
    }

    private void verify() throws Exception {
        if(!ready())return;
        save("Проверяем состояние точки");
        String result=AdbProbe.applyRegion(script(true),new ShellPassword(this)::read,this::ready);
        if(checking)checkedResult=result;
        if("CHECK_READY".equals(result) && MainActivity.hotspot())
            success(targetBand==1?"Точка работает. Профиль 5 ГГц, RU":"Точка работает. Профиль 2,4 ГГц");
        else if("CHECK_READY".equals(result))fail("Профиль подтверждён, но адрес точки не появился");
        else if("CHECK_OFF".equals(result))fail("Android не подтвердил включение точки");
        else if("CHECK_MISMATCH".equals(result))fail("Точка включена, но диапазон или регион не совпадает с выбранным режимом");
        else fail("Не удалось проверить точку. "+result);
    }

    private String script(boolean check) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(InputStream in=getAssets().open("nyanregion.dex")) {
            byte[] buf=new byte[4096];
            for(int count;(count=in.read(buf))!=-1;) bytes.write(buf,0,count);
        }
        String encoded=Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP);
        StringBuilder text=new StringBuilder("NYAN_RESULT=$(\numask 077; NYAN_STAGE=$(mktemp -d /data/local/tmp/nyanwifi.XXXXXX) || exit\n");
        text.append("trap 'rm -f \"$NYAN_STAGE/code.b64\" \"$NYAN_STAGE/code.dex\"; rmdir \"$NYAN_STAGE\"' EXIT\n");
        for(int i=0;i<encoded.length();i+=120)
            text.append("printf '%s' '").append(encoded.substring(i,Math.min(encoded.length(),i+120)))
                .append("' >> \"$NYAN_STAGE/code.b64\"\n");
        text.append("base64 -d \"$NYAN_STAGE/code.b64\" > \"$NYAN_STAGE/code.dex\" && chmod 711 \"$NYAN_STAGE\" && chmod 644 \"$NYAN_STAGE/code.dex\" && CLASSPATH=\"$NYAN_STAGE/code.dex\" /system/xbin/su 1000 app_process /system/bin NyanWifiRegion "+targetBand+(check?" check":"")+"\n)\nprintf '\\n%s\\n' \"$NYAN_RESULT\"\nexit\n");
        return text.toString();
    }

    @Override public int onStartCommand(Intent intent,int flags,int id) {
        NotificationManager notifications=getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel("wifi_prepare","Подготовка Wi-Fi",
                NotificationManager.IMPORTANCE_LOW));
        watching=needsWake(this);
        boolean network=intent!=null && intent.hasExtra(dev.univ.nyanui.NyanHome.INTERNET_ACTION);
        boolean watch=intent==null || (!network && intent.getBooleanExtra("watch",false));
        if(watch && watching)showWatch();
        else foreground("Подготовка точки Wi-Fi");
        if(trialBusy && !watch){stopIdle(id);return START_STICKY;}
        if(network) {
            internet(intent,id);
            if(InternetSession.active(this))WifiTrial.release(startupPreferences);
            return START_STICKY;
        }
        if(watch) {
            if(intent==null){
                VoiceHints.attach(this);
                if(getSystemService(PowerManager.class).isInteractive())
                    wakeReceiver.onReceive(this,new Intent(Intent.ACTION_SCREEN_ON));
            }
            if(!watching && !isBusy())stopIdle(id);
            return watching?START_STICKY:START_NOT_STICKY;
        }
        queued=false;
        if(InternetSession.active(this)){stopIdle(id);return START_STICKY;}
        if(running) return watching?START_STICKY:START_NOT_STICKY;
        if(intent.getBooleanExtra("recover",false) && PlaySettings.phoneHotspotTest(this)) {
            stopIdle(id);
            return watching?START_STICKY:START_NOT_STICKY;
        }
        targetBand=intent.getBooleanExtra("recover",false)?(PlaySettings.localWifi(this)?1:0):intent.getIntExtra("band",1);
        checkedResult=null;
        checking=intent!=null && intent.getBooleanExtra("check",false);
        boolean manual=intent!=null && intent.getBooleanExtra("manual",false);
        requestPower=intent.getBooleanExtra("boot",false)?pendingPower:-1;
        if(intent.getBooleanExtra("boot",false) && (requestPower<0 || requestPower!=BootReceiver.currentPower())){
            pendingPower=-1;
            stopIdle(id);
            return watching?START_STICKY:START_NOT_STICKY;
        }
        running=true;
        save(checking?"Проверяем состояние точки":"Подготавливаем точку");
        networkWorker.execute(()->{
            try {
                if(!ready()) return;
                if(checking) {verify();return;}
                save("Подключаемся к локальному ADB");
                ShellPassword password=new ShellPassword(this);
                String command=script(false);
                String result=Startup.connect(requestPower>=0,()->AdbProbe.applyRegion(command,
                        manual || password.saved()?()->requestPassword(password):null,this::ready),
                        ()->{
                            save("Ждём запуска локального ADB");
                            Thread.sleep(1000);
                            return ready();
                        });
                if(result==null)return;
                if(!result.startsWith("RU_OK") && !result.startsWith("24_OK")) {
                    if(password.unavailable) fail("Пароль недоступен. Выберите «Забыть» и введите его заново");
                    else if(password.saved() && result.equals(AdbProbe.LOGIN_FAILED)) {
                        password.forget();
                        fail(result);
                    } else fail(result);
                    return;
                }
                password.confirm();
                if(result.equals("RU_OK_ACTIVE") || result.equals("24_OK_ACTIVE")) {
                    for(int wait=0;wait<30 && !MainActivity.hotspot();wait++) {
                        if(!ready())return;
                        Thread.sleep(500);
                    }
                    if(!MainActivity.hotspot()) {fail("Профиль подтверждён, но адрес точки не появился");return;}
                    success(targetBand==1?"RU и профиль 5 ГГц подтверждены. Точка уже работает":"Профиль 2,4 ГГц подтверждён. Точка уже работает");
                    return;
                }
                String prefix=(result.equals("RU_OK_ROOT")?"root (UID 0) · ":result.equals("RU_OK_SHELL")?"shell (UID 2000) · ":result.equals("RU_OK_SYSTEM")?"system (UID 1000) · ":"")
                    +(targetBand==1?"RU подтверждён. ":"Профиль 2,4 ГГц подтверждён. ")+(password.unavailable?"Пароль не сохранён. ":"");
                save(prefix+"Запускаем точку");
                Handler main=new Handler(Looper.getMainLooper());
                java.util.concurrent.CountDownLatch complete=new java.util.concurrent.CountDownLatch(1);
                main.post(()->{
                    if(complete.getCount()==0)return;
                    try {
                        if(!ready()) { complete.countDown(); return; }
                        TetherRequest.start(this,main,()->{
                            if(complete.getCount()==0) return;
                            fail(prefix+"Android отклонил запуск точки");
                            complete.countDown();
                        });
                        long deadline=SystemClock.elapsedRealtime()+15000;
                        main.post(new Runnable() {
                            public void run() {
                                if(complete.getCount()==0)return;
                                if(!ready()){complete.countDown();return;}
                                if(MainActivity.hotspot()) {complete.countDown();return;}
                                if(SystemClock.elapsedRealtime()>=deadline) {
                                    fail(prefix+"Адрес точки не появился");
                                    complete.countDown();
                                } else main.postDelayed(this,500);
                            }
                        });
                    } catch(RuntimeException | LinkageError denied) {
                        fail(prefix+"Служба точки недоступна");
                        complete.countDown();
                    }
                });
                if(!complete.await(20,java.util.concurrent.TimeUnit.SECONDS)) {
                    complete.countDown();
                    fail("Android не завершил запуск точки за отведённое время");
                    return;
                }
                if(ready() && phase(this)!=NetworkUi.ERROR) {
                    if(MainActivity.hotspot())verify();
                    else fail("Точка не получила адрес");
                }
            } catch(InterruptedException stopped) {
                Thread.currentThread().interrupt();
                fail("Подготовка прервана");
            } catch(Exception error) { fail("Подготовка не завершена ("+error.getClass().getSimpleName()+")"); }
            finally { new Handler(Looper.getMainLooper()).post(()->finishRequest(id)); }
        });
        return watching?START_STICKY:START_NOT_STICKY;
    }

    private void finishRequest(int id) {
        if(InternetSession.active(this)) {
            pendingPower=-1;
            running=false;
            stopIdle(id);
            return;
        }
        long power=pendingPower;
        boolean startup=power>=0 && power==BootReceiver.currentPower();
        boolean restart=startup && ((requestPower>=0 && power!=requestPower)
                || (checking && Startup.needsPreparation(checkedResult,MainActivity.hotspot())));
        pendingPower=-1;
        running=false;
        if(restart) {
            try {boot(this);}
            catch(RuntimeException denied) {
                BootReceiver.networkFinished(this,power,"Android не запустил повторную подготовку Wi-Fi");
                stopIdle(id);
            }
            return;
        }
        if(startup) {
            boolean ok=phase(this)==NetworkUi.READY && MainActivity.hotspot();
            String wifi=ok?"Точка готова":phase(this)==NetworkUi.READY?"Точка отключилась":last(this);
            BootReceiver.networkFinished(this,power,wifi);
        }
        stopIdle(id);
    }

    private void internet(Intent request,int id) {
        String action=request.getStringExtra(dev.univ.nyanui.NyanHome.INTERNET_ACTION);
        if(!"enter".equals(action) && !"exit".equals(action)){stopIdle(id);return;}
        boolean enter="enter".equals(action);
        if(enter && !ReceiverInstaller.installed(this)) {
            InternetSession.status(this,"Сначала обновите встроенный приёмник Purragan");
            stopIdle(id);return;
        }
        if(!enter && !InternetSession.active(this)){stopIdle(id);return;}
        boolean open=request.getBooleanExtra(dev.univ.nyanui.NyanHome.INTERNET_RETURN,true);
        if(enter && !InternetSession.active(this,true)) {
            InternetSession.status(this,"Не удалось сохранить режим интернета. Подключение CarPlay сохранено.");
            stopIdle(id);return;
        }
        if(!enter)InternetSession.ready(this,false);
        long power=BootReceiver.currentPower();
        long generation=++internetGeneration;
        internetSwitching=true;
        InternetSession.status(this,enter?"Приостанавливаем CarPlay…":"Возвращаем обычное подключение…");
        // The authoritative hold is already set. All earlier AP work drains
        // before this task; later AP work and delayed callbacks check the hold.
        networkWorker.execute(()->{
            boolean ok=false;
            String failure="Не удалось остановить CarPlay. Повторите подключение.";
            try {
                if(generation!=internetGeneration)return;
                String stopped=DeviceShell.run(this,
                        "/system/bin/am force-stop dev.fio.livi >/dev/null 2>&1 && printf 'NYAN_INTERNET OK\\n'",
                        "NYAN_INTERNET",20,()->generation==internetGeneration);
                if(!"OK".equals(stopped)){android.util.Log.w("Purragan","Internet receiver stop "+stopped);throw new IllegalStateException();}
                if(generation!=internetGeneration)return;
                android.net.wifi.WifiManager wifi=getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
                if(wifi==null)throw new IllegalStateException();
                if(enter) {
                    failure="Не удалось выключить точку ГУ. Повторите подключение или вернитесь в CarPlay.";
                    getSystemService(android.net.ConnectivityManager.class).stopTethering(0);
                    for(int i=0;i<60 && MainActivity.hotspot() && generation==internetGeneration;i++)Thread.sleep(250);
                    if(generation!=internetGeneration)return;
                    if(MainActivity.hotspot())throw new IllegalStateException();
                    failure="Не удалось включить Wi-Fi для интернета. Повторите подключение.";
                    if(!wifi.isWifiEnabled() && !wifi.setWifiEnabled(true))throw new IllegalStateException();
                    for(int i=0;i<40 && !wifi.isWifiEnabled() && generation==internetGeneration;i++)Thread.sleep(250);
                    if(!wifi.isWifiEnabled())throw new IllegalStateException();
                } else {
                    failure="Не удалось отключиться от iPhone. Повторите возврат в CarPlay.";
                    if(wifi.isWifiEnabled() && !wifi.setWifiEnabled(false))throw new IllegalStateException();
                    for(int i=0;i<40 && wifi.isWifiEnabled() && generation==internetGeneration;i++)Thread.sleep(250);
                    if(wifi.isWifiEnabled())throw new IllegalStateException();
                }
                ok=true;
            } catch(InterruptedException stopped){Thread.currentThread().interrupt();}
            catch(Exception | LinkageError unavailable){android.util.Log.w("Purragan","Internet transition "+unavailable.getClass().getSimpleName());}
            finally {
                boolean success=ok;
                String error=failure;
                new Handler(Looper.getMainLooper()).post(()->{
                    if(generation!=internetGeneration)return;
                    internetSwitching=false;
                    try {
                    if(success) {
                        if(enter) {
                            if(!InternetSession.ready(this,true))throw new IllegalStateException();
                            InternetSession.status(this,"CarPlay приостановлен. Подключите точку iPhone.");
                            InternetSession.open(this);
                        } else {
                            if(!InternetSession.active(this,false))throw new IllegalStateException();
                            if(open)startActivity(new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                            else BootReceiver.returnFromInternet(this,power);
                        }
                    } else {
                        InternetSession.status(this,error);
                        if(!enter && !open && power>=0 && power==BootReceiver.currentPower())bootNote(this,error);
                        if(open)startActivity(new Intent(this,PlaySettings.class).putExtra(dev.univ.nyanui.NyanHome.INTERNET_ONLY,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
                    }
                    } catch(RuntimeException unavailable) {
                        InternetSession.status(this,"Не удалось открыть экран подключения. Откройте настройки Purragan.");
                    } finally {stopIdle(id);}
                });
            }
        });
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
