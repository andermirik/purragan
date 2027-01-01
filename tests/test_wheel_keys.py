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
'android/view/KeyEvent':'''public final class KeyEvent {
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
'android/util/Log':'public class Log {public static int i(String tag,String text){return 0;}}',
'dev/fio/livi/LiviActivity':'''import android.view.KeyEvent;
class Parent { public boolean dispatchKeyEvent(KeyEvent e){return false;} }
class LiviActivity extends Parent {
 static class Media {void cancelVoice(){}} Media mediaSession;
 class Race { void wheel(KeyEvent e){}void cancelWheel(){} int canceled;void userTransport(){canceled++;} }
 Race raceAudio=new Race();
 boolean externalMusic,original,resumed=true,streaming=true,cameraVisible;boolean hasWindowFocus(){return true;}
 int projectionKind=1;
 int nativeDown,nativeUp;
 private void key(int code,int scan,int text,boolean down,boolean repeat){if(down)nativeDown++;else nativeUp++;}
'''+method(activity,'    private static boolean system(')+'\n'+method(activity,'    public boolean dispatchKeyEvent(')+'\n}',
'dev/fio/livi/WheelKeysTest':'''import android.media.AudioManager;
import android.view.KeyEvent;
public class WheelKeysTest {
 static KeyEvent e(int action,int code,int repeat){return new KeyEvent(action,code,repeat);}
 static void press(LiviActivity a,int code){
  a.dispatchKeyEvent(e(0,code,0));a.dispatchKeyEvent(e(1,code,0));
 }
 public static void main(String[] args) {
  int[] media={85,87,88,126,127};
  LiviActivity bt=new LiviActivity();bt.externalMusic=true;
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
    subprocess.run([java/'javac','-d',d,*Path(d).rglob('*.java'),src/'WheelVolume.java'],check=True)
    subprocess.run([java/'java','-ea','-cp',d,'dev.fio.livi.WheelKeysTest'],check=True)
