// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.net.Network;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;

// Two small HEAD requests, on the selected Wi-Fi only. No updater or download.
final class InternetProbe {
    interface Request {int head(String url) throws Exception;}
    record Result(boolean internet,boolean github,String message) {}
    private static boolean reachable(int status){return status>=200 && status<400;}
    private static String reason(Exception error) {
        if(error instanceof javax.net.ssl.SSLException)return "Не удалось проверить защищённое соединение.";
        if(error instanceof java.net.UnknownHostException)return "Не удалось определить адрес сайта.";
        if(error instanceof java.net.SocketTimeoutException)return "Сайт не ответил вовремя.";
        return "Сетевое соединение прервано.";
    }
    static Result check(Request request) {
        int github=-1,general=-1;
        String failure="";
        try {github=request.head("https://github.com/");}catch(Exception unavailable){failure=reason(unavailable);}
        if(reachable(github))return new Result(true,true,"Интернет работает · GitHub доступен");
        if(github>=400)return new Result(true,false,"Интернет работает · GitHub отвечает HTTP "+github);
        try {general=request.head("https://connectivitycheck.gstatic.com/generate_204");}catch(Exception unavailable){failure=reason(unavailable);}
        if(reachable(general))return new Result(true,false,"Интернет работает, но GitHub пока недоступен");
        return new Result(false,false,"Wi-Fi подключён, но HTTPS недоступен. Проверьте интернет на iPhone и дату ГУ.\n"+failure);
    }
    static Result check(Network network) {
        return check(url->{
            HttpsURLConnection connection=(HttpsURLConnection)network.openConnection(new URL(url));
            try {
                connection.setConnectTimeout(6000);
                connection.setReadTimeout(6000);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestMethod("HEAD");
                return connection.getResponseCode();
            } finally {connection.disconnect();}
        });
    }
}
