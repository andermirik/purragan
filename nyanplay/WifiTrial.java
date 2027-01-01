package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.*;
import android.os.SystemClock;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

// All radio operations run on LocalWifiService's queue, independent of the settings Activity.
final class WifiTrial {
    static final String FLAG="iphone_ap_sta";
    private static volatile String status="Проверка HAL только читает возможности Wi-Fi.";
    private static volatile String report="";
    static String message(){return report.isEmpty()?status:report+"\n"+status;}

    private final Context app;
    private final WifiManager wifi;
    private final SharedPreferences prefs;
    private final int boot;

    WifiTrial(Context context){
        app=context.getApplicationContext();
        wifi=app.getSystemService(WifiManager.class);
        prefs=app.getSharedPreferences(PlaySettings.PREFERENCES,0);
        boot=Settings.Global.getInt(app.getContentResolver(),"boot_count",-1);
    }
    boolean enabled(){return prefs.getBoolean(FLAG,false);}
    boolean owned(){return boot>=0 && prefs.getInt("trial_boot",-1)==boot && prefs.getInt("trial_id",-1)>=0;}
    static void release(SharedPreferences prefs){
        if(prefs.contains("trial_id"))prefs.edit().remove("trial_boot").remove("trial_id").apply();
    }
    private void clear(){release(prefs);}

    List<WifiConfiguration> profiles(){
        List<WifiConfiguration> result=new ArrayList<>();
        List<WifiConfiguration> saved=wifi.getConfiguredNetworks();
        if(saved!=null)for(WifiConfiguration c:saved){
            if(c.networkId>=0 && c.SSID!=null && c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_PSK))
                result.add(c);
        }
        return result;
    }
    private boolean matches(WifiConfiguration target){
        for(WifiConfiguration c:profiles())
            if(c.networkId==target.networkId && c.SSID.equals(target.SSID))return true;
        return false;
    }

    private JSONObject execute(String action)throws Exception {
        long expires=SystemClock.elapsedRealtime()+10000;
        String command="if [ \"$(id -u)\" != 0 ]; then echo NYAN_HAL ROOT_REQUIRED; else CLASSPATH="
                +DeviceShell.quote(app.getApplicationInfo().sourceDir+":/system/framework/wifi-service.jar")
                +" /system/xbin/su 1000 /system/bin/app_process /system/bin dev.univ.nyanplay.WifiHalRunner "
                +action+" "+expires+" "+prefs.getInt("trial_id",-1)+"; fi";
        String frame=DeviceShell.readData(app,command,"NYAN_HAL",12,
                ()->!"start".equals(action) || (enabled() && !InternetSession.active(app) && MainActivity.hotspot()));
        if(!frame.startsWith("{"))throw new IllegalStateException();
        JSONObject out=new JSONObject(frame);
        if(out.has("mode")){
            String pair=out.getBoolean("current")?"доступно":out.getBoolean("pair")?"мешают занятые интерфейсы":
                    out.getBoolean("available")?"только в другом режиме":"не заявлено";
            report="HAL · чип "+out.getInt("chip")+" · режим "+out.getInt("mode")+" · AP + STA "+pair+
                    "\nAP "+out.getInt("ap")+" · STA "+out.getInt("sta")+" · P2P "+out.getInt("p2p")+" · NAN "+out.getInt("nan");
        }
        return out;
    }
    private static String error(JSONObject out){
        switch(out.optString("error")){
            case "OCCUPIED":return "STA занята. Фоновое сканирование не подтверждено.";
            case "STATE":return "Состояние Wi-Fi изменилось. Повторите проверку.";
            case "EXPIRED":return "Команда устарела. Повторите попытку.";
            case "HAL":return "Нет ответа Wi-Fi HAL · "+out.optString("reason");
            default:return "Android не разрешил переключить Wi-Fi.";
        }
    }

    void inspect(){
        report="";
        status="Читаем режимы Wi-Fi…";
        try {
            JSONObject out=execute("inspect");
            status=out.has("error")?error(out):apStatus();
        } catch(Exception failure){status="HAL недоступен. Проверьте локальный ADB и доступ к оболочке.";}
    }

    private String apStatus(){
        return MainActivity.hotspot()?"Точка ГУ активна. Проверьте изображение CarPlay.":"Точка ГУ неактивна. Проверьте «Сеть CarPlay».";
    }
    private boolean connected(int target){
        WifiInfo info=wifi.getConnectionInfo();
        return info!=null && info.getNetworkId()==target && info.getIpAddress()!=0
                && info.getSupplicantState()==SupplicantState.COMPLETED;
    }
    private boolean validated(){
        ConnectivityManager cm=app.getSystemService(ConnectivityManager.class);
        for(Network network:cm.getAllNetworks()){
            NetworkCapabilities c=cm.getNetworkCapabilities(network);
            if(c!=null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return true;
        }
        return false;
    }
    private boolean await(int state){
        for(int i=0;i<32;i++){
            if(wifi.getWifiState()==state)return true;
            SystemClock.sleep(250);
        }
        return wifi.getWifiState()==state;
    }

    void connect(WifiConfiguration target){
        boolean rollback=false;
        report="";
        status="Проверяем точку ГУ и режим HAL…";
        try {
            if(!enabled() || InternetSession.active(app) || !MainActivity.hotspot()){
                status="Сначала запустите CarPlay через точку ГУ и включите эксперимент.";return;
            }
            if(wifi.getWifiState()!=WifiManager.WIFI_STATE_DISABLED){
                status="Клиент Wi-Fi уже включён или переключается. Сеть не меняли.";return;
            }
            if(!matches(target)){status="Сохранённая сеть изменилась. Выберите её заново.";return;}
            if(boot<0 || !prefs.edit().putInt("trial_boot",boot).putInt("trial_id",target.networkId).commit()){
                clear();status="Не удалось сохранить состояние для отключения Wi-Fi.";return;
            }
            rollback=true;
            JSONObject out;
            long deadline=SystemClock.elapsedRealtime()+12000;
            try {out=execute("start");}
            catch(Exception uncertain){out=null;}
            if(out==null || "DISPATCH".equals(out.optString("error"))){
                status="Нет подтверждения включения. Проверяем состояние Wi-Fi…";
                while(wifi.getWifiState()==WifiManager.WIFI_STATE_DISABLED && SystemClock.elapsedRealtime()<deadline)
                    SystemClock.sleep(250);
                status="Не получен ответ на включение Wi-Fi.";
                if(wifi.getWifiState()==WifiManager.WIFI_STATE_DISABLED){
                    rollback=false;
                    status+=" Проверьте состояние кнопкой «Завершить тест».";
                }
                return;
            }
            if(!out.optBoolean("accepted")){
                rollback=false;
                clear();
                status=out.has("error")?error(out):out.has("accepted")?"Android отклонил включение Wi-Fi.":
                        "HAL не подтвердил свободную STA рядом с ap0. Сеть не меняли.";
                return;
            }
            status="Ждём включения клиента Wi-Fi…";
            if(!await(WifiManager.WIFI_STATE_ENABLED)){status="Клиент Wi-Fi не включился.";return;}
            if(!enabled() || InternetSession.active(app) || !MainActivity.hotspot() || !matches(target)){
                status="Условия подключения изменились.";return;
            }
            if(!wifi.enableNetwork(target.networkId,true)){status="Android отклонил выбор сети.";return;}
            status="Ждём подключения к выбранной сети и получения IP…";
            boolean ip=false;
            for(int i=0;i<60;i++){
                SystemClock.sleep(500);
                if(!enabled() || InternetSession.active(app) || !MainActivity.hotspot()){
                    status="Проверка остановлена. Проверьте точку ГУ.";return;
                }
                ip=connected(target.networkId);
                if(ip){
                    status="iPhone подключён, IP получен. Проверяем интернет…";
                    if(validated())break;
                }
            }
            if(!ip || !matches(target) || !connected(target.networkId) || !MainActivity.hotspot()){status="Нет IP выбранной сети. Проверьте раздачу и пароль iPhone.";return;}
            status="Сеть подключена · IP получен · "+(validated()?"Android подтвердил интернет.":"интернет не подтверждён.")+" "+apStatus();
            rollback=false;
        } catch(Exception failure){status="Не удалось подключиться. Проверьте доступ ADB и Wi-Fi.";}
        finally {if(rollback)stop(status);}
    }
    void stop(String reason){
        if(!owned())return;
        try {
            WifiInfo info=wifi.getConnectionInfo();
            if(InternetSession.active(app) || (info!=null && info.getNetworkId()>=0 && info.getNetworkId()!=prefs.getInt("trial_id",-1))){
                clear();status=reason+" Выбрана другая сеть. Wi-Fi оставлен включённым.";return;
            }
            if(wifi.getWifiState()!=WifiManager.WIFI_STATE_DISABLED){
                JSONObject out=execute("stop");
                if("CHANGED".equals(out.optString("error"))){
                    status=reason+" Сеть изменилась или недоступна. Wi-Fi оставлен включённым.";
                    return;
                }
            }
            if(await(WifiManager.WIFI_STATE_DISABLED)){
                clear();status=reason+" Клиент Wi-Fi выключен. "+apStatus();return;
            }
        } catch(Exception failure){
            android.util.Log.w("Purragan","Wi-Fi trial stop "+failure.getClass().getSimpleName());
        }
        status=reason+" Отключение Wi-Fi не подтверждено. Повторите завершение.";
    }
}
