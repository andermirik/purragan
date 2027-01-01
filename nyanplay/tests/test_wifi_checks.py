"""Run the real Wi-Fi checks with signed-intent and HTTPS stand-ins, without a network."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

root=Path(__file__).resolve().parents[1]
src={
'android.os.Looper':'public class Looper {public static Looper getMainLooper(){return null;}}',
'android.os.Handler':'''public class Handler {
 public Handler(Looper l){} public void post(Runnable r){r.run();}
 public static Runnable timeout; public void postDelayed(Runnable r,long ms){timeout=r;}
}''',
'android.os.Bundle':'public class Bundle {}',
'android.os.SystemClock':'public class SystemClock {public static long elapsedRealtime(){return 100;}}',
'android.os.ResultReceiver':'''public class ResultReceiver {
 public ResultReceiver(Handler h){} protected void onReceiveResult(int c,Bundle b){}
 public void send(int c){onReceiveResult(c,null);}
}''',
'android.content.Context':'''public class Context {
 public Intent intent; public int calls;
 public Context getApplicationContext(){return this;}
 public void sendBroadcast(Intent i,String permission){
    assert permission.equals("dev.fio.livi.NYAN_CONTROL");
    intent=i;calls++;
 }
}''',
'android.content.Intent':'''public class Intent {
 public android.os.ResultReceiver reply;
 public Intent(String action){assert action.equals("dev.fio.livi.WIFI_PROBE");}
 public Intent putExtra(String k,Object v){if(k.equals("reply"))reply=(android.os.ResultReceiver)v;return this;}
 public Intent setPackage(String p){assert p.equals("dev.fio.livi");return this;}
}''',
'dev.univ.nyanui.NyanHome':'''public class NyanHome {public static final String WIFI_PROBE="dev.fio.livi.WIFI_PROBE";}''',
'dev.univ.nyanplay.CheckTest':'''
import android.content.Context;
import java.net.*;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
class ReceiverInstaller {
 static String PACKAGE="dev.fio.livi";
 static boolean installed(Context c){return true;}
}
class UpdatePanel {
 static ReleaseDownload.Route route(Context c,java.util.function.BooleanSupplier stopped){throw new AssertionError();}
}
public class CheckTest {
 static class Connection extends HttpsURLConnection {
    int code;boolean closed;
    Connection(URL url,int code){super(url);this.code=code;}
    public int getResponseCode(){
        assert "HEAD".equals(getRequestMethod()) && !getUseCaches() && !getInstanceFollowRedirects();
        assert "Purragan".equals(getRequestProperty("User-Agent"));
        assert getConnectTimeout()>0 && getReadTimeout()>0;
        return code;
    }
    public void connect(){throw new AssertionError();}
    public void disconnect(){closed=true;}
    public boolean usingProxy(){return false;}
    public String getCipherSuite(){return null;}
    public java.security.cert.Certificate[] getLocalCertificates(){return null;}
    public java.security.cert.Certificate[] getServerCertificates(){return null;}
 }
 static class Route implements ReleaseDownload.Route {
    int checks,code;boolean changed; Connection http;
    public void check()throws IOException{if(++checks==2 && changed)throw new IOException();}
    public HttpsURLConnection open(URL url){
        assert url.toString().equals("https://api.github.com/") && checks==1;
        return http=new Connection(url,code);
    }
 }
 public static void main(String[] args)throws Exception {
    Context c=new Context();
    WifiChecks.request(c);WifiChecks.request(c);assert c.calls==1;
    android.os.ResultReceiver stale=c.intent.reply;
    android.os.Handler.timeout.run();
    WifiChecks.request(c);stale.send(0);assert WifiChecks.waiting();
    c.intent.reply.send(2);assert !WifiChecks.waiting() && WifiChecks.phone.contains("недоступны");
    for(int code:new int[]{200,301,403,429,500}){
        Route r=new Route();r.code=code;
        assert WifiChecks.head(r).contains("HTTP "+code) && r.checks==2 && r.http.closed;
    }
    Route r=new Route();r.changed=true;r.code=200;
    try{WifiChecks.head(r);throw new AssertionError();}catch(IOException expected){assert r.http.closed;}
 }
}'''
}
with TemporaryDirectory() as tmp:
    files=[]
    for name,body in src.items():
        package,cls=name.rsplit('.',1)
        file=Path(tmp)/(cls+'.java')
        file.write_text('package '+package+';\n'+body)
        files.append(file)
    subprocess.run(['javac','--release','8','-d',tmp,root/'WifiChecks.java',root/'ReleaseDownload.java',*files],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'dev.univ.nyanplay.CheckTest'],check=True)
