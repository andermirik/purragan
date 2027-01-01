package dev.univ.nyanplay;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ResultReceiver;
import android.os.SystemClock;
import dev.univ.nyanui.NyanHome;
import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

// UI state survives reopening settings. No phone network data is stored.
final class WifiChecks {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static ResultReceiver waiting;
    static String phone="iAP2 запрашивает сведения о сети. На iPhone может появиться запрос разрешения.";
    static String github="HTTPS через текущую сеть Wi-Fi ГУ.";
    static boolean checking;
    static boolean waiting(){return waiting!=null;}

    private static void send(Context app,Intent intent){
        app.sendBroadcast(intent.setPackage(ReceiverInstaller.PACKAGE),"dev.fio.livi.NYAN_CONTROL");
    }

    static void configure(Context app,boolean enabled){
        send(app,new Intent(NyanHome.WIFI_PROBE).putExtra("enabled",enabled));
        if(!enabled){
            waiting=null;
            phone="Запрос iAP2 не выполнялся.";
            github="HTTPS через текущую сеть Wi-Fi ГУ.";
        }
    }

    static void request(Context app){
        if(waiting!=null)return;
        if(!ReceiverInstaller.installed(app)){
            phone="Для запроса обновите встроенный приёмник и запустите CarPlay.";return;
        }
        ResultReceiver result=new ResultReceiver(main){
            @Override protected void onReceiveResult(int code,Bundle unused){
                if(waiting!=this)return;
                waiting=null;
                phone=stamp()+describe(code);
            }
        };
        waiting=result;
        phone="Ждём ответ iPhone по iAP2…";
        main.postDelayed(()->{
            if(waiting==result){
                waiting=null;
                phone="Приёмник не ответил. Проверьте подключение CarPlay.";
            }
        },26000);
        send(app,new Intent(NyanHome.WIFI_PROBE).putExtra("reply",result)
                .putExtra("expires",SystemClock.elapsedRealtime()+5000));
    }

    private static String stamp(){
        return new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT).format(new java.util.Date())+" · ";
    }

    static String describe(int code){
        switch(code){
            case 0:return "iAP2 · 0. iPhone сообщил сведения о сети. Проверьте подключение и GitHub отдельно.";
            case 1:return "iAP2 · 1. Пользователь отказал в передаче сведений.";
            case 2:return "iAP2 · 2. Сведения о сети недоступны.";
            case -1:return "Запрос не согласован. Переподключите беспроводной CarPlay с включённым флагом.";
            case -2:return "iAP2 ждёт предыдущий ответ. Дождитесь его или переподключите CarPlay.";
            case -3:return "Сеанс iAP2 прервался.";
            case -4:return "iPhone не ответил за 20 секунд. Проверьте экран телефона.";
            case -5:return "Неверный формат ответа iAP2.";
            case -6:return "Запустите беспроводной CarPlay через точку ГУ.";
            default:return "Неизвестный статус iAP2 · "+code;
        }
    }

    static void github(Context context){
        if(checking)return;
        Context app=context.getApplicationContext();
        checking=true;
        github="Проверяем GitHub через Wi-Fi…";
        new Thread(()->{
            String result;
            try {result=head(UpdatePanel.route(app,()->false));}
            catch(ReleaseDownload.Problem e){result="Нет однозначного маршрута Wi-Fi или сеть сменилась. Повторите проверку.";}
            catch(java.net.UnknownHostException e){result="Не удалось определить адрес GitHub (DNS).";}
            catch(java.net.SocketTimeoutException e){result="GitHub не ответил вовремя.";}
            catch(javax.net.ssl.SSLException e){result="Ошибка TLS. Проверьте дату и время ГУ.";}
            catch(IOException | RuntimeException e){result="Нет подтверждённого ответа GitHub.";}
            String message=result;
            main.post(()->{github=stamp()+message;checking=false;});
        },"purragan-github-check").start();
    }

    static String head(ReleaseDownload.Route route)throws IOException {
        route.check();
        HttpsURLConnection http=route.open(new URL("https://api.github.com/"));
        try {
            http.setRequestMethod("HEAD");
            http.setRequestProperty("User-Agent","Purragan");
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setConnectTimeout(6000);
            http.setReadTimeout(6000);
            int code=http.getResponseCode();
            route.check();
            if(code<100)return "Нет HTTP-ответа GitHub.";
            return "Получен ответ GitHub через Wi-Fi · HTTP "+code;
        } finally {http.disconnect();}
    }
}
