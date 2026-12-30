"""Exercise the production car AP recovery request and system-profile refresh without Android or a car."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
source=(root/'LIVI-main/android/app/src/main/java/dev/fio/livi/CarHotspot.java').read_text()
recover=source[source.index('    static synchronized void recover('):source.index('    static boolean present(')]
livi=(root/'LIVI-main/android/app/src/main/java/dev/fio/livi/LiviHotspot.java').read_text()
sync=livi[livi.index('    static boolean updateCarProfile('):livi.index('    static synchronized void carApLost(')]
session=source[source.index('    static boolean different('):source.index('    // Called on the receiver worker thread')]
profile=source[source.index('    static String[] systemNetwork('):source.index('    private static final Runnable monitor')]
files={
'android/content/Context':'public class Context {}',
'android/content/Intent':'''public class Intent {
 public String pkg,cls;public boolean recover;
 public Intent setClassName(String p,String c){pkg=p;cls=c;return this;}
 public Intent putExtra(String k,boolean v){assert k.equals("recover");recover=v;return this;}
 public boolean getBooleanExtra(String k,boolean fallback){assert k.equals("iphone_hotspot_test");return recover;}
}''',
'android/app/Activity':'''public class Activity {
 public android.content.Context getApplicationContext(){return new android.content.Context();}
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
import android.content.Context;
class CarNetwork {
 static final CarNetwork CAR=new CarNetwork();
 String[] saved; int writes; boolean fail; Runnable committing;
 long rev;long revision(){return rev;}
 boolean forget(android.content.Context c){if(fail)return false;rev++;saved=null;return true;}
 String[] read(android.content.Context c){return saved;}
 boolean save(android.content.Context c,String name,String key){
  assert !Thread.holdsLock(LiviHotspot.class);
  writes++;if(fail)return false;saved=new String[]{name,key};rev++;
  if(committing!=null)committing.run();
  return true;
 }
}
class LiviHotspot {
 static boolean preferCarAp=true,carAp;
 static String[] granted;
 static int stops;
 static void stop(){assert !Thread.holdsLock(CarNetwork.CAR);stops++;granted=null;carAp=false;}
 static boolean stale(long revision,String[] pair){return refreshCarProfile(revision,pair);}
'''+sync+'''
}
class CarHotspot {
 static long lastRecovery;static String[] session;
 static boolean currentEditor(Activity a){return !a.destroyed && !a.finishing;}
'''+recover+profile+session+'''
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
  CarNetwork store=CarNetwork.CAR;
  store.saved=new String[]{"custom","fixture-pass"};
  LiviHotspot.carAp=true;
  LiviHotspot.granted=CarHotspot.session=new String[]{"ap0","custom","fixture-pass","0"};
  assert LiviHotspot.updateCarProfile(a,store.saved.clone());
  assert store.writes==0 && LiviHotspot.stops==0 && CarHotspot.session!=null;
  assert LiviHotspot.updateCarProfile(a,new String[]{"custom","fixture-new"});
  assert store.writes==1 && LiviHotspot.stops==1 && CarHotspot.session==null && LiviHotspot.granted==null;
  LiviHotspot.granted=new String[]{"wlan0","phone","untouched","0"};
  CarHotspot.session=new String[]{"ap0","custom","fixture-new","0"};
  assert LiviHotspot.updateCarProfile(a,new String[]{"renamed","fixture-new"});
  assert store.writes==2 && LiviHotspot.stops==1 && LiviHotspot.granted[0].equals("wlan0") && CarHotspot.session==null;
  store.fail=true;
  assert !LiviHotspot.updateCarProfile(a,new String[]{"another","fixture-new"});
  assert store.saved[0].equals("renamed");
  store.fail=false;
  LiviHotspot.carAp=true;
  LiviHotspot.granted=CarHotspot.session=new String[]{"ap0","renamed","fixture-new","0"};
  a.finishing=true;
  assert !LiviHotspot.updateCarProfile(a,new String[]{"stale","fixture-new"});
  assert store.writes==3 && LiviHotspot.stops==1 && CarHotspot.session!=null;
  a.finishing=false;store.fail=true;
  assert !LiviHotspot.updateCarProfile(a,new String[]{"failure","fixture-new"});
  assert LiviHotspot.stops==1 && CarHotspot.session!=null;
  store.fail=false;
  store.committing=()->a.finishing=true;
  assert LiviHotspot.updateCarProfile(a,new String[]{"changed","fixture-other"});
  assert a.finishing && LiviHotspot.granted==null && CarHotspot.session==null && LiviHotspot.stops==2;
  LiviHotspot.carAp=true;
  LiviHotspot.granted=CarHotspot.session=new String[]{"ap0","changed","fixture-other","0"};
  assert !LiviHotspot.stale(store.revision()-1,new String[]{"old","fixture-old"});
  assert LiviHotspot.stops==2 && CarHotspot.session!=null;
  store.fail=true;
  assert !LiviHotspot.forgetCarProfile(a.getApplicationContext());
  assert LiviHotspot.stops==2 && CarHotspot.session!=null;
  store.fail=false;
  assert LiviHotspot.forgetCarProfile(a.getApplicationContext());
  assert LiviHotspot.stops==3 && LiviHotspot.granted==null && CarHotspot.session==null;
  LiviHotspot.granted=new String[]{"wlan0","phone","untouched","0"};
  assert LiviHotspot.forgetCarProfile(a.getApplicationContext());
  assert LiviHotspot.stops==3 && LiviHotspot.granted[0].equals("wlan0");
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
