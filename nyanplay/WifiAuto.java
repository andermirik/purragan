package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiConfiguration;
import android.os.Handler;
import android.os.Looper;

// Main-thread session lifetime. All radio work stays on LocalWifiService's queue.
final class WifiAuto {
    static final String FLAG="iphone_wifi_auto";
    private static WifiAuto current;
    private static volatile String status="Автоподключение выключено.";
    static String message(){return status;}
    private final Context app;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable tick=this::tick;
    private volatile long generation;
    private boolean session,attempted,stopped,working,closed,cleanup,cleanupFailed;
    private String owner;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener=(p,key)->{
        if(FLAG.equals(key) || WifiTrial.FLAG.equals(key) || WifiTrial.TARGET_ID.equals(key)
                || WifiTrial.TARGET_SSID.equals(key))changed();
    };

    WifiAuto(Context context){
        app=context.getApplicationContext();
        prefs=app.getSharedPreferences(PlaySettings.PREFERENCES,0);
        if(new WifiTrial(app).owned() && prefs.getBoolean("trial_automatic",false)){
            owner=prefs.getString("trial_owner",null);
            cleanup=owner!=null;
        }
        current=this;
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }
    private boolean enabled(){return prefs.getBoolean(FLAG,false) && prefs.getBoolean(WifiTrial.FLAG,false);}
    private boolean valid(long expected){return !closed && generation==expected && enabled();}
    private void changed(){
        generation++;
        attempted=stopped;
        cleanup=true;
        cleanupFailed=false;
        if(!prefs.getBoolean(WifiTrial.FLAG,false) && owner==null)
            owner=new WifiTrial(app).ownedTokenForStop();
        main.removeCallbacks(tick);
        if(stopped)status="Автоподключение остановлено до следующей сессии CarPlay.";
        else if(!enabled())status="Автоподключение выключено.";
        else status=session?"CarPlay подключён. Ожидаем точку iPhone…":
                "Автоподключение включено. Ожидаем CarPlay.";
        main.postDelayed(tick,2000);
    }
    void session(boolean active){
        if(session==active)return;
        session=active;
        if(active)stopped=false;
        generation++;
        attempted=false;
        cleanup=true;
        cleanupFailed=false;
        main.removeCallbacks(tick);
        if(active && enabled())status="CarPlay подключён. Ожидаем точку iPhone…";
        if(active)main.postDelayed(tick,2000);else tick();
    }
    static void stop(Context context){
        WifiTrial.cancel();
        WifiAuto controller=current;
        boolean temporary=controller==null;
        if(temporary)controller=new WifiAuto(context);
        controller.generation++;
        controller.attempted=true;
        controller.stopped=true;
        controller.cleanup=true;
        controller.cleanupFailed=false;
        if(controller.owner==null)controller.owner=new WifiTrial(controller.app).ownedTokenForStop();
        controller.main.removeCallbacks(controller.tick);
        status="Автоподключение остановлено до следующей сессии CarPlay.";
        controller.tick();
        // A settings page normally holds PhoneWindowService. No listener leak
        // if Android released that binding just before the button was pressed.
        if(temporary)controller.close();
    }
    private void later(){main.removeCallbacks(tick);main.postDelayed(tick,500);}
    private void tick(){
        if(working)return;
        if(cleanupFailed)return;
        if(cleanup){
            if(owner!=null){
                String previous=owner;
                long cleanupGeneration=generation;
                working=true;
                if(!LocalWifiService.trial(()->{
                    boolean released=false;
                    try{
                        WifiTrial trial=new WifiTrial(app);
                        released=trial.stopOwned("Подключение завершено.",previous);
                    }finally{
                        boolean done=released;
                        main.post(()->{
                            working=false;
                            if(done){if(previous.equals(owner))owner=null;}
                            else {
                                cleanup=true;
                                cleanupFailed=generation==cleanupGeneration;
                                if(cleanupFailed)status="Отключение Wi-Fi не подтверждено. Нажмите «Завершить тест» для повтора.";
                            }
                            tick();
                        });
                    }
                })){working=false;later();return;}
                cleanup=false;
                return;
            }
            cleanup=false;
        }
        if(closed || !session || !enabled() || attempted)return;
        if(LocalWifiService.isBusy()){later();return;}
        WifiTrial trial=new WifiTrial(app);
        WifiConfiguration target;
        try{target=trial.selected();}
        catch(RuntimeException denied){target=null;}
        if(target==null){attempted=true;status="Выберите сохранённую сеть iPhone для автоподключения.";return;}
        long expected=generation;
        WifiConfiguration selected=target;
        working=true;
        if(!LocalWifiService.trial(()->{
            try{trial.connectAutomatic(selected,()->valid(expected));}
            finally{
                String started=trial.owner();
                main.post(()->{
                    owner=started;
                    working=false;
                    if(valid(expected))status="Автоматическая попытка завершена. "+WifiTrial.message();
                    tick();
                });
            }
        })){working=false;later();return;}
        attempted=true;
        status="Подключаем сохранённую сеть iPhone…";
    }
    void close(){
        closed=true;
        generation++;
        session=false;
        cleanup=true;
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        main.removeCallbacks(tick);
        if(current==this)current=null;
        tick();
    }
}
