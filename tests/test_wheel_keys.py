"""Exercise the production key dispatch alongside the stock UNI-V media observer."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root=Path(__file__).resolve().parents[1]
src=root/'LIVI-main/android/app/src/main/java/dev/fio/livi'
java=Path('/opt/homebrew/opt/openjdk/bin')

def method(source, signature):
    start=source.index(signature)
    opening=source.index('{',start)
    depth=1
    at=opening+1
    while depth:
        depth += (source[at]=='{')-(source[at]=='}')
        at+=1
    return source[start:at]

activity=(src/'LiviActivity.java').read_text()
files={
'android/car/hardware/inputKey/CarKeyEvent':'''public class CarKeyEvent {
 int action,code;
 public CarKeyEvent(int a,int c){action=a;code=c;}
 public int getAction(){return action;}public int getKeyCode(){return code;}
}''',
'android/car/hardware/inputKey/CarInputKeyManager':'''public class CarInputKeyManager {
 public interface KeyEventListener {void onKeyEvent(int code,CarKeyEvent event);}
 public KeyEventListener listener;public int count;
 public void registerKeyEventListerer(KeyEventListener l){assert listener==null;listener=l;count++;}
 public void unRegisterKeyEventListerer(KeyEventListener l){assert listener==l;listener=null;}
 public void send(int a,int code){listener.onKeyEvent(code,new CarKeyEvent(a,code));}
}''',
'android/os/SystemClock':'public class SystemClock {public static long uptimeMillis(){return 1000;}}',
'android/content/Context':'''public class Context {
 public int sent;
 public Context getApplicationContext(){return this;}
 public void sendBroadcast(Intent i,String permission){assert permission.equals("dev.fio.livi.NYAN_CONTROL");sent++;}
}''',
'android/content/Intent':'''public class Intent {
 public Intent(String action){assert action.equals("dev.fio.livi.END_CALL") || action.equals("dev.fio.livi.ANSWER_CALL");}
 public Intent setPackage(String p){assert p.equals("dev.fio.livi");return this;}
 public Intent putExtra(String k,long v){assert k.equals("when") && v==1000;return this;}
}''',
'dev/univ/nyanui/NyanHome':'public class NyanHome {public static final String ANSWER_CALL="dev.fio.livi.ANSWER_CALL", END_CALL="dev.fio.livi.END_CALL";}',
'dev/univ/nyanplay/PhoneTest':'''import android.car.hardware.inputKey.*;
class CarServiceAdapter {
 static CarServiceAdapter current;
 static int next;
 long epoch=++next;
 Runnable changed,release;
 CarInputKeyManager keys=new CarInputKeyManager();
 static CarServiceAdapter open(android.content.Context c,Runnable r){
  current=new CarServiceAdapter();current.changed=r;return current;
 }
 long generation(){return epoch;}
 boolean isConnected(){return true;}
 <T>T manager(String s,Class<T> cls){assert s.equals("car_inputkey");return cls.cast(keys);}
 void onClose(Runnable r){release=r;}
 void close(){release.run();}
}
public class PhoneTest {
 public static void main(String[] args){
  PhoneKey key=new PhoneKey();android.content.Context c=new android.content.Context();
  key.start(c,Runnable::run);
  CarServiceAdapter a=CarServiceAdapter.current;
  for(int n=0;n<1000;n++)a.changed.run();
  CarInputKeyManager old=a.keys;assert old.count==1;
  old.send(0,6);old.send(0,6);old.send(0,5);assert c.sent==0;old.send(1,5);assert c.sent==1;c.sent=0;
  old.send(1,6);assert c.sent==1;
  CarInputKeyManager.KeyEventListener stale=old.listener;
  a.epoch++;a.keys=new CarInputKeyManager();a.changed.run();
  assert old.listener==null;stale.onKeyEvent(6,new CarKeyEvent(1,6));assert c.sent==1;
  a.keys.send(1,6);assert c.sent==2;
  key.stop();assert a.keys.listener==null;
  java.util.ArrayDeque<Runnable> jobs=new java.util.ArrayDeque<>();
  key.start(c,jobs::add);CarServiceAdapter late=CarServiceAdapter.current;late.changed.run();
  key.stop();key.start(c,Runnable::run);jobs.remove().run();assert late.keys.count==0;
  key.stop();System.out.println("OK OEM end-call callback: subscription, release, reconnect and stale generations");
 }
}''',
'android/view/KeyEvent':'''public final class KeyEvent {
 public static final int KEYCODE_CALL=5,KEYCODE_ENDCALL=6;public long getEventTime(){return 1000;}
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MULTIPLE=2;
 public static final int KEYCODE_VOLUME_UP=24,KEYCODE_VOLUME_DOWN=25,KEYCODE_VOLUME_MUTE=164;
 public static final int KEYCODE_MEDIA_PLAY_PAUSE=85,KEYCODE_MEDIA_NEXT=87,KEYCODE_MEDIA_PREVIOUS=88,KEYCODE_MEDIA_PLAY=126,KEYCODE_MEDIA_PAUSE=127;
 private final int action,code,repeat;
 public KeyEvent(int action,int code,int repeat){this.action=action;this.code=code;this.repeat=repeat;}
 public int getAction(){return action;} public int getKeyCode(){return code;}
 public int getScanCode(){return 0;} public int getUnicodeChar(){return 0;}
 public int getRepeatCount(){return repeat;} public boolean isCanceled(){return false;}
}''',
'android/media/AudioManager':'''public class AudioManager {
 public static final int ADJUST_RAISE=1,ADJUST_LOWER=-1;
 public static int volume;
 public void adjustVolume(int direction,int flags){volume+=direction;}
}''',
'android/accessibilityservice/AccessibilityService':'''public class AccessibilityService {
 protected void onServiceConnected(){}
 protected boolean onKeyEvent(android.view.KeyEvent e){return false;}
 public void onAccessibilityEvent(android.view.accessibility.AccessibilityEvent e){}
 public void onInterrupt(){}
 public <T>T getSystemService(Class<T> type){return type.cast(new android.media.AudioManager());}
}''',
'android/view/accessibility/AccessibilityEvent':'public class AccessibilityEvent {}',
'android/util/Log':'public class Log {public static int w(String t,String s){return 0;} public static int i(String tag,String text){return 0;}}',
'dev/fio/livi/LiviActivity':'''import android.view.KeyEvent;
class Parent { public boolean dispatchKeyEvent(KeyEvent e){return false;} }
class LiviActivity extends Parent {
 static class Media {void cancelVoice(){}} Media mediaSession;
 class Race { void wheel(KeyEvent e){}void cancelWheel(){} int canceled;void userTransport(){canceled++;} }
 Race raceAudio=new Race();
 boolean externalMusic,original,resumed=true,streaming=true,cameraVisible;boolean hasWindowFocus(){return true;}
 int projectionKind=1;
 int nativeDown,nativeUp,calls;
 boolean isDestroyed(){return false;} boolean isFinishing(){return false;}
 static class Stage {
  Runnable pending;
  void postDelayed(Runnable r,int ms){assert ms==3500 || ms==650;pending=r;}
  void removeCallbacks(Runnable r){if(pending==r)pending=null;}
  void run(){Runnable r=pending;pending=null;if(r!=null)r.run();}
 }
 Stage stage=new Stage();
 void openChat(boolean back){chat(back);}
 '''+activity[activity.index('    private boolean chatWindow()'):activity.index('    @Override public boolean dispatchTouchEvent(')]+'''
 int answers,chats,homes;void publish(String json){
 if(json.contains("/projection/chatgpt://")){chats++;return;}
 if(json.contains("home")){homes++;return;}if(json.contains("acceptPhone")){answers++;return;}assert json.equals("{\\\"Vehicle.Cabin.Infotainment.HMI.Key\\\":\\\"rejectPhone\\\"}");calls++;}
 long lastEndCall=-1,lastAnswerCall=-1;
 void hal(long time){phoneKey(false,time);} void answer(long time){phoneKey(true,time);}
 private void key(int code,int scan,int text,boolean down,boolean repeat){if(down)nativeDown++;else nativeUp++;}
'''+method(activity,'    private void phoneKey(')+'\n'+method(activity,'    private static boolean system(')+'\n'+method(activity,'    public boolean dispatchKeyEvent(')+'\n}',
'dev/fio/livi/WheelKeysTest':'''import android.media.AudioManager;
import android.view.KeyEvent;
public class WheelKeysTest {
 static KeyEvent e(int action,int code,int repeat){return new KeyEvent(action,code,repeat);}
 static void press(LiviActivity a,int code){
  a.dispatchKeyEvent(e(0,code,0));a.dispatchKeyEvent(e(1,code,0));
 }
 public static void main(String[] args) {
  LiviActivity g=new LiviActivity();
  g.cameraVisible=true;g.openChat(true);assert g.chats==0;
  g.cameraVisible=false;g.openChat(false);g.stage.run();assert g.chats==1 && g.homes==0;
  g.openChat(true);g.openChat(true);g.stage.run();g.stage.run();assert g.chats==3 && g.homes==2;
  g.openChat(true);press(g,87);g.stage.run();assert g.homes==2;
  g.openChat(true);g.stage.run();press(g,87);g.stage.run();assert g.homes==3;
  g.openChat(true);g.stage.run();g.openChat(false);g.stage.run();assert g.homes==4;
  g.openChat(true);g.streaming=false;g.stage.run();assert g.homes==4;
  int[] media={85,87,88,126,127};
  LiviActivity bt=new LiviActivity();bt.externalMusic=true;
  assert bt.dispatchKeyEvent(e(0,6,0)) && bt.dispatchKeyEvent(e(0,6,1)) && bt.calls==0;
  press(bt,5);press(bt,5);assert bt.answers==0;
  bt.answer(1000);bt.answer(2000);assert bt.answers==2;
  bt.hal(1010);assert bt.dispatchKeyEvent(e(1,6,0)) && bt.calls==1;
  bt.hal(2500);assert bt.calls==2;
  bt.original=true;bt.hal(4000);bt.original=false;bt.projectionKind=0;bt.hal(6000);
  assert bt.calls==2;bt.projectionKind=1;
  LiviActivity fallback=new LiviActivity();press(fallback,6);fallback.hal(1050);
  assert fallback.calls==1;
  press(fallback,5);assert fallback.answers==1;
  fallback.externalMusic=true;press(fallback,5);assert fallback.answers==1;
  fallback.externalMusic=false;fallback.lastAnswerCall=-1;press(fallback,5);assert fallback.answers==2;
  int stockCommands=0;
  for(int code:media){
   // MediaGroup sees down/repeat/up in its accessibility service, and sends one command on up.
   assert bt.dispatchKeyEvent(e(0,code,0));
   assert bt.dispatchKeyEvent(e(0,code,1));
   stockCommands++;
   assert bt.dispatchKeyEvent(e(1,code,0));
  }
  assert bt.raceAudio.canceled==10;
  assert stockCommands==5 && bt.nativeDown==0 && bt.nativeUp==0;
  // The actual OK/Enter keys continue selecting controls inside CarPlay.
  press(bt,23);press(bt,66);press(bt,19);press(bt,22);
  assert bt.nativeDown==4 && bt.nativeUp==4;
  assert !bt.dispatchKeyEvent(e(0,24,0)) && !bt.dispatchKeyEvent(e(1,25,0));
  assert !bt.dispatchKeyEvent(e(2,85,0));
  LiviActivity cp=new LiviActivity();
  for(int code:media)press(cp,code);
  assert cp.nativeDown==5 && cp.nativeUp==5;
  bt.original=true;press(bt,85);assert bt.nativeDown==5;
  bt.original=false;bt.projectionKind=0;press(bt,85);assert bt.nativeDown==6;
  // The accessibility volume path remains limited to +/- while projection is foreground.
  WheelVolume volume=new WheelVolume();WheelVolume.foreground(true);
  assert !volume.onKeyEvent(e(0,85,0)) && !volume.onKeyEvent(e(1,85,0));
  assert volume.onKeyEvent(e(0,24,0)) && volume.onKeyEvent(e(1,24,0));
  assert volume.onKeyEvent(e(0,25,0)) && volume.onKeyEvent(e(1,25,0));
  assert AudioManager.volume==0;
  WheelVolume.foreground(false);
  assert !volume.onKeyEvent(e(0,24,0));
  System.out.println("OK UNI-V keys: one stock command, no duplicate CarPlay HID, OK/navigation and volume retained");
 }
}'''
}
with TemporaryDirectory() as d:
    for name,body in files.items():
        p=Path(d)/(name+'.java')
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    subprocess.run([java/'javac','-d',d,*Path(d).rglob('*.java'),src/'WheelVolume.java',root/'nyanplay/PhoneKey.java'],check=True)
    subprocess.run([java/'java','-ea','-cp',d,'dev.univ.nyanplay.PhoneTest'],check=True)
    subprocess.run([java/'java','-ea','-cp',d,'dev.fio.livi.WheelKeysTest'],check=True)
