"""Exercise the actual ownership journal. The test package manager cannot contact Android."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

sources = {
'android/provider/Settings.java': """package android.provider;
public class Settings {
 public static class Secure {
  public static final String ENABLED_ACCESSIBILITY_SERVICES="enabled_accessibility_services";
  public static String getString(android.content.Context c,String name){return c.list;}
 }
}""",
'android/content/pm/ServiceInfo.java': """package android.content.pm;
public class ServiceInfo {
 public String packageName="com.iflytek.cutefly.speechclient.hmi",name=packageName+".MyAccessibilityService";
}""",
'dev/univ/nyanui/NyanHome.java': '''package dev.univ.nyanui;
public class NyanHome {public static int backgrounds;public static void notifyHint(android.content.Context c,boolean v){assert !v;backgrounds++;}public static boolean page,held;public static void holdHints(boolean h){held=h;} public static boolean visible(){return page;}}''',
'android/content/Intent.java': '''package android.content;
public class Intent {
 public static final int FLAG_RECEIVER_REGISTERED_ONLY=1;
 String event;
 String action;
 public String getAction(){return action;}
 public Intent(String action){this.action=action;assert action.equals("com.njda.carplay.broadcast") || action.endsWith("HINT_BACKGROUND");}
 public Intent setPackage(String p){assert p.equals("com.iflytek.cutefly.speechclient.hmi");return this;}
 public Intent addFlags(int f){assert f==1;return this;}
 public Intent putExtra(String k,String v){assert k.equals("notification");event=v;return this;}
}''',
'android/content/BroadcastReceiver.java': '''package android.content;
public abstract class BroadcastReceiver { public abstract void onReceive(Context c,Intent i); }''',
'android/content/Context.java': '''package android.content;
public class Context {
 public int requests,releases;
 public boolean pending,delayed,lateReceiver;
 public void dispatchWindow(){
  if(pending && (pm.state==0 || pm.state==1))hint=!foreground;
  pending=false;
 }
 public boolean failRelease,external,registered,paused,foreground,hint=true;
 public void sendOrderedBroadcast(Intent i,String perm,BroadcastReceiver end,Object h,int code,String data,Object extras){
  dispatchWindow();
  if(i.event.equals("foreground") || i.event.equals("background")){
   assert prefs.contains("voice_stock_hint");
   if(registered){
    boolean entering=i.event.equals("foreground");
    assert entering || !dev.univ.nyanui.NyanHome.held;
    if(pm.state==0 || pm.state==1){if(delayed)pending=true;else hint=!(entering && foreground);}
    foreground=entering;
   }
   if(lateReceiver)registered=true;
   end.onReceive(this,i);return;
  }
  assert prefs.contains("voice_stock_mic");
  if(registered && i.event.equals("mic_request") && (pm.state==0 || pm.state==1)){if(delayed)pending=true;else hint=!foreground;}
  if(i.event.equals("mic_request"))requests++;
  else {assert i.event.equals("mic_release");if(failRelease)throw new SecurityException();releases++;}
  // The final receiver also runs when SDKLoader has not registered yet.
  if(registered)paused=i.event.equals("mic_request");
  if(external)pm.state=2;
  end.onReceive(this,i);
 }
 public String list="other/.First:dev.univ.nyanplay/.VoiceService";
 public Context getContentResolver(){return this;}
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
 public android.content.pm.ServiceInfo serviceInfo=new android.content.pm.ServiceInfo();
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
class VoiceHints {static int calls;static void restored(Object c){calls++;}}
class PhoneWindowService {static boolean projecting;static boolean visible(){return projecting;}}
class PlaySettings {static final String PREFERENCES="test";}
class DeviceShell {
 static int writes,serviceWrites;
 static boolean keepBound,timeout,failRestore,policy,race,putError;
 static String service(Context c,String script){
  assert script.contains("settings --user 10") && !script.contains(" accessibility_enabled");
  serviceWrites++;
  if(failRestore)return "{\\"ok\\":false}";
  String before=c.list;
  String shim="exec 3>&1\\nid(){ echo 0; }\\nsettings(){ if [ \\"$3\\" = get ]; then echo \\"$LIST\\"; else echo \\"saved=$6\\" >&3; return $PUT; fi; }\\n";
  try{
   if(race)script=script.replace("now=$(", "LIST=$LIST:other/.New; now=$(");
   ProcessBuilder pb=new ProcessBuilder("sh","-c",shim+script);
   pb.environment().put("PUT",putError?"1":"0");
   pb.environment().put("LIST",before);
   Process proc=pb.start();
   String out=new String(proc.getInputStream().readAllBytes());
   assert proc.waitFor()==0;
   if(race){
    assert !out.contains("saved=") && out.contains("false");
    c.list+=":other/.New";
    return out.substring(out.indexOf("VOICE ")+6).trim();
   }
   assert putError || out.contains("VOICE");
   if(out.startsWith("saved="))c.list=out.substring(6,out.indexOf('\\n'));
   assert !before.equals(c.list):out;
   if(policy)c.pm.state=2;
   if(!keepBound)c.am.competing=c.list.contains("MyAccessibilityService");
   if(putError){assert !out.contains("VOICE");return "OUTPUT_UNCONFIRMED";}
   return timeout?"TIMEOUT":out.substring(out.indexOf("VOICE ")+6).trim();
  }catch(Exception e){throw new AssertionError(e);}
 }
 static boolean late,deny,resident,lost,noRoot;
 static String readData(Context c,String script,String header,int time,java.util.function.BooleanSupplier valid){
  assert !script.contains("force-stop") && !script.contains("--user current") && !script.contains("kill ");
  assert header.equals("VOICE");
  if(!valid.getAsBoolean())return "CANCELLED";
  if(noRoot)return "ROOT_REQUIRED";
  if(script.contains("settings --user"))return service(c,script);
  if(script.contains("pm ")){
   assert script.contains("--user 10 "+VoiceStock.PACKAGE+" ");
   assert c.prefs.contains(VoiceStock.ORIGINAL);
   writes++;
   if(deny)return "{\\"ok\\":false}";
   if(script.contains("disable-user")){
    assert c.requests>0;
    assert !c.am.competing && !c.list.contains("MyAccessibilityService");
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
   if(initial>=0){
    assert c.requests==2;
    c.failRelease=true;
    try{new VoiceStock(c).restore();throw new AssertionError();}
    catch(SecurityException expected){assert VoiceStock.hasRecovery(c.prefs);}
    c.failRelease=false;
   }
   new VoiceStock(c).restore();s.restore();
   assert c.releases==(initial>=0?1:0);
   assert c.pm.state==initial && DeviceShell.writes==(ours?2:0) && c.prefs.isEmpty();
  }
  Context c=new Context();VoiceStock s=new VoiceStock(c);
  DeviceShell.writes=0;
  long before=android.os.SystemClock.elapsedRealtime();
  c.external=true;
  try{s.take(()->true);throw new AssertionError();}
  catch(IOException expected){assert DeviceShell.writes==0 && !c.prefs.contains(VoiceStock.ORIGINAL);}
  s.restore();assert c.pm.state==2 && c.prefs.isEmpty();c.external=false;c.pm.state=0;
  // Upgrade from 38 with our own package journal and a resident PGS window.
  Context old=new Context();old.pm.state=3;old.registered=true;
  old.prefs.putInt(VoiceStock.ORIGINAL,0).putBoolean("voice_stock_mic",true);
  VoiceStock upgrade=new VoiceStock(old);
  upgrade.take(()->true);
  assert old.pm.state==3 && !old.hint && old.paused && DeviceShell.writes==2;
  upgrade.take(()->true);assert DeviceShell.writes==2;
  upgrade.restore();assert !dev.univ.nyanui.NyanHome.held && old.pm.state==0 && old.hint && !old.paused && old.prefs.isEmpty();
  for(boolean page:new boolean[]{true,false}){
   dev.univ.nyanui.NyanHome.page=page;PhoneWindowService.projecting=!page;
   upgrade.take(()->true);old.hint=true;old.foreground=false;upgrade.restore();assert !old.hint && old.prefs.isEmpty();
  }
  PhoneWindowService.projecting=false;
  old.pm.state=3;old.foreground=false;old.prefs.putBoolean("voice_stock_mic",true);
  DeviceShell.writes=0;upgrade.take(()->true);upgrade.restore();
  assert old.pm.state==3 && !old.foreground && DeviceShell.writes==0;
  Context delayed=new Context();delayed.registered=true;delayed.delayed=true;
  VoiceStock handoff=new VoiceStock(delayed);
  handoff.take(()->true);assert !delayed.hint;
  VoiceHintReceiver relay=new VoiceHintReceiver();
  android.content.Intent left=new android.content.Intent("dev.univ.nyanplay.HINT_BACKGROUND");
  dev.univ.nyanui.NyanHome.held=false; // cold shell, state comes from the journal
  relay.onReceive(delayed,left);assert dev.univ.nyanui.NyanHome.backgrounds==0;
  handoff.restore();delayed.dispatchWindow();assert delayed.hint;
  dev.univ.nyanui.NyanHome.page=true;
  relay.onReceive(delayed,left);assert dev.univ.nyanui.NyanHome.backgrounds==0;
  dev.univ.nyanui.NyanHome.page=false;
  PhoneWindowService.projecting=true;
  relay.onReceive(delayed,left);assert dev.univ.nyanui.NyanHome.backgrounds==0;
  PhoneWindowService.projecting=false;
  relay.onReceive(delayed,left);assert dev.univ.nyanui.NyanHome.backgrounds==1;
  Context late=new Context();late.delayed=true;late.lateReceiver=true;
  new VoiceStock(late).take(()->true);late.dispatchWindow();assert late.paused && late.foreground && !late.hint;
  PhoneWindowService.projecting=false;
  int beforeRestore=VoiceHints.calls;
  new VoiceStock(late).restore();
  new VoiceStock(late).restore();
  assert VoiceHints.calls==beforeRestore+1;
  PhoneWindowService.projecting=false;
  Context interrupted=new Context();interrupted.pm.state=3;
  interrupted.prefs.putInt(VoiceStock.ORIGINAL,0).putBoolean("voice_stock_mic",true);
  VoiceStock migration=new VoiceStock(interrupted);
  int[] calls={0};migration.take(()->++calls[0]==1);
  new VoiceStock(interrupted).restore();assert interrupted.pm.state==0 && interrupted.prefs.isEmpty();
  DeviceShell.writes=0;
  int[] checks={0};
  s.take(()->++checks[0]<=7); // Cancel after the journal commit, before any pm request.
  assert DeviceShell.writes==0 && c.prefs.contains(VoiceStock.ORIGINAL);
  new VoiceStock(c).restore();
  assert c.prefs.isEmpty() && android.os.SystemClock.elapsedRealtime()==before;
  checks[0]=0;
  // The transport can observe cancellation while waiting to dispatch the first write.
  try{s.take(()->++checks[0]<=8);throw new AssertionError();}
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
  assert !c.paused;
  c.registered=true;new VoiceStock(c).take(()->true);assert c.paused;
  c.paused=false; // persistent process restarted after activation
  s.take(()->true);assert c.paused;
  DeviceShell.resident=false;DeviceShell.deny=true;
  try{s.restore();throw new AssertionError();}catch(IOException expected){assert c.prefs.contains(VoiceStock.ORIGINAL);}
  assert !c.paused;
  DeviceShell.deny=false;s.restore();assert c.pm.state==0;
  assert DeviceShell.serviceWrites==0;
  String base=c.list+":"+VoiceStock.PACKAGE+"/.OtherService";
  for(String name:new String[]{".MyAccessibilityService",VoiceStock.PACKAGE+".MyAccessibilityService"}){
   String component=VoiceStock.PACKAGE+"/"+name;
   c.list=component+":"+base;c.am.competing=true;
   DeviceShell.race=true;
   try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==0;}
   DeviceShell.race=false;
   s.restore();assert c.list.equals(component+":"+base+":other/.New");
   c.list=component+":"+base;
   DeviceShell.putError=true;
   try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.list.equals(base);}
   DeviceShell.putError=false;
   assert VoiceStock.interrupted(c.prefs);
   new VoiceStock(c).restore();assert c.list.equals(base+":"+component);
   s.take(()->true);assert c.pm.state==3 && c.list.equals(base);
   c.list+=":other/.Added";
   DeviceShell.failRestore=true;
   try{s.restore();throw new AssertionError();}catch(IOException expected){assert c.pm.state==0 && VoiceStock.hasRecovery(c.prefs);}
   DeviceShell.failRestore=false;
   new VoiceStock(c).restore();s.restore();
   assert c.list.equals(base+":other/.Added:"+component) && c.prefs.isEmpty();
   DeviceShell.keepBound=true;
   try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==0;}
   DeviceShell.keepBound=false;
   new VoiceStock(c).restore();assert c.list.endsWith(component);
   DeviceShell.policy=true;
   try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==2;}
   DeviceShell.policy=false;
   s.restore();assert c.pm.state==2 && c.list.endsWith(component);
   DeviceShell.timeout=true;
   try{s.take(()->true);throw new AssertionError();}catch(IOException expected){assert c.pm.state==2;}
   DeviceShell.timeout=false;
   new VoiceStock(c).restore();assert c.pm.state==2 && c.list.endsWith(component);
   c.pm.state=0;
  }
  c.am.competing=false;c.list=base;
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
    subprocess.run(['javac', '-d', work, 'VoiceStock.java', 'VoiceHintReceiver.java', *Path(work).rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'dev.univ.nyanplay.StockTest'], check=True)
