"""Run the receiver's actual binding callbacks across settings and APK updates."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
s=(root/'LIVI-main/android/app/src/main/java/dev/fio/livi/LiviActivity.java').read_text()
a=s.index('    private boolean stockCarplayForeground;');b=s.index('    private LiviMedia mediaSession;',a)
method=s[a:b]
files={
'android/content/Context.java': 'package android.content; public class Context {public static final int BIND_AUTO_CREATE=1;}',
'android/content/ComponentName.java': 'package android.content; public class ComponentName {}',
'android/os/IBinder.java': 'package android.os; public interface IBinder {}',
'android/content/ServiceConnection.java': '''package android.content; public interface ServiceConnection {void onServiceConnected(ComponentName n,android.os.IBinder b);void onServiceDisconnected(ComponentName n);default void onBindingDied(ComponentName n){}default void onNullBinding(ComponentName n){}}''',
'android/os/SystemClock.java': 'package android.os;public class SystemClock {public static long elapsedRealtimeNanos(){return 42;}}',
'android/net/Uri.java': 'package android.net;public class Uri {public final String value;private Uri(String s){value=s;}public static Uri parse(String s){return new Uri(s);}public String toString(){return value;}}',
'android/content/Intent.java': '''package android.content; public class Intent {public final String action;public long token;public android.net.Uri data;public Intent(String a){action=a;}public Intent setData(android.net.Uri d){data=d;return this;}public Intent putExtra(String k,long n){assert k.equals("handoff_session");token=n;return this;}public Intent setClassName(String p,String c){assert p.equals("dev.univ.nyanplay")&&c.endsWith("PhoneWindowService");return this;}}''',
'android/util/Log.java': 'package android.util; public class Log {public static int w(String t,String s){return 0;}}',
'dev/univ/nyanui/NyanHome.java': '''package dev.univ.nyanui;public class NyanHome {public static final String WIFI_SESSION="dev.univ.nyanplay.WIFI_SESSION",BLUETOOTH_SESSION="dev.univ.nyanplay.BLUETOOTH_SESSION",PHONE_WINDOWS="dev.univ.nyanplay.PHONE_WINDOWS",HANDOFF_SESSION="handoff_session";}''',
'dev/fio/livi/BindingTest.java': '''package dev.fio.livi;
import android.content.*;import android.util.Log;
class LiviActivity {
 static class Media {void cancelVoice(){}} Media mediaSession;
 static class RaceAudio {android.os.IBinder reader;void sourceReader(android.os.IBinder b){reader=b;}}
 RaceAudio raceAudio=new RaceAudio();
 void musicConnected(){bluetoothPriority.onServiceConnected(null,new android.os.IBinder(){});}
 boolean resumed=true,streaming=true,externalMusic=true,original,dead,finishing,deny,throwBind;int projectionKind=1,binds,unbinds,homesCanceled;long carplaySession=1;
 Intent windowIntent;
 void cancelDashboard(){homesCanceled++;}
 long handoff(){return handoffSession;}
 java.util.Map<ServiceConnection,String> connections=new java.util.HashMap<>();
 boolean isDestroyed(){return dead;}boolean isFinishing(){return finishing;}
 boolean bindService(Intent i,ServiceConnection c,int flags){assert flags==1;binds++;if(i.action.equals("dev.univ.nyanplay.PHONE_WINDOWS"))windowIntent=i;if(throwBind)throw new SecurityException();if(deny)return false;assert !connections.containsKey(c);connections.put(c,i.action);return true;}
 void unbindService(ServiceConnection c){assert connections.containsKey(c):"double unbind";connections.remove(c);unbinds++;}
 void refresh(){followPhoneWindows();}
 void replaceSession(long id){
  try{
   java.lang.reflect.Method method=LiviActivity.class.getDeclaredMethod("projectionSessionChanged",int.class,long.class);
   method.setAccessible(true);assert (Boolean)method.invoke(this,1,id);refresh();
  }catch(ReflectiveOperationException e){throw new AssertionError("same-kind native session change must renew binding",e);}
 } void musicDied(){bluetoothPriority.onBindingDied(null);}void windowDied(){if(phoneWindows!=null)phoneWindows.onBindingDied(null);}
 ServiceConnection window(){return phoneWindows;}
 void wifiDied(){wifiSession.onBindingDied(null);}
 void musicDisconnected(){bluetoothPriority.onServiceDisconnected(null);}
'''+method+'''}
public class BindingTest {
 public static void main(String[] args){
  LiviActivity a=new LiviActivity();a.refresh();assert a.binds==3 && a.connections.size()==3;
  long first=a.handoff();ServiceConnection old=a.window();Intent firstIntent=a.windowIntent;
  assert first>0 && firstIntent.token==first && firstIntent.data.toString().equals("purragan://projection/"+first);
  a.resumed=false;a.refresh();assert a.unbinds==1&&a.connections.size()==2 && a.handoff()==0 && a.homesCanceled==1;
  assert a.connections.containsValue(dev.univ.nyanui.NyanHome.BLUETOOTH_SESSION):"settings released music";
  assert a.connections.containsValue(dev.univ.nyanui.NyanHome.WIFI_SESSION):"settings released Wi-Fi";
  a.resumed=true;a.refresh();assert a.binds==4;
  long second=a.handoff();assert second>first && a.windowIntent.token==second && !a.windowIntent.data.toString().equals(firstIntent.data.toString());
  old.onServiceConnected(null,new android.os.IBinder(){});old.onServiceDisconnected(null);old.onBindingDied(null);
  assert a.handoff()==second && a.binds==4:"stale callback changed new binding";
  ServiceConnection crashed=a.window();crashed.onServiceDisconnected(null);
  long third=a.handoff();assert third>second && a.windowIntent.token==third:"disconnect must renew the binding";
  crashed.onServiceConnected(null,new android.os.IBinder(){});assert a.handoff()==third;
  a.musicConnected();assert a.raceAudio.reader!=null;
  int before=a.binds;a.musicDisconnected();assert a.raceAudio.reader==null;a.refresh();assert a.binds==before:"ordinary disconnect duplicated binding";
  a.musicDied();a.windowDied();a.wifiDied();assert a.binds==before+3&&a.connections.size()==3 && a.handoff()>third:"APK update did not rebind";
  assert a.homesCanceled==3:"old Dashboard callback survived disconnect";
  a.resumed=false;a.refresh();a.windowDied();assert a.connections.size()==2;
  a.externalMusic=false;a.refresh();assert a.connections.size()==1 && a.connections.containsValue(dev.univ.nyanui.NyanHome.WIFI_SESSION):"Wi-Fi audio lost session";
  a.streaming=false;a.refresh();assert a.connections.size()==1:"camera/background lost session";
  a.externalMusic=true;a.refresh();assert a.connections.size()==2;
  a.projectionKind=0;a.refresh();assert a.connections.isEmpty() && a.handoff()==0:"disconnect retained bindings";
  a.projectionKind=2;a.refresh();assert a.connections.isEmpty():"Android Auto started Wi-Fi";
  a.projectionKind=1;a.original=true;a.refresh();assert a.connections.isEmpty():"stock receiver started Wi-Fi";
  LiviActivity denied=new LiviActivity();denied.deny=true;denied.refresh();assert denied.connections.isEmpty()&&denied.handoff()==0;denied.throwBind=true;denied.refresh();assert denied.handoff()==0;denied.throwBind=false;denied.deny=false;denied.refresh();assert denied.connections.size()==3;
  denied.window().onNullBinding(null);assert denied.handoff()==0 && denied.connections.size()==2;
  denied.refresh();assert denied.handoff()>0 && denied.connections.size()==3;
  denied.dead=true;denied.refresh();assert denied.connections.isEmpty()&&denied.handoff()==0;
  LiviActivity replacement=new LiviActivity();replacement.refresh();assert replacement.handoff()>third:"new Activity reused old token";
  long nativeFirst=replacement.handoff();ServiceConnection oldNative=replacement.window();
  replacement.replaceSession(2);assert replacement.handoff()>nativeFirst && replacement.window()!=oldNative;
  oldNative.onServiceDisconnected(null);assert replacement.window()!=oldNative && replacement.handoff()>nativeFirst;
  System.out.println("OK production receiver bindings: settings, return, actual route/disconnect, update/death, transient disconnect, denied binding, destruction");
 }
}'''}
with TemporaryDirectory() as d:
 paths=[]
 for name,text in files.items():
  p=Path(d)/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text);paths.append(p)
 subprocess.run(['javac','-d',d,*paths],check=True)
 subprocess.run(['java','-ea','-cp',d,'dev.fio.livi.BindingTest'],check=True)
