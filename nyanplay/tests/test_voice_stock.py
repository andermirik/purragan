"""Exercise the actual ownership journal. The test package manager cannot contact Android."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

sources = {
'android/content/Context.java': '''package android.content;
public class Context {
 public SharedPreferences prefs=new SharedPreferences();
 public android.content.pm.PackageManager pm=new android.content.pm.PackageManager();
 public android.view.accessibility.AccessibilityManager am=new android.view.accessibility.AccessibilityManager();
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
 public android.content.pm.PackageManager getPackageManager(){return pm;}
 public android.content.pm.PackageManager getApplicationInfo(){return pm;}
 public <T>T getSystemService(Class<T> type){return type.cast(am);}
}''',
'android/content/SharedPreferences.java': '''package android.content;
public class SharedPreferences extends java.util.HashMap<String,Object>{
 public boolean fail;
 public SharedPreferences edit(){return this;}
 public SharedPreferences putInt(String k,int x){put(k,x);return this;}
 public int getInt(String k,int d){return (Integer)getOrDefault(k,d);}
 public boolean contains(String k){return containsKey(k);}
 public SharedPreferences putBoolean(String k,boolean x){put(k,x);return this;}
 public boolean getBoolean(String k,boolean d){return (Boolean)getOrDefault(k,d);}
 public SharedPreferences remove(String k){super.remove(k);return this;}
 public boolean commit(){return !fail;}
}''',
'android/content/pm/PackageManager.java': '''package android.content.pm;
public class PackageManager {
 public int state,uid=1010123;
 public static final int COMPONENT_ENABLED_STATE_DEFAULT=0,COMPONENT_ENABLED_STATE_ENABLED=1,
    COMPONENT_ENABLED_STATE_DISABLED=2,COMPONENT_ENABLED_STATE_DISABLED_USER=3,
    COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED=4,MATCH_DISABLED_COMPONENTS=512;
 public static class NameNotFoundException extends Exception {}
 public int getApplicationEnabledSetting(String pkg){
    assert pkg.equals("com.iflytek.cutefly.speechclient.hmi");
    if(state<0)throw new IllegalArgumentException();
    return state;
 }
 public void getApplicationInfo(String pkg,int flags)throws NameNotFoundException{throw new NameNotFoundException();}
}''',
'android/accessibilityservice/AccessibilityServiceInfo.java': '''package android.accessibilityservice;
public class AccessibilityServiceInfo {
 public static final int FEEDBACK_ALL_MASK=-1;
 public AccessibilityServiceInfo getResolveInfo(){return this;}
 public AccessibilityServiceInfo serviceInfo=this;
 public String packageName="com.iflytek.cutefly.speechclient.hmi";
}''',
'android/view/accessibility/AccessibilityManager.java': '''package android.view.accessibility;
import android.accessibilityservice.AccessibilityServiceInfo;
public class AccessibilityManager {
 public boolean competing;
 public java.util.List<AccessibilityServiceInfo> getEnabledAccessibilityServiceList(int mask){
  return competing?java.util.Collections.singletonList(new AccessibilityServiceInfo()):java.util.Collections.emptyList();
 }
}''',
'android/os/SystemClock.java': '''package android.os;
public class SystemClock {
 public static Runnable delayed;
 static long time;
 public static long elapsedRealtime(){return time;}
 public static void sleep(long t){time+=t;if(delayed!=null){delayed.run();delayed=null;}}
}''',
'android/util/Log.java': 'package android.util; public class Log {public static int w(String k,String s){return 0;}}',
'dev/univ/nyanplay/StockTest.java': '''package dev.univ.nyanplay;
import android.content.Context;
import java.io.IOException;
class PlaySettings {static final String PREFERENCES="test";}
class DeviceShell {
 static int writes;
 static boolean late,deny,resident,lost,noRoot;
 static String readData(Context c,String script,String header,int time,java.util.function.BooleanSupplier valid){
  assert !script.contains("force-stop") && !script.contains("--user current") && !script.contains("kill ");
  assert header.equals("VOICE");
  if(!valid.getAsBoolean())return "CANCELLED";
  if(noRoot)return "ROOT_REQUIRED";
  if(script.contains("pm ")){
   assert script.contains("--user 10 "+VoiceStock.PACKAGE+" ");
   assert c.prefs.contains(VoiceStock.ORIGINAL);
   writes++;
   if(deny)return "{\\"ok\\":false}";
   if(script.contains("disable-user")){
    if(late){android.os.SystemClock.delayed=()->c.pm.state=3;return "TIMEOUT";}
    c.pm.state=3;if(lost)return "OUTPUT_UNCONFIRMED";
   }else if(script.contains("default-state"))c.pm.state=0;
   else if(script.contains("pm enable "))c.pm.state=1;
   else throw new AssertionError();
  }
  return resident?"{\\"resident\\":true}":"{\\"ok\\":true}";
 }
}
public class StockTest {
 public static void main(String[] args)throws Exception{
  for(int initial:new int[]{0,1,2,3,4,-1}){
   Context c=new Context();c.pm.state=initial;DeviceShell.writes=0;
   VoiceStock s=new VoiceStock(c);
   s.restore();s.take(()->false);assert DeviceShell.writes==0;
   s.take(()->true);s.take(()->true);
   boolean ours=initial==0||initial==1;
   assert c.pm.state==(ours?3:initial) && DeviceShell.writes==(ours?1:0);
   new VoiceStock(c).restore();s.restore();
   assert c.pm.state==initial && DeviceShell.writes==(ours?2:0) && c.prefs.isEmpty();
  }
  Context c=new Context();VoiceStock s=new VoiceStock(c);
  DeviceShell.writes=0;
  long before=android.os.SystemClock.elapsedRealtime();
  int[] checks={0};
  s.take(()->++checks[0]==1); // Cancel after the journal commit, before any pm request.
  assert DeviceShell.writes==0 && c.prefs.contains(VoiceStock.ORIGINAL);
  new VoiceStock(c).restore();
  assert c.prefs.isEmpty() && android.os.SystemClock.elapsedRealtime()==before;
  checks[0]=0;
  // The transport can observe cancellation while waiting to dispatch the first write.
  try{s.take(()->++checks[0]<=2);throw new AssertionError();}
  catch(IOException expected){assert DeviceShell.writes==0 && c.prefs.contains(VoiceStock.ORIGINAL);}
  new VoiceStock(c).restore();
  assert c.pm.state==0 && c.prefs.isEmpty() && android.os.SystemClock.elapsedRealtime()==before;
  for(boolean applied:new boolean[]{false,true}){
   int writes=DeviceShell.writes;
   DeviceShell.late=true;
   try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==0;}
   assert c.prefs.contains(VoiceStock.ORIGINAL);
   DeviceShell.late=false;
   // A rebind must not replay the first request, even before PackageManager reflects it.
   if(applied){
    android.os.SystemClock.sleep(300);
    new VoiceStock(c).take(()->true);
   }else{
    try{new VoiceStock(c).take(()->true);throw new AssertionError();}
    catch(IOException expected){assert c.prefs.contains(VoiceStock.ORIGINAL);}
   }
   assert DeviceShell.writes==writes+1 && c.pm.state==(applied?3:0);
   new VoiceStock(c).restore();assert c.pm.state==0 && c.prefs.isEmpty() && android.os.SystemClock.delayed==null;
  }
  DeviceShell.late=true;
  try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==0;}
  Runnable afterDeadline=android.os.SystemClock.delayed;
  android.os.SystemClock.delayed=null;
  try{s.restore();throw new AssertionError();}catch(IOException expected){assert c.prefs.contains(VoiceStock.ORIGINAL);}
  afterDeadline.run();DeviceShell.late=false;
  new VoiceStock(c).restore();assert c.pm.state==0 && c.prefs.isEmpty();
  DeviceShell.noRoot=true;
  long deniedAt=android.os.SystemClock.elapsedRealtime();
  try{s.take(()->true);throw new AssertionError();}
  catch(IOException expected){assert expected.getMessage().equals("Stock access denied");}
  s.restore();assert c.prefs.isEmpty() && android.os.SystemClock.elapsedRealtime()==deniedAt;
  DeviceShell.noRoot=false;
  DeviceShell.lost=true;assert s.take(()->true) && c.pm.state==3;
  DeviceShell.lost=false;s.restore();assert c.pm.state==0 && c.prefs.isEmpty();
  DeviceShell.resident=true;assert s.take(()->true);
  DeviceShell.resident=false;DeviceShell.deny=true;
  try{s.restore();throw new AssertionError();}catch(IOException expected){assert c.prefs.contains(VoiceStock.ORIGINAL);}
  DeviceShell.deny=false;s.restore();assert c.pm.state==0;
  c.am.competing=true;
  try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==3;}
  s.restore();assert c.pm.state==0;
  c.am.competing=false;
  s.take(()->true);c.pm.state=2;s.restore();assert c.pm.state==2 && c.prefs.isEmpty();
  c.pm.state=0;c.prefs.fail=true;
  try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==0;}
  System.out.println("OK stock assistant ownership, timeout, competing handler, resident process and recovery");
 }
}'''
}
with TemporaryDirectory() as work:
    for name, body in sources.items():
        path = Path(work, name)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
    subprocess.run(['javac', '-d', work, 'VoiceStock.java', *Path(work).rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'dev.univ.nyanplay.StockTest'], check=True)
