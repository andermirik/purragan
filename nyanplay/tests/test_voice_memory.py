"""Exercise the actual service and its serial worker with a virtual UI clock, no Android or audio."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess


root = Path(__file__).resolve().parents[1]
stubs = {
    'android.Manifest': 'public class Manifest {public static class permission {public static final String RECORD_AUDIO="mic";}}',
    'android.content.pm.PackageManager': 'public class PackageManager {public static final int PERMISSION_GRANTED=0;}',
    'android.content.Intent': 'public class Intent {}',
    'android.content.Context': '''public class Context {
 public final SharedPreferences prefs=new SharedPreferences();
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
 public int checkSelfPermission(String name){return 0;}
 public int icon;
 public Context getApplicationInfo(){return this;}
 public <T>T getSystemService(Class<T> type){return type.cast(new android.app.NotificationManager());}
}''',
    'android.content.SharedPreferences': '''public class SharedPreferences extends java.util.concurrent.ConcurrentHashMap<String,Object>{
 public SharedPreferences edit(){return this;}
 public SharedPreferences putBoolean(String key,boolean value){put(key,value);return this;}
 public SharedPreferences putString(String key,String value){put(key,value);return this;}
 public boolean getBoolean(String key,boolean fallback){return (Boolean)getOrDefault(key,fallback);}
 public String getString(String key,String fallback){return (String)getOrDefault(key,fallback);}
 public boolean contains(String key){return containsKey(key);}
 public SharedPreferences remove(String key){super.remove(key);return this;}
 public void apply(){}
}''',
    'android.app.Notification': '''public class Notification {
 public static class Builder {
  public Builder(android.content.Context c,String id){}
  public Builder setSmallIcon(int icon){return this;}
  public Builder setContentTitle(String title){return this;}
  public Builder setContentText(String text){return this;}
  public Notification build(){return new Notification();}
 }
}''',
    'android.app.NotificationChannel': 'public class NotificationChannel {public NotificationChannel(String id,String name,int importance){}}',
    'android.app.NotificationManager': '''public class NotificationManager {
 public static final int IMPORTANCE_LOW=2;
 public void createNotificationChannel(NotificationChannel channel){}
}''',
    'android.accessibilityservice.AccessibilityServiceInfo': '''public class AccessibilityServiceInfo {
 public static final int FLAG_REQUEST_FILTER_KEY_EVENTS=32;
 public int flags;
}''',
    'android.accessibilityservice.AccessibilityService': '''public abstract class AccessibilityService extends android.content.Context {
 private final AccessibilityServiceInfo info=new AccessibilityServiceInfo();
 public AccessibilityServiceInfo getServiceInfo(){return info;}
 public void setServiceInfo(AccessibilityServiceInfo info){}
 protected void onServiceConnected(){}
 protected abstract boolean onKeyEvent(android.view.KeyEvent event);
 public abstract void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent event);
 public abstract void onInterrupt();
 public boolean onUnbind(android.content.Intent intent){return false;}
 public void onDestroy(){}
 public void startForeground(int id,android.app.Notification n){}
 public void stopForeground(boolean remove){}
}''',
    'android.view.accessibility.AccessibilityEvent': 'public class AccessibilityEvent {}',
    'android.view.KeyEvent': '''public class KeyEvent {
 final int action;
 public KeyEvent(int action){this.action=action;}
 public int getKeyCode(){return 231;}
 public int getAction(){return action;}
 public int getRepeatCount(){return 0;}
}''',
    'android.util.Log': 'public class Log {public static int w(String k,String s){return 0;}}',
    'android.os.Build': 'public class Build {public static final String FINGERPRINT="test-hu";}',
    'android.os.SystemClock': '''public class SystemClock {
 public static long elapsedRealtime(){return Handler.now;}
 public static void sleep(long t){throw new AssertionError("Unexpected sleep");}
}''',
    'android.os.Looper': 'public class Looper {public static Looper getMainLooper(){return new Looper();}}',
    'android.os.Handler': '''public class Handler {
 public static long now=1000;
 private static final java.util.TreeMap<Long,java.util.List<Runnable>> work=new java.util.TreeMap<>();
 public Handler(Looper looper){}
 public boolean post(Runnable r){return postDelayed(r,0);}
 public boolean postDelayed(Runnable r,long delay){
  synchronized(work){work.computeIfAbsent(now+delay,k->new java.util.ArrayList<>()).add(r);}
  return true;
 }
 public void removeCallbacks(Runnable r){
  synchronized(work){for(java.util.List<Runnable> tasks:work.values())tasks.removeIf(t->t==r);}
 }
 public static boolean dispatch(){
  Runnable next;
  synchronized(work){
   while(!work.isEmpty() && work.firstEntry().getValue().isEmpty())work.pollFirstEntry();
   if(work.isEmpty() || work.firstKey()>now)return false;
   next=work.firstEntry().getValue().remove(0);
  }
  next.run();return true;
 }
}''',
    'dev.univ.nyanplay.MemoryTest': '''import android.content.Context;
import android.os.Handler;
import android.view.KeyEvent;
import java.io.*;
import java.util.concurrent.*;
import java.util.function.*;

class PlaySettings {static final String PREFERENCES="test";}
class VoiceStock {
 static final String ORIGINAL="original";
 VoiceStock(Context c){}
 boolean take(BooleanSupplier valid){assert valid.getAsBoolean();return false;}
 void restore(){}
}
class VoicePack {
 static boolean busy;
 static Object catalog(Context c){return new Object();}
}
class VoiceEngine {
 static int opens,closes;
 static boolean fail;
 final VoiceEngine asr=this,nlu=this;
 final File signal=new File("signal");
 private boolean closed;
 VoiceEngine(Object files){
  if(fail)throw new OutOfMemoryError("Simulated preload failure");
  assert opens==closes;opens++;
 }
 void close(){assert !closed;closed=true;closes++;}
 void reset(){assert !closed;}
 String recognize(short[] pcm){assert !closed;return "согрей руль";}
 String accept(String text){assert !closed;return "wheel:on";}
 File prompt(String text){throw new AssertionError();}
}
class VoiceAudio {
 static int requests,records;
 static CountDownLatch recording,resume;
 VoiceAudio(Context app,BooleanSupplier valid,Runnable lost){}
 boolean request(){requests++;return true;}
 short[] record(VoiceEngine asr,Consumer<Float> meter)throws Exception{
  records++;
  if(recording!=null){
   recording.countDown();
   assert resume.await(5,TimeUnit.SECONDS);
  }
  return new short[]{1};
 }
 void play(File file){}
 void release(){}
}
class VoiceIsland {
 VoiceIsland(Context c){}
 void message(String text){}
 void level(float sample){}
 void listening(){}
 void processing(){}
 void result(String packet,String text){}
 void hide(){}
}
class CarServiceAdapter implements AutoCloseable {
 static CarServiceAdapter open(Context c,Runnable listener){return new CarServiceAdapter();}
 public void close(){}
}
class VoiceActions {
 static int calls;
 static String run(Context c,CarServiceAdapter car,String packet,BooleanSupplier valid){
  assert valid.getAsBoolean() && packet.equals("wheel:on");calls++;return "OK";
 }
}

public class MemoryTest {
 static ExecutorService worker;
 static volatile Throwable failure;
 static void advance(long ms)throws Exception{
  Handler.now+=ms;
  // Real worker barrier, alternating with UI callbacks until both queues settle.
  do{worker.submit(()->{}).get(5,TimeUnit.SECONDS);}while(Handler.dispatch());
  if(failure!=null)throw new AssertionError(failure);
 }
 static void key(VoiceService s){
  assert s.onKeyEvent(new KeyEvent(0));
  assert s.onKeyEvent(new KeyEvent(1));
 }
 static void setKeep(VoiceService s,boolean enabled){
  s.prefs.edit().putBoolean(VoiceService.KEEP,enabled).apply();
  VoiceService.memoryChanged();
 }
 static void keep(VoiceService s,boolean enabled)throws Exception{
  setKeep(s,enabled);
  advance(0);
 }
 static void check(int opened,int closed,int records,int calls){
  assert VoiceEngine.opens==opened && VoiceEngine.closes==closed:
      "Expected "+opened+"/"+closed+" opens/closes, got "+VoiceEngine.opens+"/"+VoiceEngine.closes;
  assert VoiceAudio.records==records && VoiceAudio.requests==records:"Unexpected microphone or focus request";
  assert VoiceActions.calls==calls:"Unexpected action count";
 }
 static void test()throws Exception{
  VoiceService s=new VoiceService();
  s.onServiceConnected();advance(0);
  check(0,0,0,0);
  VoiceService.enable(s);advance(0);
  key(s);advance(0); // First physical press verifies the binding without recording.
  advance(59999);check(1,0,0,0);
  advance(1);check(1,1,0,0);
  keep(s,true);check(2,1,0,0); // An already unloaded engine warms up immediately.
  keep(s,true);advance(120000);check(2,1,0,0);
  key(s);advance(0);advance(120000);check(2,1,1,1);
  // The UI can reschedule idle while a previous timer has already dispatched to a busy worker.
  keep(s,false);
  CountDownLatch resume=new CountDownLatch(1);
  Future<Boolean> paused=worker.submit(()->resume.await(5,TimeUnit.SECONDS));
  Handler.now+=60000;
  assert Handler.dispatch();
  setKeep(s,true);setKeep(s,false);resume.countDown();
  assert paused.get();
  advance(59000);check(2,1,1,1);
  key(s);advance(0); // A command resets the original timer.
  advance(59999);check(2,1,2,2);
  advance(1);check(2,2,2,2);

  VoiceAudio.recording=new CountDownLatch(1);
  VoiceAudio.resume=new CountDownLatch(1);
  key(s);
  assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  key(s); // Cancel while the microphone still owns the worker.
  VoiceAudio.resume.countDown();advance(0);
  VoiceAudio.recording=null;
  advance(59999);check(3,2,3,2);
  advance(1);check(3,3,3,2);

  keep(s,true);check(4,3,3,2);
  VoiceService restarted=new VoiceService();
  restarted.prefs.putAll(s.prefs); // Simulate persistence before process death.
  VoiceService.off(s,"");advance(0);check(4,4,3,2);
  keep(s,true);advance(120000);check(4,4,3,2);
  s.onDestroy();advance(0);
  restarted.onServiceConnected();advance(0);
  advance(120000);check(5,4,3,2);
  restarted.onUnbind(new android.content.Intent());advance(0);check(5,5,3,2);
  restarted.onDestroy();advance(120000);check(5,5,3,2);

  VoiceService cold=new VoiceService();
  cold.onServiceConnected();VoiceService.enable(cold);advance(0);
  key(cold);advance(0);advance(60000);check(6,6,3,2);
  VoiceEngine.fail=true;
  keep(cold,true);
  assert !VoiceService.enabled(cold):"Should return to the stock assistant after failed preload";
  cold.onDestroy();advance(0);check(6,6,3,2);
  System.out.println("OK voice memory: idle, warm-up, command, cancel, disable, restart, disconnect");
 }
 public static void main(String[] args)throws Exception{
  java.lang.reflect.Field field=VoiceService.class.getDeclaredField("worker");
  field.setAccessible(true);
  worker=(ExecutorService)field.get(null);
  Thread.setDefaultUncaughtExceptionHandler((thread,error)->{failure=error;error.printStackTrace();});
  try{test();}finally{worker.shutdownNow();}
 }
}'''
}

with TemporaryDirectory() as work:
    for name, body in stubs.items():
        package, _, cls = name.rpartition('.')
        path = Path(work, *package.split('.'), cls + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f'package {package};\n{body}')
    subprocess.run(['javac', '-encoding', 'UTF-8', '-cp', work, '-d', work, root / 'VoiceService.java',
                    root / 'VoiceControl.java', *Path(work).rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'dev.univ.nyanplay.MemoryTest'], check=True, timeout=30)
