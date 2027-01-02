"""Run LiviMedia against deterministic audio focus and media session doubles."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
files={
'android/os/RemoteException': 'public class RemoteException extends Exception {}',
'android/os/IBinder': '''public interface IBinder {
 interface DeathRecipient {void binderDied();}
 void linkToDeath(DeathRecipient d,int flags) throws RemoteException;
 boolean unlinkToDeath(DeathRecipient d,int flags);
}''',
'dev/fio/livi/DuckTest': '''import android.os.IBinder;
import android.os.RemoteException;
import java.util.ArrayDeque;
public class DuckTest implements IBinder {
 DeathRecipient owner;
 boolean gone;
 public void linkToDeath(DeathRecipient d,int flags) throws RemoteException {
  if(gone)throw new RemoteException();
  assert owner==null;owner=d;
 }
 public boolean unlinkToDeath(DeathRecipient d,int flags){assert d==owner;owner=null;return true;}
 public static void main(String[] args){
  ArrayDeque<Runnable> main=new ArrayDeque<>();
  StringBuilder changes=new StringBuilder();
  AssistantDuck duck=new AssistantDuck(n->changes.append(n).append(","),main::add);
  DuckTest a=new DuckTest(),b=new DuckTest(),dead=new DuckTest();
  dead.gone=true;
  duck.update(dead,45);duck.update(null,45);assert changes.length()==0;
  duck.update(a,35);for(int i=0;i<1000;i++)duck.update(a,35);
  a.owner.binderDied();duck.update(b,80);duck.update(a,0);
  main.remove().run();duck.update(dead,45);
  assert changes.toString().equals("35,80,") && a.owner==null && b.owner!=null;
  b.owner.binderDied();main.remove().run();duck.clear();
  assert changes.toString().equals("35,80,0,") && b.owner==null;
  duck.update(a,35);duck.clear();duck.update(a,0);
  assert changes.toString().equals("35,80,0,35,0,") && a.owner==null;
  System.out.println("OK assistant duck: owner death, session replacement, stale release, 1000 repeats");
 }
}''',
'android/os/SystemClock':'''public class SystemClock {public static long now; public static long uptimeMillis(){return now;}}''',
'android/os/Build':'''public class Build {public static class VERSION_CODES {public static final int TIRAMISU=33;} public static class VERSION {public static final int SDK_INT=28;}}''',
'android/os/Looper':'''public class Looper {public static Looper getMainLooper(){return null;}}''',
'android/os/Handler':'''public class Handler {public Handler(Looper l){} public void removeCallbacks(Runnable r){} public boolean postDelayed(Runnable r,long t){return true;}}''',
'android/content/Context':'''public class Context {
 public android.media.AudioManager audio=new android.media.AudioManager();
 public <T>T getSystemService(Class<T> cls){return cls.cast(audio);}
}''',
'android/media/AudioAttributes':'''public class AudioAttributes {
 public static final int USAGE_MEDIA=1,CONTENT_TYPE_MUSIC=2;
 public static class Builder {
  public Builder setUsage(int i){return this;} public Builder setContentType(int i){return this;}
  public AudioAttributes build(){return new AudioAttributes();}
 }
}''',
'android/media/AudioFocusRequest':'''public class AudioFocusRequest {
 public static class Builder {
  public Builder(int i){}
  public Builder setAudioAttributes(AudioAttributes a){return this;}
  public Builder setOnAudioFocusChangeListener(AudioManager.OnAudioFocusChangeListener l){AudioManager.listener=l;return this;}
  public AudioFocusRequest build(){return new AudioFocusRequest();}
 }
}''',
'android/media/AudioManager':'''public class AudioManager {
 public static final int MODE_NORMAL=0;
 public int getMode(){return 0;} public boolean isBluetoothScoOn(){return false;}
 public static final int AUDIOFOCUS_GAIN=1,AUDIOFOCUS_REQUEST_GRANTED=1,AUDIOFOCUS_LOSS_TRANSIENT=-2,AUDIOFOCUS_LOSS=-1;
 public interface OnAudioFocusChangeListener {void onAudioFocusChange(int change);}
 public static OnAudioFocusChangeListener listener;
 public int requests,abandons;
 public int requestAudioFocus(AudioFocusRequest r){requests++;return 1;}
 public int abandonAudioFocusRequest(AudioFocusRequest r){abandons++;return 1;}
}''',
'android/media/session/MediaSession':'''public class MediaSession {
 public static Callback callback;
 public MediaSession(android.content.Context c,String name){}
 public void setCallback(Callback c){callback=c;}
 public void setPlaybackState(PlaybackState s){}
 public void setActive(boolean a){}
 public void release(){}
 public void setMetadata(android.media.MediaMetadata m){}
 public static class Callback {
  public void onPlay(){} public void onPause(){} public void onStop(){} public void onSkipToNext(){}
  public void onSkipToPrevious(){} public boolean onMediaButtonEvent(android.content.Intent i){return false;}
 }
}''',
'android/media/session/PlaybackState':'''public class PlaybackState {
 public static final int ACTION_PLAY=1,ACTION_PAUSE=2,ACTION_PLAY_PAUSE=4,ACTION_STOP=8,ACTION_SKIP_TO_NEXT=16,ACTION_SKIP_TO_PREVIOUS=32,STATE_PLAYING=3,STATE_PAUSED=2,PLAYBACK_POSITION_UNKNOWN=-1;
 public static class Builder {
  public Builder setActions(long i){return this;}
  public Builder setState(int state,long pos,float speed){return this;}
  public PlaybackState build(){return new PlaybackState();}
 }
}''',
'dev/fio/livi/FocusTest':'''
import android.content.Context;
import android.media.AudioManager;
import android.media.session.MediaSession;
class LiviActivity {
 static String actions="";
 static void media(int action){actions+=action;}
 static void seekStep(int step){throw new AssertionError();}
}
public class FocusTest extends LiviActivity {
 static boolean car=true;
 static void focus(int change){AudioManager.listener.onAudioFocusChange(change);}
 public static void main(String[] args) {
  Context c=new Context();
  LiviMedia session=new LiviMedia(c,()->car);
  session.setPlaying(true,true);
  for(int i=0;i<1000;i++){focus(-2);session.setPlaying(true,true);focus(1);}
  assert c.audio.requests==1 && actions.isEmpty() && c.audio.abandons==0;
  session.voice(true,false);session.voice(true,false);
  session.setPlaying(false,false);session.voice(false,true);
  assert actions.equals("21") && c.audio.abandons==1;
  actions="";session.voice(true,false);session.voice(false,true);assert actions.isEmpty();
  session.setPlaying(true,true);session.voice(true,false);session.voice(false,false);
  assert actions.equals("2");
  actions="";session.voice(true,false);MediaSession.callback.onPause();session.voice(false,true);
  assert actions.equals("22");
  actions="";session.setPlaying(true,true);
  MediaSession.callback.onPause(); MediaSession.callback.onPlay(); MediaSession.callback.onStop();
  assert actions.equals("212");
  actions=""; focus(-1); focus(-1); assert actions.equals("2") && c.audio.abandons==2;
  actions=""; car=false; session.setPlaying(true,true); focus(-2); focus(1);
  assert actions.equals("21");
  actions="";focus(-2);car=true;focus(1);assert actions.equals("2");
  session.release();
  actions="";focus(-1);focus(1);MediaSession.callback.onPause();session.setPlaying(true,true);
  assert actions.isEmpty() && c.audio.requests==3;
  Context delayed=new Context();
  LiviMedia pair=new LiviMedia(delayed,()->true);
  actions="";pair.setPlaying(true,true);pair.voice(true,false);pair.voice(false,true);
  pair.voice(true,false);pair.setPlaying(true,true);
  assert actions.equals("212");
  pair.setPlaying(false,false);pair.setPlaying(true,false);pair.setPlaying(true,true);pair.setPlaying(false,false);
  pair.voice(false,true);
  assert actions.equals("2121") && delayed.audio.requests==1;
  pair.release();
  for(String kind:new String[]{"late","manual","expired","lost"}){
   Context next=new Context();
   LiviMedia s=new LiviMedia(next,()->true);
   actions="";s.setPlaying(true,true);s.voice(true,false);
   s.setPlaying(false,false);s.voice(false,true);
   assert actions.equals("21");
   s.voice(true,false);
   if(kind.equals("manual"))MediaSession.callback.onPlay();
   if(kind.equals("expired"))android.os.SystemClock.now+=5000;
   if(kind.equals("lost"))s.cancelVoice();
   s.setPlaying(true,true);s.setPlaying(true,true);
   if(kind.equals("late")){
    assert actions.equals("212") && next.audio.requests==1;
    s.setPlaying(false,false);s.voice(false,true);
    assert actions.equals("2121");
   }else{
    s.voice(false,true);
    assert actions.equals(kind.equals("manual")?"211":"21");
   }
   s.release();
  }
  System.out.println("OK focus: 1000 CarPlay interruptions / 1 focus request / 0 transport commands, explicit controls, permanent loss, local music, stale events");
 }
}'''
}
with tempfile.TemporaryDirectory() as d:
 for k,v in files.items():
  p=Path(d)/(k+'.java')
  p.parent.mkdir(parents=True,exist_ok=True)
  p.write_text('package '+k.rsplit('/',1)[0].replace('/','.')+';\n'+v)
 java=Path('/opt/homebrew/opt/openjdk/bin')
 src=root/'LIVI-main/android/app/src/main/java/dev/fio/livi'
 jar=root/'toolchain/android/platforms/android-36/android.jar'
 subprocess.run([java/'javac','-cp',jar,'-d',d,*Path(d).rglob('*.java'),src/'LiviMedia.java',src/'AssistantDuck.java',src/'ShortPlayback.java',root/'tests/PlaybackTest.java'],check=True)
 for name in ['FocusTest','PlaybackTest','DuckTest']:
  subprocess.run([java/'java','-ea','-cp',d+':'+str(jar),'dev.fio.livi.'+name],check=True)
