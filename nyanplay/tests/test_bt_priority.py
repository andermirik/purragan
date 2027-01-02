"""Run the production projection service against an in-memory Android settings provider."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
home=(root.parent/'shared/NyanHome.java').read_text()
phone_windows=home[home.index("    public static void phoneWindows("):home.index("\n    }",home.index("    public static void phoneWindows("))+6]
sources = {
    'android/Manifest.java': 'package android; public class Manifest {public static class permission {public static final String BLUETOOTH="bt";}}',
    'android/bluetooth/BluetoothProfile.java': 'package android.bluetooth; public interface BluetoothProfile {String EXTRA_STATE="state";}',
    'android/content/Context.java': 'package android.content; public abstract class Context {public abstract void sendBroadcast(Intent i);}',
    'android/content/BroadcastReceiver.java': 'package android.content; public abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}',
    'android/content/IntentFilter.java': 'package android.content; public class IntentFilter {public String action;public IntentFilter(String action){this.action=action;}}',
    'android/os/Looper.java': 'package android.os; public class Looper {public static Looper getMainLooper(){return new Looper();}}',
    'android/os/Handler.java': """package android.os;
public class Handler {
 public static java.util.List<Runnable> jobs=new java.util.ArrayList<>();
 public Handler(Looper main){}
 public void postDelayed(Runnable r,long ms){jobs.add(r);}
 public void removeCallbacks(Runnable r){jobs.removeIf(j->j==r);}
 public static void flush(){for(Runnable r:new java.util.ArrayList<>(jobs)){jobs.remove(r);r.run();}}
}""",
    'dev/univ/nyanplay/StockSourceBinder.java': '''package dev.univ.nyanplay;
class StockSourceBinder extends android.os.Binder {
 StockSourceBinder(android.content.Context c, java.util.function.BooleanSupplier valid){}
}''',
    'android/os/IBinder.java': 'package android.os; public interface IBinder {}',
    'android/os/Binder.java': 'package android.os; public class Binder implements IBinder {}',
    'android/content/Intent.java': '''package android.content;
public class Intent {
 public String action,pkg,notification; public String getAction(){return action;}
 public int state;public long token;
 public long getLongExtra(String k,long fallback){assert k.equals("handoff_session");return token==0?fallback:token;}
 public Intent putExtra(String k,long n){assert k.equals("handoff_session");token=n;return this;}
 public int getIntExtra(String k,int fallback){return state;}
 public Intent(String a){action=a;}
 public Intent setPackage(String p){pkg=p;return this;}
 public Intent putExtra(String k,String v){assert k.equals("notification");notification=v;return this;}
}''',
    'android/content/SharedPreferences.java': '''package android.content;
public class SharedPreferences {
 public static final java.util.Map<String,Object> values=new java.util.HashMap<>();
 public static boolean rejectSave;
 public interface OnSharedPreferenceChangeListener {void onSharedPreferenceChanged(SharedPreferences p,String k);}
 public OnSharedPreferenceChangeListener listener;
 public boolean getBoolean(String key,boolean fallback){Object v=values.get(key);return v==null?fallback:(Boolean)v;}
 public String getString(String key,String fallback){Object v=values.get(key);return v==null?fallback:(String)v;}
 public Editor edit(){return new Editor();}
 public class Editor {
  private final java.util.Map<String,Object> pending=new java.util.HashMap<>();
  public Editor putString(String k,String v){pending.put(k,v);return this;}
  public Editor putBoolean(String k,boolean v){pending.put(k,v);return this;}
  public Editor remove(String k){pending.put(k,null);return this;}
  public boolean commit(){
   if(rejectSave)return false;
   for(java.util.Map.Entry<String,Object> e:pending.entrySet()){
    if(e.getValue()==null)values.remove(e.getKey());else values.put(e.getKey(),e.getValue());
   }return true;
  }
 }
 public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listener=l;}
 public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){assert l==listener;listener=null;}
 public void change(String key){if(listener!=null)listener.onSharedPreferenceChanged(this,key);}
}''',
    'android/app/Service.java': '''package android.app;
import android.content.*; import android.os.*;
public class Service extends Context {
 public BroadcastReceiver watcher;
 public String watched;
 public Intent registerReceiver(BroadcastReceiver r,IntentFilter f,String permission,android.os.Handler handler){
  assert watcher==null && "bt".equals(permission);
  watcher=r;watched=f.action;return null;
 }
 public void unregisterReceiver(BroadcastReceiver r){assert watcher==r;watcher=null;}
 public void audio(int state){
  Intent i=new Intent(watched);i.state=state;
  if(watcher!=null)watcher.onReceive(this,i);
 }
 public static final int MODE_PRIVATE=0;
 public final SharedPreferences storedPreferences=new SharedPreferences();
 public final java.util.List<Intent> broadcasts=new java.util.ArrayList<>();
 public Object getContentResolver(){return this;}
 public SharedPreferences getSharedPreferences(String name,int mode){assert name.equals("nyanplay");return storedPreferences;}
 public void sendBroadcast(Intent i){broadcasts.add(i);}
 public void onCreate(){} public void onDestroy(){}
 public IBinder onBind(Intent i){return null;} public boolean onUnbind(Intent i){return false;}
 public void onRebind(Intent i){}
}''',
    'android/provider/Settings.java': '''package android.provider;
public class Settings {
 public static class System {
  public static String value;
  public static int writes;
  public static boolean denied,readDenied,reject,ignore,throwAfterWrite;
  public static String getString(Object resolver,String key){
   assert key.equals("system.ca.btsource.state");
   if(readDenied)throw new SecurityException(); return value;
  }
  public static boolean putString(Object resolver,String key,String v){
   assert key.equals("system.ca.btsource.state"); writes++;
   if(denied)throw new SecurityException(); if(reject)return false;
   if(!ignore)value=v; if(throwAfterWrite)throw new IllegalStateException(); return true;
  }
 }
}''',
    'android/util/Log.java': '''package android.util;
public class Log {public static int warnings;public static int w(String tag,String message){warnings++;return 0;}}''',
    'dev/univ/nyanui/NyanHome.java': '''package dev.univ.nyanui; import android.content.Intent; public class NyanHome {
 public static int hints;
 public static boolean visible(){return false;}
 public static void notifyHint(android.content.Context c,boolean v){if(v)hints++;}
 '''+phone_windows+''' public static final String WIFI_SESSION="dev.univ.nyanplay.WIFI_SESSION"; public static final String BLUETOOTH_SESSION="dev.univ.nyanplay.BLUETOOTH_SESSION"; public static final String PHONE_WINDOWS="dev.univ.nyanplay.PHONE_WINDOWS";public static final String HANDOFF_SESSION="handoff_session";}''',
    'dev/univ/nyanplay/DeviceShell.java': '''package dev.univ.nyanplay;
class DeviceShell {
 static boolean available,conflict,queryFailure;static int calls;
 static String quote(String s){return "'"+s.replace("'","'\\'\\''")+"'";}
 static String readData(Object c,String command,String header,int timeout,java.util.function.BooleanSupplier valid)throws Exception{
  calls++;assert header.equals("NYAN_BT_PRIORITY")&&timeout==20&&valid.getAsBoolean();
  assert !command.contains("pm grant")&&!command.contains("WRITE_SECURE_SETTINGS");
  assert command.contains("system.ca.btsource.state")&&command.contains("CONFLICT");
  if(!available)return "ROOT_UNAVAILABLE";
  java.nio.file.Path state=java.nio.file.Path.of(java.lang.System.getProperty("fakeState"));
  if(android.provider.Settings.System.value==null)java.nio.file.Files.deleteIfExists(state);
  else java.nio.file.Files.writeString(state,android.provider.Settings.System.value);
  String executable=java.lang.System.getProperty("fakeSettings");
  if(conflict)java.nio.file.Files.writeString(state,"9");
  ProcessBuilder builder=new ProcessBuilder("/bin/sh","-c",command.replace("/system/bin/settings",quote(executable)).replace("/system/bin/sed","/usr/bin/sed"));
  builder.environment().put("FAIL_QUERY",queryFailure?"1":"0");
  Process process=builder.start();
  String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
  assert process.waitFor()==0:output;
  android.provider.Settings.System.value=java.nio.file.Files.exists(state)?java.nio.file.Files.readString(state):null;
  assert output.startsWith("NYAN_BT_PRIORITY "):output;
  return output.substring("NYAN_BT_PRIORITY ".length());
 }
}''',
    'dev/univ/nyanplay/PlaySettings.java': '''package dev.univ.nyanplay;
class VoiceHints {static void attach(Object c){}}
class PhoneKey {void start(Object c,java.util.concurrent.Executor e){} void stop(){}}
class VoiceStock {static boolean hintsHeld(Object c){return false;}}
class WifiAuto {static int starts,stops,closes;WifiAuto(Object c){}void session(boolean active){if(active)starts++;else stops++;}void close(){closes++;}}
class LocalWifiService {static int watches;static void watch(Object c){watches++;}}
class PlaySettings {
 static final String PREFERENCES="nyanplay",WIFI_AUDIO="carplay",BLUETOOTH_AUDIO="bluetooth",HYBRID="hybrid";
 static String route=BLUETOOTH_AUDIO;
 static String audioRoute(Object context){return route;}
}''',
    'dev/univ/nyanplay/PriorityTest.java': '''package dev.univ.nyanplay;
import android.provider.Settings.System;
public class PriorityTest {
 static void settle(){try{java.lang.reflect.Field f=PhoneWindowService.class.getDeclaredField("priorityWorker");f.setAccessible(true);((java.util.concurrent.ExecutorService)f.get(null)).submit(()->{}).get(2,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){throw new RuntimeException(e);}}
 static PhoneWindowService start(String original,String route){
  settle();DeviceShell.available=false;DeviceShell.conflict=false;DeviceShell.queryFailure=false;DeviceShell.calls=0;
  System.value=original;System.writes=0;System.denied=false;System.readDenied=false;
  System.reject=false;System.ignore=false;System.throwAfterWrite=false;PlaySettings.route=route;
  android.content.SharedPreferences.values.clear();android.content.SharedPreferences.rejectSave=false;
  PhoneWindowService s=new PhoneWindowService();s.onCreate();return s;
 }
 static void visible(PhoneWindowService s){s.onBind(null);settle();}
 static void hidden(PhoneWindowService s){assert s.onUnbind(null);settle();}
 static void change(PhoneWindowService s,String route){PlaySettings.route=route;s.storedPreferences.change("wifi_audio");settle();}
 static void value(String expected){settle();assert java.util.Objects.equals(System.value,expected):System.value;}
 static void broadcasts(PhoneWindowService s,String... values){
  assert s.broadcasts.size()==values.length;
  for(int n=0;n<values.length;n++){
   android.content.Intent i=s.broadcasts.get(n);
   assert i.action.equals("com.njda.aauto.broadcast");
   assert i.pkg.equals("com.incall.apps.commonservice");assert i.notification.equals(values[n]);
  }
 }
 public static void main(String[] args){
  for(String route:new String[]{PlaySettings.BLUETOOTH_AUDIO,PlaySettings.HYBRID}){
   for(String original:new String[]{null,"0","7","1"}){
    PhoneWindowService s=start(original,route);value(original);assert System.writes==0;
    visible(s);value("1");visible(s);assert System.writes==(original=="1"?0:1);
    hidden(s);value(original);s.onDestroy();settle();assert s.storedPreferences.listener==null;
    broadcasts(s,"foreground","background");
   }
  }
  PhoneWindowService wifi=start("0",PlaySettings.WIFI_AUDIO);
  int hints=dev.univ.nyanui.NyanHome.hints;
  assert LocalWifiService.watches>0;
  visible(wifi);value("0");android.os.Handler.flush();
  assert dev.univ.nyanui.NyanHome.hints==hints+3;
  hidden(wifi);wifi.onDestroy();settle();assert System.writes==0;
  broadcasts(wifi,"foreground","background");
  PhoneWindowService change=start("0",PlaySettings.BLUETOOTH_AUDIO);visible(change);
  change.storedPreferences.change("dock");assert System.writes==1;
  change(change,PlaySettings.HYBRID);assert System.writes==1;
  change(change,PlaySettings.WIFI_AUDIO);value("0");
  change(change,PlaySettings.BLUETOOTH_AUDIO);value("1");
  hidden(change);value("0");change(change,PlaySettings.HYBRID);value("0");
  change.onRebind(null);value("1");change.onDestroy();settle();value("0");
  broadcasts(change,"foreground","background","foreground","background");
  PhoneWindowService external=start("0",PlaySettings.BLUETOOTH_AUDIO);visible(external);
  System.value="9";hidden(external);value("9");assert System.writes==1;external.onDestroy();settle();
  for(int failure=0;failure<4;failure++){
   PhoneWindowService s=start("0",PlaySettings.BLUETOOTH_AUDIO);
   System.denied=failure==0;System.readDenied=failure==1;System.reject=failure==2;System.ignore=failure==3;
   visible(s);value("0");hidden(s);value("0");s.onDestroy();settle();
   broadcasts(s,"foreground","background");
  }
  PhoneWindowService uncertain=start("0",PlaySettings.BLUETOOTH_AUDIO);
  System.throwAfterWrite=true;visible(uncertain);value("1");System.throwAfterWrite=false;
  hidden(uncertain);value("0");uncertain.onDestroy();settle();
  PhoneWindowService retry=start("0",PlaySettings.BLUETOOTH_AUDIO);visible(retry);
  System.denied=true;hidden(retry);value("1");System.denied=false;
  retry.onDestroy();settle();value("0");broadcasts(retry,"foreground","background");
  PhoneWindowService noClobber=start("0",PlaySettings.BLUETOOTH_AUDIO);visible(noClobber);
  System.value="9";change(noClobber,PlaySettings.HYBRID);value("9");
  noClobber.onDestroy();settle();value("9");assert System.writes==1;
  for(String original:new String[]{null,"0","7"}){
   PhoneWindowService killed=start(original,PlaySettings.BLUETOOTH_AUDIO);visible(killed);value("1");
   PhoneWindowService recovered=new PhoneWindowService();recovered.onCreate();value("1");recovered.onBind(new android.content.Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS));value("1");
   recovered.onDestroy();settle();value(original);assert android.content.SharedPreferences.values.isEmpty();broadcasts(recovered,"foreground","background");
  }
  PhoneWindowService killed=start("0",PlaySettings.BLUETOOTH_AUDIO);visible(killed);System.value="9";
  PhoneWindowService recovered=new PhoneWindowService();recovered.onCreate();recovered.onBind(new android.content.Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS));value("9");recovered.onDestroy();settle();
  assert System.writes==1 && android.content.SharedPreferences.values.isEmpty();
  PhoneWindowService unsaved=start("0",PlaySettings.BLUETOOTH_AUDIO);
  android.content.SharedPreferences.rejectSave=true;visible(unsaved);value("0");assert System.writes==0;
  hidden(unsaved);unsaved.onDestroy();settle();broadcasts(unsaved,"foreground","background");
  PhoneWindowService unavailable=start("0",PlaySettings.BLUETOOTH_AUDIO);visible(unavailable);
  System.denied=true;PhoneWindowService waiting=new PhoneWindowService();waiting.onCreate();waiting.onBind(new android.content.Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS));value("1");
  System.denied=false;waiting.onDestroy();settle();value("0");assert android.content.SharedPreferences.values.isEmpty();
  PhoneWindowService rejected=start("0",PlaySettings.BLUETOOTH_AUDIO);System.reject=true;visible(rejected);
  assert !android.content.SharedPreferences.values.isEmpty();System.reject=false;
  hidden(rejected);value("0");assert android.content.SharedPreferences.values.isEmpty();System.value="1";rejected.onDestroy();settle();value("1");
  
  android.content.Intent session=new android.content.Intent(dev.univ.nyanui.NyanHome.BLUETOOTH_SESSION);
  android.content.Intent window=new android.content.Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS);
  PhoneWindowService overlay=start("0",PlaySettings.BLUETOOTH_AUDIO);
  assert overlay.onBind(session) instanceof StockSourceBinder;value("1");assert overlay.watcher==null;
  assert !(overlay.onBind(window) instanceof StockSourceBinder);assert overlay.watcher!=null;
  overlay.audio(1);broadcasts(overlay,"foreground");
  overlay.audio(2);android.os.Handler.flush();
  broadcasts(overlay,"foreground","foreground","foreground");
  overlay.audio(2);overlay.audio(0);assert android.os.Handler.jobs.isEmpty();
  overlay.audio(2);overlay.onUnbind(window);assert overlay.watcher==null && android.os.Handler.jobs.isEmpty();
  overlay.audio(2);android.os.Handler.flush();value("1");
  broadcasts(overlay,"foreground","foreground","foreground","foreground","foreground","background");
  overlay.onRebind(window);overlay.audio(2);overlay.onDestroy();value("0");
  assert overlay.watcher==null && android.os.Handler.jobs.isEmpty();
  // Local settings and a unique receiver binding are independent. Stale unbinds
  // must not erase a replacement CarPlay token, even while the settings stay open.
  PhoneWindowService tokens=start("0",PlaySettings.HYBRID);
  tokens.onBind(window);long originalEpoch=PhoneWindowService.projectionEpoch();
  android.content.Intent first=new android.content.Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS).putExtra("handoff_session",101L);
  android.content.Intent second=new android.content.Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS).putExtra("handoff_session",102L);
  tokens.onBind(first);assert PhoneWindowService.handoffSession()==101 && PhoneWindowService.projectionEpoch()>originalEpoch;
  long previousEpoch=PhoneWindowService.projectionEpoch();tokens.onBind(second);
  assert PhoneWindowService.handoffSession()==102 && PhoneWindowService.projectionEpoch()>previousEpoch;
  tokens.onUnbind(first);tokens.onBind(first);assert PhoneWindowService.handoffSession()==102 && PhoneWindowService.visible();
  tokens.onUnbind(window);assert PhoneWindowService.handoffSession()==102 && PhoneWindowService.visible();
  tokens.onUnbind(second);assert PhoneWindowService.handoffSession()==0 && !PhoneWindowService.visible();
  tokens.onDestroy();settle();
  PhoneWindowService actual=start("0",PlaySettings.HYBRID);
  actual.onBind(session);value("1");broadcasts(actual);
  actual.onBind(window);actual.onUnbind(window);value("1");
  assert System.writes==1:"opening settings released Bluetooth ownership";
  change(actual,PlaySettings.WIFI_AUDIO);value("1");
  actual.onRebind(window);actual.onUnbind(window);value("1");
  actual.onUnbind(session);value("0");actual.onDestroy();settle();
  for(boolean windowFirst:new boolean[]{false,true}){
  PhoneWindowService previous=start("0",PlaySettings.HYBRID);previous.onBind(session);value("1");
  int before=System.writes;
  PhoneWindowService restarted=new PhoneWindowService();restarted.onCreate();value("1");
  if(windowFirst){restarted.onBind(window);change(restarted,PlaySettings.WIFI_AUDIO);restarted.onBind(session);}
  else{restarted.onBind(session);restarted.onBind(window);}
  value("1");
  assert System.writes==before:"service restart briefly reset priority";
  restarted.onUnbind(window);value("1");restarted.onUnbind(session);value("0");restarted.onDestroy();settle();}
  
  for(String original:new String[]{null,"0","7","null"}) {
   PhoneWindowService limited=start(original,PlaySettings.BLUETOOTH_AUDIO);
   DeviceShell.available=true;System.denied=true;
   limited.onBind(session);value("1");assert DeviceShell.calls==1;
   limited.onBind(window);limited.onUnbind(window);value("1");assert DeviceShell.calls==1;
   limited.onUnbind(session);value(original);assert DeviceShell.calls==2;assert android.content.SharedPreferences.values.isEmpty();
   limited.onDestroy();settle();value(original);
  }
  PhoneWindowService conflicting=start("0",PlaySettings.BLUETOOTH_AUDIO);
  System.denied=true;DeviceShell.available=true;DeviceShell.conflict=true;
  conflicting.onBind(session);value("9");assert android.content.SharedPreferences.values.isEmpty();
  conflicting.onUnbind(session);value("9");assert DeviceShell.calls==1;conflicting.onDestroy();settle();
  PhoneWindowService queryFailed=start("0",PlaySettings.BLUETOOTH_AUDIO);
  System.denied=true;DeviceShell.available=true;DeviceShell.queryFailure=true;
  queryFailed.onBind(session);value("0");assert !android.content.SharedPreferences.values.isEmpty();
  queryFailed.onUnbind(session);value("0");assert android.content.SharedPreferences.values.isEmpty();queryFailed.onDestroy();settle();
  assert android.util.Log.warnings>=5;
  PhoneWindowService autoService=start("0",PlaySettings.BLUETOOTH_AUDIO);
  int starts=WifiAuto.starts,stops=WifiAuto.stops;
  android.content.Intent wi=new android.content.Intent(dev.univ.nyanui.NyanHome.WIFI_SESSION);
  autoService.onBind(wi);assert WifiAuto.starts==starts+1;value("0");assert autoService.broadcasts.isEmpty();
  autoService.onUnbind(wi);assert WifiAuto.stops==stops+1;
  autoService.onRebind(wi);assert WifiAuto.starts==starts+2;
  autoService.onDestroy();settle();
  java.lang.System.out.println("OK Bluetooth priority: routes, visibility, settings changes, restore, ownership, provider failures and stock notifications");
 }
}''',
}
with TemporaryDirectory() as directory:
    folder = Path(directory)
    paths = []
    for relative, content in sources.items():
        path = folder / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(content)
        paths.append(path)
    subprocess.run(['javac', '-d', folder, root / 'PhoneWindowService.java', *paths], check=True)
    fake=folder/'settings'
    state=folder/'setting-value'
    fake.write_text("""#!/usr/bin/env python3
import os,sys
from pathlib import Path
state=Path(os.environ['FAKE_BT_STATE'])
a=sys.argv[1:]
assert a[1]=='system'
if a[0]=='list':
 if os.environ.get('FAIL_QUERY')=='1':sys.exit(1)
 print('fixture_unrelated=ignored')
 if state.exists():print('system.ca.btsource.state='+state.read_text())
elif a[0]=='put':
 assert a[2]=='system.ca.btsource.state' and len(a)==4
 state.write_text(a[3])
elif a[0]=='delete':
 assert a[2]=='system.ca.btsource.state' and len(a)==3
 state.unlink(missing_ok=True)
else:raise AssertionError(a)
""")
    fake.chmod(0o755)
    import os
    subprocess.run(['java', '-ea', '-DfakeSettings='+str(fake),'-DfakeState='+str(state),'-cp', folder, 'dev.univ.nyanplay.PriorityTest'],env=dict(os.environ,FAKE_BT_STATE=str(state)),check=True)
