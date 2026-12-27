"""Exercise the production car AP recovery request and system-profile refresh without Android or a car."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
source=(root/'LIVI-main/android/app/src/main/java/dev/fio/livi/CarHotspot.java').read_text()
recover=source[source.index('    static synchronized void recover('):source.index('    static boolean present(')]
profile=source[source.index('    private static String[] systemNetwork('):source.index('    private static final Runnable monitor')]
files={
'android/content/Intent':'''public class Intent {
 public String pkg,cls;public boolean recover;
 public Intent setClassName(String p,String c){pkg=p;cls=c;return this;}
 public Intent putExtra(String k,boolean v){assert k.equals("recover");recover=v;return this;}
 public boolean getBooleanExtra(String k,boolean fallback){assert k.equals("iphone_hotspot_test");return recover;}
}''',
'android/app/Activity':'''public class Activity {
 public boolean destroyed,finishing,deny;public int starts;public android.content.Intent intent=new android.content.Intent();
 public final android.net.wifi.WifiManager wifi=new android.net.wifi.WifiManager();
 public boolean isDestroyed(){return destroyed;}public boolean isFinishing(){return finishing;}
 public android.content.Intent getIntent(){return intent;}
 public void startForegroundService(android.content.Intent i){assert i.pkg.equals("dev.univ.nyanplay") && i.cls.equals("dev.univ.nyanplay.LocalWifiService") && i.recover;if(deny)throw new SecurityException();starts++;}
 public <T>T getSystemService(Class<T> c){return c.cast(wifi);}
}''',
'android/net/wifi/WifiManager':'''public class WifiManager {
 public static class Config {public String SSID="Purragan",preSharedKey="fixture-pass";}
 public Object config=new Config();
 public Object getWifiApConfiguration(){return config;}
}''',
'android/os/SystemClock':'''public class SystemClock {public static long now=1000;public static long elapsedRealtime(){return now;}}''',
'android/util/Log':'''public class Log {public static void w(String tag,String message){}}''',
'dev/fio/livi/CarRecoveryTest':'''import android.app.Activity;
class LiviHotspot {static boolean preferCarAp=true;}
class CarHotspot {
 static long lastRecovery;
'''+recover+profile+'''
 static String[] profile(Activity a){return systemNetwork(a);}
}
public class CarRecoveryTest {
 public static void main(String[] args) {
  Activity a=new Activity();CarHotspot.recover(a);CarHotspot.recover(a);assert a.starts==1;
  android.os.SystemClock.now+=25000;CarHotspot.recover(a);assert a.starts==2;
  android.os.SystemClock.now+=25000;
  a.intent.recover=true;CarHotspot.recover(a);assert a.starts==2;
  a.intent.recover=false;LiviHotspot.preferCarAp=false;CarHotspot.recover(a);assert a.starts==2;
  LiviHotspot.preferCarAp=true;a.destroyed=true;CarHotspot.recover(a);assert a.starts==2;
  a.destroyed=false;a.finishing=true;CarHotspot.recover(a);assert a.starts==2;
  a.finishing=false;a.deny=true;CarHotspot.recover(a);assert a.starts==2;
  a.deny=false;CarHotspot.recover(a);assert a.starts==3;
  assert java.util.Arrays.equals(CarHotspot.profile(a),new String[]{"Purragan","fixture-pass"});
  ((android.net.wifi.WifiManager.Config)a.wifi.config).SSID="custom";
  assert CarHotspot.profile(a)[0].equals("custom");
  ((android.net.wifi.WifiManager.Config)a.wifi.config).preSharedKey="";
  assert CarHotspot.profile(a)==null;
  a.wifi.config=null;assert CarHotspot.profile(a)==null;
  System.out.println("OK car AP: recovery request, duplicate/mode guards, retry after denial and actual SSID credentials");
 }
}'''
}
with TemporaryDirectory() as d:
 folder=Path(d)
 for name,body in files.items():
  path=folder/(name+'.java');path.parent.mkdir(parents=True,exist_ok=True)
  path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
 subprocess.run(['/opt/homebrew/opt/openjdk/bin/javac','-d',folder,*folder.rglob('*.java')],check=True)
 subprocess.run(['/opt/homebrew/opt/openjdk/bin/java','-ea','-cp',folder,'dev.fio.livi.CarRecoveryTest'],check=True)
