"""Execute the actual serialized internet transition, including error and boot-without-UI paths."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
s=(root/'LocalWifiService.java').read_text();a=s.index('    private void internet(Intent request,int id)');b=s.index('    @Override public IBinder',a)
method=s[a:b]
files={
'android/content/Intent.java':'''package android.content;
public class Intent {
 public static final int FLAG_ACTIVITY_NEW_TASK=1,FLAG_ACTIVITY_CLEAR_TOP=2,FLAG_ACTIVITY_SINGLE_TOP=4;
 final java.util.Map<String,Object> values=new java.util.HashMap<>();
 public Intent(){} public Intent(Object c,Class<?> k){}
 public Intent putExtra(String k,String v){values.put(k,v);return this;}
 public Intent putExtra(String k,boolean v){values.put(k,v);return this;}
 public String getStringExtra(String k){return (String)values.get(k);}
 public boolean getBooleanExtra(String k,boolean d){return (boolean)values.getOrDefault(k,d);}
 public Intent addFlags(int f){return this;}
}''',
'android/os/Looper.java':'package android.os; public class Looper {public static Looper getMainLooper(){return null;}}',
'android/os/Handler.java':'''package android.os; public class Handler {
 public static final java.util.Queue<Runnable> jobs=new java.util.ArrayDeque<>();
 public Handler(Looper l){} public void post(Runnable r){jobs.add(r);}
 public static void drain(){while(!jobs.isEmpty())jobs.remove().run();}
}''',
'android/util/Log.java':'package android.util;public class Log {public static void w(String a,String b){}}',
'android/net/wifi/WifiManager.java':'''package android.net.wifi; public class WifiManager {
 public boolean on,reject;
 public boolean isWifiEnabled(){return on;}
 public boolean setWifiEnabled(boolean v){if(reject)return false;on=v;dev.univ.nyanplay.TransitionTest.events.add(v?"sta-on":"sta-off");return true;}
}''',
'android/net/ConnectivityManager.java':'''package android.net; public class ConnectivityManager {
 public void stopTethering(int n){dev.univ.nyanplay.TransitionTest.ap=false;dev.univ.nyanplay.TransitionTest.events.add("ap-off");}
}''',
'dev/univ/nyanui/NyanHome.java':'package dev.univ.nyanui;public class NyanHome {public static String INTERNET_ACTION="action",INTERNET_RETURN="return",INTERNET_ONLY="only";}',
'dev/univ/nyanplay/TransitionTest.java':'''package dev.univ.nyanplay;
import android.content.Intent;import android.os.*;import java.util.*;
class LocalWifiService {
 static boolean internetSwitching;static long internetGeneration;
 static final QueueWorker networkWorker=new QueueWorker();
 final android.net.wifi.WifiManager wifi=new android.net.wifi.WifiManager();
 final android.net.ConnectivityManager cm=new android.net.ConnectivityManager();
 LocalWifiService getApplicationContext(){return this;}
 <T>T getSystemService(Class<T> t){return t.cast(t==android.net.wifi.WifiManager.class?wifi:cm);}
 static void bootNote(Object c,String msg){TransitionTest.events.add("note");}
 void stopIdle(int id){TransitionTest.events.add("idle");}
 void startActivity(Intent i){TransitionTest.events.add("ui");}
 void dispatch(boolean enter,boolean open){internet(new Intent().putExtra("action",enter?"enter":"exit").putExtra("return",open),1);}
'''+method+'''}
class QueueWorker {
 final Queue<Runnable> jobs=new ArrayDeque<>();
 void execute(Runnable r){jobs.add(r);}
 void drain(){while(!jobs.isEmpty())jobs.remove().run();}
}
class InternetSession {
 static boolean held,prepared,persist=true;static String status;
 static boolean active(Object c){return held;}
 static boolean active(Object c,boolean v){if(!persist)return false;held=v;prepared=false;TransitionTest.events.add(v?"hold":"release");return true;}
 static boolean ready(Object c,boolean v){prepared=v;return true;}
 static void status(Object c,String s){status=s;}
 static void open(Object c){assert held && prepared && !TransitionTest.ap;TransitionTest.events.add("internet-ui");}
}
class DeviceShell {
 static String result="OK";
 static String run(Object c,String script,String header,int t,java.util.function.BooleanSupplier valid) {
  assert valid.getAsBoolean() && script.contains("am force-stop dev.fio.livi");
  TransitionTest.events.add("stop-receiver");return result;
 }
}
class ReceiverInstaller {static boolean compatible=true;static boolean installed(Object c){return compatible;}}
class MainActivity {static boolean hotspot(){return TransitionTest.ap;}}
class PlaySettings {}
class BootReceiver {
 static long currentPower(){return 123;}
 static void returnFromInternet(Object c,long power){assert power==123;assert !InternetSession.held;TransitionTest.events.add("restore-background");}
}
public class TransitionTest {
 public static final List<String> events=new ArrayList<>();public static boolean ap;
 static void drain(){LocalWifiService.networkWorker.drain();Handler.drain();}
 static void reset(){events.clear();InternetSession.held=false;InternetSession.prepared=false;InternetSession.persist=true;ReceiverInstaller.compatible=true;DeviceShell.result="OK";ap=true;}
 public static void main(String[] args) {
  LocalWifiService service=new LocalWifiService();
  reset();ReceiverInstaller.compatible=false;service.dispatch(true,true);drain();
  assert !InternetSession.held && !events.contains("stop-receiver") && ap;
  reset();InternetSession.persist=false;service.dispatch(true,true);drain();
  assert !InternetSession.held && !events.contains("stop-receiver") && ap;
  reset();LocalWifiService.networkWorker.execute(()->events.add("old-ap-work"));service.dispatch(true,true);
  assert InternetSession.held && LocalWifiService.internetSwitching && events.equals(List.of("hold"));
  drain();assert !ap && service.wifi.on && InternetSession.held && InternetSession.prepared && !LocalWifiService.internetSwitching;
  assert events.equals(List.of("hold","old-ap-work","stop-receiver","ap-off","sta-on","internet-ui","idle")):events;
  events.clear();service.dispatch(false,true);drain();
  assert !InternetSession.held && !service.wifi.on;
  assert events.equals(List.of("stop-receiver","sta-off","release","ui","idle")):events;
  reset();DeviceShell.result="ROOT_UNAVAILABLE";service.dispatch(true,true);drain();
  assert InternetSession.held && !InternetSession.prepared && ap && !events.contains("sta-on") && !events.contains("internet-ui");
  events.clear();service.dispatch(false,false);drain();
  assert InternetSession.held && !events.contains("ui") && !events.contains("release") && events.contains("note");
  DeviceShell.result="OK";service.wifi.on=true;events.clear();service.dispatch(false,false);drain();
  assert !InternetSession.held && !events.contains("ui") && events.contains("restore-background");
  reset();service.wifi.on=false;service.wifi.reject=true;service.dispatch(true,true);drain();
  assert InternetSession.held && !InternetSession.prepared && !events.contains("internet-ui");
  service.wifi.reject=false;service.dispatch(true,true);drain();assert InternetSession.prepared;
  System.out.println("OK internet transition: receiver version/persist gates, hold before FIFO drain, AP/STA order, root failure, retry, explicit return, silent warm-boot exit");
 }
}'''}
# The production warm-boot Intent uses Intent(String).
files['android/content/Intent.java']=files['android/content/Intent.java'].replace('public Intent(){}','public Intent(){} public Intent(String a){}')
with TemporaryDirectory() as d:
    tmp=Path(d)
    for name,value in files.items():
        path=tmp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(value)
    jdk=Path('/opt/homebrew/opt/openjdk/bin')
    subprocess.run([jdk/'javac','-d',d,*[str(tmp/p) for p in files]],check=True)
    subprocess.run([jdk/'java','-ea','-cp',d,'dev.univ.nyanplay.TransitionTest'],check=True)
