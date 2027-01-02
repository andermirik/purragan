"""Exercise the actual service and its serial worker with a virtual UI clock, no Android or audio."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess


root = Path(__file__).resolve().parents[1]
stubs = {
    'android.Manifest': 'public class Manifest {public static class permission {public static final String RECORD_AUDIO="mic";}}',
    'android.content.pm.PackageManager': 'public class PackageManager {public static final int PERMISSION_GRANTED=0;}',
    'dev.univ.nyanui.NyanHome': 'public class NyanHome {public static final String CHATGPT="dev.fio.livi.CHATGPT",CALL_SHORTCUT="dev.fio.livi.CALL_SHORTCUT",HANDOFF_SESSION="handoff_session";}',
    'android.content.Intent': 'public class Intent {String action,mode;boolean back;long session;public Intent(){} public Intent(String action){this.action=action;} public Intent setPackage(String p){assert p.equals("dev.fio.livi");return this;}public Intent putExtra(String k,boolean b){assert k.equals("dashboard");back=b;return this;}public Intent putExtra(String k,String s){assert k.equals("mode");mode=s;return this;}public Intent putExtra(String k,long n){assert k.equals("handoff_session");session=n;return this;}}',
    'android.content.ActivityNotFoundException': 'public class ActivityNotFoundException extends RuntimeException {}',
    'android.provider.Settings': 'public class Settings {public static final String ACTION_ACCESSIBILITY_SETTINGS="access";}',
    'android.view.View': '''public class View {
 public static final int VISIBLE=0,GONE=8;
 public int visibility;
 public View parent;
 public boolean enabled=true;
 public java.util.function.Consumer<View> click;
 public void setOnClickListener(java.util.function.Consumer<View> listener){click=listener;}
 public void setEnabled(boolean on){enabled=on;}
 public boolean isEnabled(){return enabled;}
 public void setAlpha(float value){}
 public void setContentDescription(String title){}
 public void setVisibility(int value){visibility=value;}
 public View getParent(){return parent;}
 public void tap(){assert enabled && visibility==VISIBLE;click.accept(this);}
}''',
    'android.widget.LinearLayout': 'public class LinearLayout extends android.view.View {}',
    'android.widget.Switch': '''public class Switch extends android.view.View {
 public Switch(Object host){}
 public boolean checked;public void setChecked(boolean value){checked=value;}public void toggle(){checked=!checked;}public boolean isChecked(){return checked;}
}''',
    'android.widget.TextView': '''public class TextView extends android.view.View {
 public String text="";
 public void setText(String value){text=value;}
 public String getText(){return text;}
}''',
    'dev.univ.nyanui.NyanDialog': '''public class NyanDialog {
 public static String title,message,action;
 public static Runnable confirm;
 public NyanDialog(Object host,String heading,String body){title=heading;message=body;}
 public void action(String name,boolean primary,Runnable task){if(primary){action=name;confirm=task;}}
 public void show(){}
 public void dismiss(){}
}''',
    'android.content.Context': '''public class Context {
 public int chats;public boolean back;public String lastAction,lastMode;public long lastSession;
 public void sendBroadcast(Intent i,String p){assert (i.action.equals("dev.fio.livi.CHATGPT") || i.action.equals("dev.fio.livi.CALL_SHORTCUT")) && p.equals("dev.fio.livi.NYAN_CONTROL");chats++;back=i.back;lastAction=i.action;lastMode=i.mode;lastSession=i.session;}
 public final SharedPreferences prefs=new SharedPreferences();
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
 public volatile int micPermission;
 public int checkSelfPermission(String name){return micPermission;}
 public int icon;
 public Context getApplicationInfo(){return this;}
 public <T>T getSystemService(Class<T> type){return type.cast(new android.app.NotificationManager());}
}''',
    'android.content.SharedPreferences': '''public class SharedPreferences extends java.util.concurrent.ConcurrentHashMap<String,Object>{
 public int getInt(String key,int fallback){return (Integer)getOrDefault(key,fallback);}
 public SharedPreferences edit(){return this;}
 public SharedPreferences putBoolean(String key,boolean value){put(key,value);return this;}
 public SharedPreferences putInt(String key,int value){put(key,value);return this;}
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
 public boolean noInfo,failFilter;
 public AccessibilityServiceInfo getServiceInfo(){return noInfo?null:info;}
 public void setServiceInfo(AccessibilityServiceInfo info){if(failFilter)throw new IllegalStateException();}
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
 public static final int ACTION_DOWN=0,ACTION_UP=1;
 public long getEventTime(){return down;}
 final int action;
 private static long time;
 private final long down;
 public KeyEvent(int action){this.action=action;down=action==0?++time:time;}
 public long getDownTime(){return down;}
 public boolean canceled; public boolean isCanceled(){return canceled;}
 public int getKeyCode(){return 231;}
 public int getAction(){return action;}
 public int getRepeatCount(){return 0;}
}''',
    'android.util.Log': 'public class Log {public static int i(String k,String s){return 0;}public static int w(String k,String s){return 0;}}',
    'android.os.Build': 'public class Build {public static final String FINGERPRINT="test-hu";}',
    'android.os.SystemClock': '''public class SystemClock {
 public static long elapsedRealtime(){return Handler.now;}
 public static Runnable onRetry;
 public static void sleep(long t){Handler.now+=t;if(t==200 && onRetry!=null)onRetry.run();}
}''',
    'android.os.Looper': 'public class Looper {public static Looper getMainLooper(){return new Looper();}}',
    'android.os.Handler': '''public class Handler {
 public static volatile long now=1000;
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
import android.view.View;
import android.widget.*;
import dev.univ.nyanui.NyanDialog;
import java.io.*;
import java.util.concurrent.*;
import java.util.function.*;

class PhoneWindowService {static boolean showing;static long epoch=1,session=0;static boolean visible(){return showing;}static long projectionEpoch(){return epoch;}static long handoffSession(){return session;}}
class PlaySettings extends Context {
 static final String PREFERENCES="test";
 int visits;
 void openVoiceUpdates(){visits++;}
 final LinearLayout toggle=new LinearLayout();
 final java.util.List<TextView> rows=new java.util.ArrayList<>();
 TextView state;
 LinearLayout switchRow(String title,boolean on,Switch control){return title.startsWith("ChatGPT")?new LinearLayout():toggle;}
 TextView musicHint,holdNote;
 TextView note(String text){
  TextView v=new TextView();v.setText(text);if(text.isEmpty())musicHint=v;if(text.startsWith("Короткое нажатие")||text.startsWith("Удерживайте")||text.startsWith("Открытие ChatGPT"))holdNote=v;if(!rows.isEmpty() && rows.size()==2)state=v;return v;
 }
 TextView row(String name,String value,Runnable tap){
  TextView v=new TextView();v.setText(value);v.parent=new LinearLayout();
  v.parent.setOnClickListener(view->tap.run());rows.add(v);return v;
 }
 interface Choice{void pick(int index);}
 Choice holdChoice;int holdSelected;String[] holdLabels;
 LinearLayout segments(String[] options,int selected,Choice change){holdLabels=options;holdSelected=selected;holdChoice=change;return new LinearLayout();}
 void section(String title){}
 boolean pauseShown;
 void voiceDucking(){pauseShown=true;}
 LinearLayout toggle(String title,String key,boolean fallback){
  if(key.equals(VoiceService.PAUSE)){assert !fallback;pauseShown=true;}return new LinearLayout();
 }
 void requestPermissions(String[] names,int code){throw new AssertionError();}
 void startActivity(android.content.Intent intent){throw new AssertionError();}
}
class ReceiverInstaller {static boolean ready;static boolean installed(Context c){return ready;}}
class VoiceStock {
 static int refreshes;
 void refreshMic(){refreshes++;}
 static final String ORIGINAL="original";
 static boolean hasRecovery(android.content.SharedPreferences prefs){return prefs.contains(ORIGINAL)||prefs.contains("service");}
 static boolean interrupted(android.content.SharedPreferences prefs){return prefs.contains("service");}
 static int takes,restores;
 static boolean failRestore;
 static Runnable afterTake;
 final Context app;
 VoiceStock(Context c){app=c;}
 boolean take(BooleanSupplier valid){
  assert valid.getAsBoolean();takes++;
  if(afterTake!=null)afterTake.run();
  return true;
 }
 void restore()throws IOException{
  restores++;
  if(failRestore)throw new IOException();
  app.prefs.remove(ORIGINAL).remove("service");
 }
}
class VoiceFiles {
 File root=new File(".");
 long bytes;
 boolean installed;
 long missing(){return bytes;}
 boolean partial(){return installed;}
}
class VoicePack {
 static final VoiceFiles files=new VoiceFiles();
 static boolean busy;
 static int checks,downloads,deletions;
 static String status="";
 static boolean ready(Context c){checks++;return files.missing()==0;}
 static VoiceFiles catalog(Context c)throws IOException{return files;}
 static void change(Context host,boolean remove){if(remove)deletions++;else downloads++;}
 static void cancel(){busy=false;}
}
class VoiceEngine {
 static int opens,closes;
 static boolean fail,incomplete;
 static final java.util.Queue<String> packets=new java.util.ArrayDeque<>();
 static int asrCalls,selections;
 final VoiceEngine asr=this,nlu=this;
 final File signal=new File("signal");
 private boolean closed;
 static volatile CountDownLatch blockedLoad;
 VoiceEngine(Object files){
  if(Thread.currentThread().getName().equals("voice-model-load")){
   if(blockedLoad!=null)try{assert blockedLoad.await(5,TimeUnit.SECONDS);}
   catch(InterruptedException e){throw new AssertionError(e);}
  }
  if(incomplete){VoicePack.files.bytes=1603299;throw new IllegalStateException("Damaged part");}
  if(fail)throw new OutOfMemoryError("Simulated preload failure");
  assert opens==closes;opens++;
 }
 void close(){assert !closed;closed=true;closes++;}
 void reset(){assert !closed;}
 String recognize(short[] pcm){assert !closed;asrCalls++;if(VoiceAudio.tapWhen==5)VoiceAudio.call=true;return "согрей руль";}
 String accept(String text){assert !closed;if(VoiceAudio.tapWhen==7)VoiceAudio.call=true;return packets.isEmpty()?"wheel:on":packets.remove();}
 String[] choices(){return new String[]{"Да","Нет"};}
 static String target="wheel:on";
 boolean skipped(){return false;}
 String pendingTarget(){return target;}
 String select(int i){selections++;return i==0?"wheel:on":"cancel";}
 File prompt(String text){return new File("prompt");}
}
class HfpDsp {
 static int choice(android.content.Context c){return 0;} static boolean pending(android.content.Context c){return false;}
 static int updates;
 static void update(Context c,boolean active,BooleanSupplier valid){
  updates++;
  assert !active || !VoiceAudio.call || !valid.getAsBoolean():"DSP during call";
 }
}
class VoiceAudio {
 static final String LIMIT_REACHED="limit";
 static int invalid,switches;
 boolean broken;
 String inputError(){return broken?"Нет сигнала":null;}
 String signal(){return "test";}
 void retryInput(){switches++;}
 static boolean call;
 boolean available(){return !call;}
 static int requests,records;
 static CountDownLatch recording,resume;
 static int tapWhen,signals,prompts;
 static boolean failFocus;
 static int denials;
 final Runnable lost;
 static boolean lastPause;
 VoiceAudio(Context app,Runnable lost,boolean pause){this.lost=lost;lastPause=pause;}
 static final String DENIED="denied";
 String request(){requests++;if(tapWhen==6)VoiceAudio.call=true;if(failFocus)throw new IllegalStateException();if(denials>0){denials--;return DENIED;}return null;}
 long pressed;
 short[] record(java.util.concurrent.Callable<VoiceEngine> decoder,Runnable ready,Consumer<Float> meter,BooleanSupplier waiting,boolean command,boolean retryStart)throws Exception{
  ready.run();records++;
  if(VoiceEngine.blockedLoad!=null){
   assert decoder.call()==null;
   recording.countDown();
   assert resume.await(5,TimeUnit.SECONDS);
   assert !waiting.getAsBoolean();
   return null;
  }
  while(decoder.call()==null)Thread.yield();
  broken=invalid>0;
  if(broken){invalid--;return null;}
  if(tapWhen==4)MicSession.bluetooth(true);
  if(tapWhen==3)lost.run(); // UI cancellation is queued behind this worker.
  if(tapWhen==2 && VoiceIsland.choice!=null){
   VoiceIsland.choice.accept(0);VoiceIsland.choice.accept(1);
   assert !waiting.getAsBoolean();
  }
  if(recording!=null){
   recording.countDown();
   assert resume.await(5,TimeUnit.SECONDS);
  }
  return new short[]{1};
 }
 void play(File file,BooleanSupplier waiting){
  if(file.getName().equals("signal")){assert waiting.getAsBoolean();signals++;return;}
  prompts++;
  if(tapWhen==1){
   VoiceIsland.choice.accept(0);VoiceIsland.choice.accept(1);
   assert !waiting.getAsBoolean();
  }
 }
 boolean speak(VoiceEngine source,String text,BooleanSupplier waiting){
  play(source.prompt(text),waiting);return true;
 }
 void release(){}
}
class VoiceIsland {
 static volatile IntConsumer choice;
 static int questions,messages,hides;
 static boolean visible=true;
 VoiceIsland(Context c){}
 static int logos,processings,listenings;
 static final long HANDOFF_MS=1330;
 void chatGPT(){logos++;}
 void handoff(){logos++;}
 boolean message(String text){messages++;return visible;}
 boolean question(String text,boolean retry,String[] choices,IntConsumer select,boolean speech){
  if(retry){
   assert choice!=null;choice.accept(0);
  }
  questions++;choice=select;return visible;
 }
 void level(float sample){}
 void listening(){listenings++;}
 void processing(){processings++;}
 static volatile String preview;
 void pending(String packet){preview=packet;}
 static int partials;
 void result(String packet,String text,boolean partial,java.util.Map<String,Number> samples){
  if(partial){partials++;assert packet.equals("wheel:on");return;}
  assert (packet.equals("wheel:off") || packet.equals("recall:2")) && text.equals("OK");}
 void hide(){hides++;}
}
class CarServiceAdapter implements AutoCloseable {
 static int opens;
 static CarServiceAdapter open(Context c,Runnable listener){opens++;return new CarServiceAdapter();}
 public void close(){}
}
class VoiceActions {
 static int calls;
 static String unavailable(String packet){return packet.equals("roof:open")?"Шторка":null;}
 static final class Result {boolean partial;java.util.Map<String,Number> samples;String outcome="OK",packet="wheel:off";}
 static Result dispatch(Context c,CarServiceAdapter car,String packet,BooleanSupplier valid){
  if(VoiceAudio.tapWhen==8){
   assert VoiceIsland.preview==null:"unexpected intermediate card";
  }
  Result result=new Result();
  if(VoiceAudio.tapWhen==8){
   VoiceAudio.call=true;
   assert !valid.getAsBoolean():"call while waiting for vehicle";
   return result;
  }
  if(packet.equals("wheel:on roof:open")){
   calls++;result.packet="wheel:on";result.partial=true;return result;
  }
  if(packet.equals("recall:2")){
   assert valid.getAsBoolean() && car==null;
   calls++;result.packet=packet;return result;
  }
  assert valid.getAsBoolean() && packet.equals("wheel:on");calls++;return result;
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
 static void dialog(VoiceService s,int tap,String... packets)throws Exception{
  VoiceIsland.choice=null;
  VoiceIsland.preview=null;VoiceAudio.tapWhen=tap;
  VoiceEngine.packets.addAll(java.util.Arrays.asList(packets));
  key(s);
  Future<?> done=worker.submit(()->{});
  long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
  while(!done.isDone() && System.nanoTime()<deadline){
   if(!Handler.dispatch())Thread.sleep(1);
  }
  assert done.isDone();
  advance(0);
  assert VoiceEngine.packets.isEmpty();
 }
 static void setKeep(VoiceService s,boolean enabled){
  s.prefs.edit().putBoolean(VoiceService.KEEP,enabled).apply();
  VoiceService.memoryChanged();
 }
 static void keep(VoiceService s,boolean enabled)throws Exception{
  setKeep(s,enabled);
  advance(0);
  long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
  while(enabled && VoiceService.enabled(s) && VoiceEngine.opens==VoiceEngine.closes && System.nanoTime()<until){
   advance(0);Thread.yield();
  }
 }
 static void check(int opened,int closed,int records,int calls){
  assert VoiceEngine.opens==opened && VoiceEngine.closes==closed:
      "Expected "+opened+"/"+closed+" opens/closes, got "+VoiceEngine.opens+"/"+VoiceEngine.closes;
  assert VoiceAudio.records==records && VoiceAudio.requests==records:"Unexpected microphone or focus request";
  assert VoiceActions.calls==calls:"Unexpected action count";
 }
 static void accessLoss()throws Exception{
  VoiceService s=new VoiceService();
  s.onServiceConnected();
  int taken=VoiceStock.takes,records=VoiceAudio.records;
  VoiceService.enable(s);
  worker.submit(()->{}).get(5,TimeUnit.SECONDS); // Models ready, UI callback pending.
  s.micPermission=-1;advance(0);
  assert !VoiceService.enabled(s) && VoiceStock.takes==taken:"Permission lost during warm-up";
  s.micPermission=0;
  int opened=VoiceEngine.opens;
  VoiceService.enable(s);VoiceService.enable(s);advance(0);
  assert VoiceEngine.opens==opened+1;
  s.micPermission=-1;key(s);advance(0);
  assert !VoiceService.enabled(s) && VoiceStock.takes==taken:"Permission lost while awaiting verification";
  s.micPermission=0;
  VoiceService.enable(s);advance(0);
  int restored=VoiceStock.restores;
  VoiceStock.afterTake=()->s.micPermission=-1;
  key(s);advance(0);VoiceStock.afterTake=null;
  assert !VoiceService.enabled(s) && VoiceStock.takes==taken+1 && VoiceStock.restores==restored+1;
  assert !s.onKeyEvent(new KeyEvent(0)) && VoiceAudio.records==records;
  s.micPermission=0;
  VoiceService.enable(s);advance(0);key(s);advance(0);
  for(boolean missing:new boolean[]{true,false}){
   VoiceService rebound=new VoiceService();
   rebound.prefs.putAll(s.prefs); // Previously verified, with a new accessibility binding.
   rebound.noInfo=missing;rebound.failFilter=!missing;
   rebound.onServiceConnected();advance(0);
   assert !VoiceService.enabled(rebound) && VoiceStock.takes==taken+2:"Missing key filter with verified firmware";
   rebound.onDestroy();advance(0);
  }
  s.onServiceConnected();advance(0);
  assert VoiceService.enabled(s) && VoiceStock.takes==taken+3;
  s.failFilter=true;
  restored=VoiceStock.restores;
  VoiceService.off(s,"");advance(0);
  assert !VoiceService.enabled(s) && VoiceStock.restores==restored+1;
  assert VoiceEngine.opens==VoiceEngine.closes && VoiceAudio.records==records;
  s.onDestroy();advance(0);
 }
 static void migration()throws Exception{
  VoicePack.files.bytes=150000;
  int checks=VoicePack.checks;
  VoiceService disabled=new VoiceService();
  VoiceService.sync(disabled);disabled.onServiceConnected();disabled.onDestroy();advance(0);
  assert VoicePack.checks==checks:"Disabled assistant opened the model catalog";
  for(boolean bindFirst:new boolean[]{false,true}){
   VoiceService s=new VoiceService();
   s.prefs.putBoolean(VoiceService.ENABLED,true).putString("voice_key_build",android.os.Build.FINGERPRINT)
          .putBoolean(VoiceService.KEEP,false).putBoolean(VoiceService.SPEECH,false).putBoolean(VoiceService.SOUND,false);
   s.prefs.put(VoiceStock.ORIGINAL,0);
   s.getServiceInfo().flags=android.accessibilityservice.AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
   int opened=VoiceEngine.opens,taken=VoiceStock.takes,restored=VoiceStock.restores;
   VoiceStock.failRestore=bindFirst;
   if(bindFirst)s.onServiceConnected();
   else VoiceService.sync(s); // MY_PACKAGE_REPLACED, before Android rebinds the key service.
   assert !VoiceService.enabled(s):"Missing parts left the assistant enabled";
   if(!bindFirst)s.onServiceConnected();
   advance(0);
   assert !s.prefs.contains("voice_key_build") && s.getServiceInfo().flags==0;
   assert !s.onKeyEvent(new KeyEvent(0)) && VoiceStock.restores==restored+1;
   assert VoiceService.recovering(s)==bindFirst;
   if(bindFirst){
    assert VoiceService.label().contains("Не удалось вернуть iFlytek");
    VoiceStock.failRestore=false;VoiceService.off(s,"");advance(0);
    assert !VoiceService.recovering(s);
   }
   VoiceService.enable(s);advance(0); // A delayed permission result cannot arm an incomplete pack.
   assert !VoiceService.enabled(s) && VoiceEngine.opens==opened && VoiceStock.takes==taken;
   assert !s.prefs.getBoolean(VoiceService.KEEP,true) && !s.prefs.getBoolean(VoiceService.SPEECH,true)
          && !s.prefs.getBoolean(VoiceService.SOUND,true);
   VoicePack.files.bytes=0;
   VoiceService.sync(s);advance(15000);
   assert !VoiceService.enabled(s) && VoiceEngine.opens==opened;
   VoiceService.enable(s);advance(0);
   assert VoiceService.enabled(s) && VoiceEngine.opens==opened+1 && VoiceStock.takes==taken;
   key(s);advance(0);assert VoiceStock.takes==taken+1;
   VoiceService.off(s,"");advance(0);s.onDestroy();advance(0);
   VoicePack.files.bytes=150000;
  }
  VoicePack.files.bytes=0;
  VoiceService repaired=new VoiceService();
  repaired.onServiceConnected();
  VoiceEngine.incomplete=true;
  VoiceService.enable(repaired);advance(0);
  assert !VoiceService.enabled(repaired) && VoicePack.files.bytes==1603299;
  VoiceEngine.incomplete=false;
  VoicePack.files.bytes=0;
  assert VoiceService.label().isEmpty():"Stale failure after repair";
  repaired.onDestroy();advance(0);
  assert VoicePack.downloads==0 && VoicePack.deletions==0;
 }
 static void settings()throws Exception{
  PlaySettings host=new PlaySettings();
  VoicePack.files.bytes=286400000;
  VoiceSettings.Updates updates=new VoiceSettings.Updates(host);
  ReceiverInstaller.ready=false;
  VoiceSettings page=new VoiceSettings(host);assert host.pauseShown;
  assert host.holdSelected==0 && java.util.Arrays.equals(host.holdLabels,new String[]{"Выкл.","Открыть GPT","Голос ChatGPT","Звонок Dot"});
  host.holdChoice.pick(3);assert VoiceService.holdMode(host)==3 && !host.prefs.getBoolean(VoiceService.GPT,true);
  assert host.holdNote.text.contains("Call Dot") && host.holdNote.text.contains("test103");
  ReceiverInstaller.ready=true;page.resume();assert !host.holdNote.text.contains("test103");
  host.holdChoice.pick(1);assert VoiceService.holdMode(host)==1 && host.prefs.getBoolean(VoiceService.GPT,false);
  host.holdChoice.pick(0);assert VoiceService.holdMode(host)==0 && !host.prefs.getBoolean(VoiceService.GPT,true);
  ReceiverInstaller.ready=true;page.resume();
  assert host.rows.size()==3:"duplicate package entry";
  TextView recover=host.rows.get(2),download=host.rows.get(0),discard=host.rows.get(1);
  host.toggle.tap();
  assert host.visits==1 && VoicePack.downloads==0;
  assert download.text.startsWith("Скачать") && !VoiceService.enabled(host);
  VoicePack.files.installed=true;VoicePack.files.bytes=153120;
  page.refresh();updates.refresh();
  assert download.text.equals("Докачать · 0,15 МБ"):download.text;
  download.parent.tap();
  assert NyanDialog.action.equals("Докачать") && NyanDialog.message.contains("0,15 МБ");
  assert VoicePack.downloads==0;
  // Another page removed the old pack after the small update was offered.
  VoicePack.files.bytes=288000792;VoicePack.files.installed=false;
  NyanDialog.confirm.run();
  assert VoicePack.downloads==0 && NyanDialog.action.equals("Скачать") && NyanDialog.message.contains("288,00 МБ");
  VoicePack.files.bytes=153120;VoicePack.files.installed=true;
  NyanDialog.confirm.run();assert VoicePack.downloads==1 && !VoiceService.enabled(host);
  assert discard.text.contains("все");
  discard.parent.tap();assert NyanDialog.title.contains("все") && VoicePack.deletions==0;
  NyanDialog.confirm.run();assert VoicePack.deletions==1;

  host.micPermission=-1;page.permissionResult(); // stale local warning
  host.prefs.putBoolean(VoiceService.ENABLED,true);host.prefs.put(VoiceStock.ORIGINAL,0);
  VoiceStock.failRestore=true;
  CountDownLatch resume=new CountDownLatch(1);
  Future<Boolean> blocked=worker.submit(()->resume.await(5,TimeUnit.SECONDS));
  VoiceService.sync(host);page.refresh();updates.refresh();
  assert VoiceService.restoring() && !host.toggle.enabled && !download.parent.enabled;
  assert discard.parent.visibility==View.GONE || !discard.parent.enabled;
  resume.countDown();assert blocked.get();advance(0);page.refresh();updates.refresh();
  assert !VoiceService.restoring() && host.state.text.contains("Не удалось вернуть iFlytek");
  assert !host.toggle.enabled && recover.parent.visibility==View.VISIBLE;
  VoiceStock.failRestore=false;recover.parent.tap();advance(0);page.refresh();updates.refresh();
  assert recover.parent.visibility==View.GONE && download.parent.enabled;
  VoicePack.files.bytes=0;page.refresh();updates.refresh();
  assert !VoiceService.enabled(host) && host.toggle.enabled && download.text.startsWith("Удалить");
  assert !host.state.text.contains("Докачайте") && !host.state.text.contains("микрофон");
 }
 static void test()throws Exception{
  VoiceService s=new VoiceService();
  s.onServiceConnected();advance(120000);
  check(0,0,0,0);
  VoiceService.enable(s);advance(0);
  key(s);advance(0); // First physical press verifies the binding without recording.
  advance(120000);check(1,0,0,0);
  key(s);advance(0);advance(120000);check(1,0,1,1);
  assert !s.prefs.contains(VoiceService.KEEP);
  keep(s,false);
  VoiceService cold=new VoiceService();
  cold.prefs.putAll(s.prefs); // Persist the explicit opt-out for a separate restart.
  advance(59999);check(1,0,1,1);
  advance(1);check(1,1,1,1);
  keep(s,true);check(2,1,1,1); // An already unloaded engine warms up immediately.
  keep(s,true);advance(120000);check(2,1,1,1);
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
  VoiceEngine.blockedLoad=new CountDownLatch(1);
  key(s);
  assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  key(s); // Cancel with the loader still blocked. Focus must be free immediately.
  VoiceAudio.resume.countDown();advance(0);
  VoiceAudio.recording=null;
  advance(59999);check(2,2,3,2);
  VoiceEngine.blockedLoad.countDown();
  advance(1);check(3,3,3,2);
  VoiceEngine.blockedLoad=null;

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

  cold.onServiceConnected();advance(0);
  advance(59999);check(6,5,3,2);
  advance(1);check(6,6,3,2);
  VoiceEngine.fail=true;
  keep(cold,true);
  assert !VoiceService.enabled(cold):"Should return to the stock assistant after failed preload";
  cold.onDestroy();advance(0);check(6,6,3,2);
  VoiceEngine.fail=false;
  VoiceService cycle=new VoiceService();
  cycle.onServiceConnected();VoiceService.enable(cycle);advance(0);
  KeyEvent verify=new KeyEvent(0);
  assert cycle.onKeyEvent(verify);advance(0);
  assert cycle.onKeyEvent(verify);advance(0);check(7,6,3,2);
  int warmDsp=HfpDsp.updates,warmTake=VoiceStock.takes;
  key(cycle);advance(0);check(7,6,4,3);
  assert !VoiceAudio.lastPause;
  cycle.prefs.edit().putBoolean(VoiceService.PAUSE,true).apply();
  assert HfpDsp.updates==warmDsp && VoiceStock.takes==warmTake && VoiceStock.refreshes==0:"work on key";
  cycle.onUnbind(new android.content.Intent());advance(14999);
  assert VoiceService.enabled(cycle) && !VoiceService.connected();
  check(7,7,4,3);
  cycle.onServiceConnected();advance(1);check(8,7,4,3);
  assert VoiceStock.takes==warmTake+1:"one handoff on rebind";
  key(cycle);advance(0);check(8,7,5,4);assert VoiceAudio.lastPause;
  cycle.onUnbind(new android.content.Intent());advance(15000);
  assert !VoiceService.enabled(cycle);check(8,8,5,4);
  CountDownLatch blocked=new CountDownLatch(1);
  Future<Boolean> wait=worker.submit(()->blocked.await(5,TimeUnit.SECONDS));
  VoiceService.off(cycle,"first");
  VoiceService.off(cycle,"duplicate");
  blocked.countDown();assert wait.get();advance(0);
  assert VoiceService.label().equals("first");
  VoiceService live=new VoiceService();
  live.onServiceConnected();VoiceService.enable(live);advance(0);key(live);advance(0);
  int hides=VoiceIsland.hides,messages=VoiceIsland.messages,questions=VoiceIsland.questions;
  int actions=VoiceActions.calls,tones=VoiceAudio.signals,prompts=VoiceAudio.prompts;
  dialog(live,0,"trunk:open");
  dialog(live,0,"trunk:close");
  VoiceEngine.target="trunk:close";
  dialog(live,0,"?Закрыть багажник?");
  VoiceEngine.target="wheel:on";
  assert VoiceIsland.hides==hides+3 && VoiceIsland.messages==messages && VoiceIsland.questions==questions;
  assert VoiceAudio.prompts==prompts && VoiceAudio.signals==tones && VoiceActions.calls==actions;
  dialog(live,0,"wheel:on trunk:open");
  dialog(live,0,"trunk:close wheel:on");
  assert VoiceActions.calls==actions+2 && VoiceAudio.signals==tones+2;
  dialog(live,0,"wheel:on roof:open");
  assert VoiceIsland.partials==1 && VoiceActions.calls==actions+3;
  int before=VoiceActions.calls,asr=VoiceEngine.asrCalls,records=VoiceAudio.records,signals=VoiceAudio.signals;
  dialog(live,1,"?Подтвердить?");
  assert VoiceActions.calls==before+1 && VoiceAudio.records==records+1;
  dialog(live,2,"?Подтвердить?");
  assert VoiceActions.calls==before+2 && VoiceAudio.records==records+3;
  assert VoiceEngine.asrCalls==asr+2 && VoiceAudio.signals==signals+2;
  assert VoiceEngine.selections==2;
  VoiceAudio.tapWhen=3;
  key(live);advance(0);
  assert VoiceActions.calls==before+2 && VoiceEngine.asrCalls==asr+2;
  dialog(live,0,"?Подтвердить?","?Подтвердить?","cancel");
  assert VoiceActions.calls==before+2 && VoiceIsland.questions==4 && VoiceEngine.selections==2;
  dialog(live,0,"!Вентиляция кресла есть только у водителя");
  assert VoiceActions.calls==before+2 && VoiceAudio.signals==signals+2;
  VoiceIsland.visible=false;
  live.prefs.putBoolean(VoiceService.SPEECH,false);
  records=VoiceAudio.records;
  dialog(live,0,"?Подтвердить?");
  assert VoiceAudio.records==records+1 && VoiceActions.calls==before+2;
  dialog(live,0,"roof:open");
  assert CarServiceAdapter.opens==0;
  keep(live,false);advance(60000);
  assert VoiceEngine.opens==VoiceEngine.closes;
  VoiceAudio.failFocus=true;
  records=VoiceAudio.records;
  key(live);advance(0);
  assert VoiceService.enabled(live) && VoiceAudio.records==records && VoiceEngine.opens==VoiceEngine.closes;
  VoiceAudio.failFocus=false;
  int attempts=VoiceAudio.requests;
  android.os.SystemClock.onRetry=live::onInterrupt;
  VoiceAudio.denials=1;key(live);advance(0);android.os.SystemClock.onRetry=null;
  assert VoiceAudio.records==records && VoiceAudio.requests==attempts+1;
  int requested=VoiceAudio.requests,refreshes=VoiceStock.refreshes;
  VoiceAudio.denials=2;key(live);advance(0);
  assert VoiceAudio.records==records && VoiceAudio.requests==requested+2;
  VoiceAudio.denials=1;
  dialog(live,0,"wheel:on");
  assert VoiceAudio.requests==requested+4 && VoiceStock.refreshes==0 && refreshes==0;
  assert VoiceActions.calls==before+3;
  signals=VoiceAudio.signals;
  dialog(live,0,"recall:2");
  assert VoiceAudio.signals==signals+1 && VoiceActions.calls==before+4;
  VoiceIsland.visible=true;
  VoiceAudio.invalid=1;
  records=VoiceAudio.records;
  dialog(live,0,"wheel:on");
  assert VoiceAudio.records==records+2 && VoiceActions.calls==before+5 && VoiceAudio.switches==1;
  VoiceAudio.invalid=2;
  dialog(live,0);
  assert VoiceAudio.records==records+4 && VoiceActions.calls==before+5 && VoiceAudio.switches==2;
  assert VoiceService.label().contains("Нет сигнала");
  dialog(live,0,"","cancel");
  assert VoiceAudio.switches==2 && VoiceActions.calls==before+5;
  VoiceAudio.call=true;
  VoiceAudio.invalid=1;
  records=VoiceAudio.records;
  dialog(live,0);
  assert VoiceAudio.records==records && VoiceActions.calls==before+5 && VoiceAudio.switches==2;
  VoiceAudio.call=false;
  VoiceAudio.invalid=0;
  records=VoiceAudio.records;
  dialog(live,4);
  assert MicSession.inCall() && VoiceActions.calls==before+5 && VoiceAudio.records==records+1;
  dialog(live,0);
  assert VoiceAudio.records==records+1;
  MicSession.bluetooth(false);
  assert MicSession.prepared() && !MicSession.inCall();
  dialog(live,0,"wheel:on");
  assert VoiceActions.calls==before+6 && VoiceAudio.records==records+2;
  int actionsBefore=VoiceActions.calls, signalsBefore=VoiceAudio.signals;
  for(int mode:new int[]{5,6,7,8}){
   dialog(live,mode);
   assert VoiceAudio.call && VoiceActions.calls==actionsBefore && VoiceAudio.signals==signalsBefore;
   assert MicSession.prepared() && !MicSession.inCall();
   VoiceAudio.call=false;
  }
  assert MicSession.prepared() && !MicSession.inCall();
  VoiceAudio.tapWhen=0;
  PhoneWindowService.showing=true;
  live.prefs.putBoolean(VoiceService.GPT,true);
  int priorActions=VoiceActions.calls;
  for(boolean back:new boolean[]{true,false}){
   live.prefs.putBoolean(VoiceService.DASH,back);
   VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
   assert live.onKeyEvent(new KeyEvent(0));
   assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
   Handler.now+=700;while(Handler.dispatch()){}
   assert live.chats==(back?0:1) && VoiceIsland.logos==live.chats;
   VoiceAudio.resume.countDown();advance(0);
   assert live.onKeyEvent(new KeyEvent(1));
   assert live.chats==(back?1:2) && VoiceIsland.logos==live.chats && live.back==back && VoiceActions.calls==priorActions;
   VoiceAudio.recording=null;
  }
  key(live);advance(0);assert live.chats==2 && VoiceActions.calls==priorActions+1;
  VoiceAudio.denials=2;
  assert live.onKeyEvent(new KeyEvent(0));advance(0);advance(700);
  assert live.onKeyEvent(new KeyEvent(1));assert live.chats==3;
  VoiceAudio.denials=2;
  assert live.onKeyEvent(new KeyEvent(0));advance(0);
  KeyEvent canceled=new KeyEvent(1);canceled.canceled=true;
  live.onKeyEvent(canceled);advance(700);assert live.chats==3;
  VoiceAudio.denials=2;
  assert live.onKeyEvent(new KeyEvent(0));advance(0);
  PhoneWindowService.showing=false;advance(700);live.onKeyEvent(new KeyEvent(1));
  assert live.chats==3 && VoiceActions.calls==priorActions+1;
  VoiceAudio.denials=0;
  PhoneWindowService.showing=true;
  ReceiverInstaller.ready=true;PhoneWindowService.session=101;
  // Short taps retain native Purragan in every mode; holds dispatch one route after recorder release.
  for(int mode=0;mode<=3;mode++){
   live.prefs.putInt("voice_carplay_hold_mode",mode);
   int calls=VoiceActions.calls,sends=live.chats;
   key(live);advance(0);assert live.chats==sends && VoiceActions.calls==calls+1:"short press mode "+mode;
   if(mode==0)continue;
   calls=VoiceActions.calls;
   int priorVisuals=VoiceIsland.processings+VoiceIsland.listenings;
   VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
   assert live.onKeyEvent(new KeyEvent(0));assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
   Handler.now+=700;while(Handler.dispatch()){}
   assert live.chats==sends:"sent before microphone release";
   assert VoiceIsland.processings+VoiceIsland.listenings==priorVisuals:"intermediate HUD during hold";
   VoiceAudio.resume.countDown();advance(0);assert live.onKeyEvent(new KeyEvent(1));
   assert live.chats==sends+1 && VoiceActions.calls==calls:"hold duplicated Purragan command";
   assert live.lastAction.equals(mode==1?"dev.fio.livi.CHATGPT":"dev.fio.livi.CALL_SHORTCUT");
   assert mode==1?live.lastMode==null:live.lastMode.equals(mode==2?"chatgpt":"dot");
   assert live.lastSession==101:"cross-process session token";
   VoiceAudio.recording=null;
  }
  // test102 has no new receiver-ready flag or native session token. Legacy still works.
  ReceiverInstaller.ready=false;PhoneWindowService.session=0;
  live.prefs.putInt("voice_carplay_hold_mode",1);
  int legacyBefore=live.chats,legacyLogo=VoiceIsland.logos;
  VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
  assert live.onKeyEvent(new KeyEvent(0));assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  Handler.now+=700;while(Handler.dispatch()){};VoiceAudio.resume.countDown();advance(0);
  live.onKeyEvent(new KeyEvent(1));assert live.chats==legacyBefore+1 && VoiceIsland.logos==legacyLogo+1;
  assert live.lastAction.equals("dev.fio.livi.CHATGPT") && live.lastMode==null && live.lastSession==0;
  VoiceAudio.recording=null;PhoneWindowService.session=101;
  // New Shortcut selection on old receiver does not dispatch, show a false logo, or fall back.
  live.prefs.putInt("voice_carplay_hold_mode",3);
  int beforeOld=live.chats,beforeLogo=VoiceIsland.logos;
  VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
  assert live.onKeyEvent(new KeyEvent(0));assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  Handler.now+=700;while(Handler.dispatch()){};VoiceAudio.resume.countDown();advance(0);
  live.onKeyEvent(new KeyEvent(1));assert live.chats==beforeOld && VoiceIsland.logos==beforeLogo;
  assert VoiceService.label().contains("test103");
  VoiceAudio.recording=null;ReceiverInstaller.ready=true;
  // A mode change while the cancelled recorder drains must never dispatch the new or stale route.
  live.prefs.putInt("voice_carplay_hold_mode",3);
  VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
  assert live.onKeyEvent(new KeyEvent(0));assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  Handler.now+=700;while(Handler.dispatch()){};live.prefs.putInt("voice_carplay_hold_mode",2);
  VoiceAudio.resume.countDown();advance(0);live.onKeyEvent(new KeyEvent(1));assert live.chats==beforeOld;
  VoiceAudio.recording=null;
  // Same mode after a disconnect/reconnect is not the previous session.
  VoiceService.selectHoldMode(live,3);
  VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
  assert live.onKeyEvent(new KeyEvent(0));assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  Handler.now+=700;while(Handler.dispatch()){}
  PhoneWindowService.showing=false;PhoneWindowService.epoch++;PhoneWindowService.session=0;
  PhoneWindowService.showing=true;PhoneWindowService.epoch++;PhoneWindowService.session=102;
  VoiceAudio.resume.countDown();advance(0);live.onKeyEvent(new KeyEvent(1));assert live.chats==beforeOld:"stale request reached new projection";
  VoiceAudio.recording=null;
  // An ABA selection during recorder drain must not revive the old gesture.
  VoiceAudio.recording=new CountDownLatch(1);VoiceAudio.resume=new CountDownLatch(1);
  assert live.onKeyEvent(new KeyEvent(0));assert VoiceAudio.recording.await(5,TimeUnit.SECONDS);
  Handler.now+=700;while(Handler.dispatch()){};VoiceService.selectHoldMode(live,2);VoiceService.selectHoldMode(live,3);
  VoiceAudio.resume.countDown();advance(0);live.onKeyEvent(new KeyEvent(1));assert live.chats==beforeOld:"mode ABA revived stale hold";
  VoiceAudio.recording=null;
  VoiceService.off(live,"");advance(0);
  assert !MicSession.active();
  accessLoss();
  migration();
  settings();
  System.out.println("OK voice migration: boot and rebind, missing assets, stock retry, manual reactivation");
  System.out.println("OK voice access loss during warm-up, verification, stock handoff, rebind and disable");
  System.out.println("OK voice session: touch during prompt and capture, stale reply, retry, hint, hidden question");
  System.out.println("OK voice memory: idle, warm-up, command, cancel, disable, restart, disconnect");
  System.out.println("OK microphone hold: all four short-tap modes, exact separate routes, no old receiver fallback, no flash, stale mode cancellation");
 }
 public static void main(String[] args)throws Exception{
  Context selection=new Context();
  assert VoiceService.holdMode(selection)==0;
  selection.prefs.putBoolean(VoiceService.GPT,true);assert VoiceService.holdMode(selection)==1;
  selection.prefs.putInt(VoiceService.HOLD_MODE,0);assert VoiceService.holdMode(selection)==0;
  selection.prefs.putInt(VoiceService.HOLD_MODE,99);assert VoiceService.holdMode(selection)==0;
  selection.prefs.putString(VoiceService.HOLD_MODE,"3");assert VoiceService.holdMode(selection)==0;
  VoiceService.selectHoldMode(selection,3);assert VoiceService.holdMode(selection)==3 && !selection.prefs.getBoolean(VoiceService.GPT,true);
  VoiceService.selectHoldMode(selection,2);assert VoiceService.holdMode(selection)==2;
  VoiceService.selectHoldMode(selection,1);assert VoiceService.holdMode(selection)==1 && selection.prefs.getBoolean(VoiceService.GPT,false);
  VoiceService.selectHoldMode(selection,-1);assert VoiceService.holdMode(selection)==0;
  Context volumeOwner=new Context();
  assert VoiceService.volume(volumeOwner)==100 && VoiceService.duckPercent(volumeOwner)==75;
  assert VoiceService.outputLevel(volumeOwner,true)==0;
  volumeOwner.prefs.edit().putBoolean(VoiceService.ABSOLUTE,true).apply();
  assert VoiceService.outputLevel(volumeOwner,false)==10;
  volumeOwner.prefs.put(VoiceService.SPEECH_LEVEL,23);
  volumeOwner.prefs.put(VoiceService.PING_LEVEL,1);
  assert VoiceService.outputLevel(volumeOwner,false)==20 && VoiceService.outputLevel(volumeOwner,true)==3;
  volumeOwner.prefs.edit().putBoolean(VoiceService.ABSOLUTE,false).apply();
  assert VoiceService.outputLevel(volumeOwner,false)==0;
  for(int n:new int[]{0,35,100,150,-1}){
   volumeOwner.prefs.put(VoiceService.VOLUME,n);
   assert VoiceService.volume(volumeOwner)==Math.max(0,Math.min(100,n));
  }
  java.lang.reflect.Field field=VoiceService.class.getDeclaredField("worker");
  field.setAccessible(true);
  worker=(ExecutorService)field.get(null);
  Thread.setDefaultUncaughtExceptionHandler((thread,error)->{failure=error;error.printStackTrace();});
  try{
   VoiceService interrupted=new VoiceService();
   interrupted.prefs.putBoolean(VoiceService.ENABLED,true).putString("voice_key_build",android.os.Build.FINGERPRINT).putBoolean("service",true);
   VoiceService.sync(interrupted);advance(0);
   assert !VoiceService.enabled(interrupted) && !interrupted.prefs.contains("service");
   VoiceStock.restores=0;
   test();
  }finally{worker.shutdownNow();}
 }
}'''
}

with TemporaryDirectory() as work:
    for name, body in stubs.items():
        package, _, cls = name.rpartition('.')
        path = Path(work, *package.split('.'), cls + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f'package {package};\n{body}')
    subprocess.run(['javac', '-encoding', 'UTF-8', '-cp', work, '-d', work, root / 'VoiceService.java',root / 'MicSession.java',
                    root / 'VoiceControl.java', root / 'VoiceSettings.java', *Path(work).rglob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'dev.univ.nyanplay.MemoryTest'], check=True, timeout=30)
