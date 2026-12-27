"""Exercise OEM audio startup recovery with the production Java controllers."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
files = {
'android/os/Looper': 'public class Looper {public static Looper getMainLooper(){return null;}}',
'android/os/HandlerThread': '''public class HandlerThread {public HandlerThread(String n){} public void start(){} public Looper getLooper(){return null;} public void quitSafely(){}}''',
'android/os/Handler': '''public class Handler {
 public Handler(Looper l){} public Handler(){}
 static class Task {Handler h;Runnable r;long at;Task(Handler h,Runnable r,long at){this.h=h;this.r=r;this.at=at;}}
 static java.util.List<Task> tasks=new java.util.ArrayList<>();static long now;
 public boolean post(Runnable r){return postDelayed(r,0);}
 public boolean postDelayed(Runnable r,long ms){synchronized(tasks){tasks.add(new Task(this,r,now+ms));}return true;}
 public void removeCallbacks(Runnable r){synchronized(tasks){tasks.removeIf(t->t.h==this&&t.r==r);}}
 public void removeCallbacksAndMessages(Object o){synchronized(tasks){tasks.removeIf(t->t.h==this);}}
 public static void drain(){for(;;){Task next=null;synchronized(tasks){for(Task t:tasks)if(t.at<=now&&(next==null||t.at<next.at)){next=t;}if(next!=null)tasks.remove(next);}if(next==null)return;next.r.run();}}
 public static void advance(long ms){now+=ms;drain();}
}''',
'android/os/IBinder': '''public interface IBinder {int INTERFACE_TRANSACTION=1598968902;String getInterfaceDescriptor() throws RemoteException;boolean transact(int op,Parcel d,Parcel r,int f) throws RemoteException;}''',
'android/os/Binder': '''public class Binder implements IBinder {public String getInterfaceDescriptor(){return "";}public boolean transact(int o,Parcel d,Parcel r,int f)throws RemoteException{return onTransact(o,d,r,f);}protected boolean onTransact(int o,Parcel d,Parcel r,int f)throws RemoteException{return false;}}''',
'android/os/RemoteException': 'public class RemoteException extends Exception {}',
'android/os/Parcel': '''public class Parcel {java.util.List<Object> values=new java.util.ArrayList<>();int pos;
 public static Parcel obtain(){return new Parcel();}public void recycle(){}public void writeInterfaceToken(String s){}public void enforceInterface(String s){}public void readException(){}public void writeNoException(){}
 public void writeInt(int n){values.add(n);}public int readInt(){return (Integer)values.get(pos++);}
 public void writeString(String s){values.add(s);}public String readString(){return (String)values.get(pos++);}
 public void writeStrongBinder(IBinder b){values.add(b);}public IBinder readStrongBinder(){return (IBinder)values.get(pos++);}
}''',
'android/os/ServiceManager': '''public class ServiceManager {public static IBinder manager;public static int reads;public static IBinder getService(String n){reads++;return manager;}}''',
'android/os/SystemClock': 'public class SystemClock {public static long elapsedRealtime(){return Handler.now;}}',
'android/util/Log': 'public class Log {public static int i(String t,String s){return 0;}public static int w(String t,String s){return 0;}}',
'android/media/AudioManager': '''public class AudioManager {public static final int MODE_NORMAL=0;public int getMode(){return 0;}public static final int STREAM_MUSIC=3,AUDIOFOCUS_GAIN_TRANSIENT=2,AUDIOFOCUS_REQUEST_GRANTED=1;
 public static boolean tone,refuse; public static int requests,releases;
 public interface OnAudioFocusChangeListener {void onAudioFocusChange(int change);}
 public boolean isMusicActive(){return tone;}
 public int requestAudioFocus(OnAudioFocusChangeListener listener,int stream,int type) {
    assert stream==3 && type==2 && tone;requests++;return refuse?0:1;
 }
 public int abandonAudioFocus(OnAudioFocusChangeListener listener){releases++;return 1;}}''',
'android/provider/Settings': '''public class Settings {public static class System {public static String track="no";public static String getString(android.content.ContentResolver r,String n){return track;}public static int getInt(android.content.ContentResolver r,String n,int d){return d;}public static android.net.Uri getUriFor(String n){return null;}}}''',
'android/content/ContentResolver': '''public class ContentResolver {public static android.database.ContentObserver observer;public void registerContentObserver(android.net.Uri u,boolean b,android.database.ContentObserver o){observer=o;}public void unregisterContentObserver(android.database.ContentObserver o){}}''',
'android/database/ContentObserver': '''public class ContentObserver {public ContentObserver(android.os.Handler h){}public void onChange(boolean b){}}''',
'android/content/Intent': '''public class Intent {public Intent(String s){}public Intent setClassName(String p,String c){return this;}public String getAction(){return "";}public int getIntExtra(String s,int d){return d;}public <T>T getParcelableExtra(String s){return null;}public boolean hasExtra(String s){return false;}}''',
'android/content/IntentFilter': 'public class IntentFilter {public IntentFilter(String s){}public void addAction(String s){}}',
'android/content/BroadcastReceiver': 'public abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}',
'android/content/Context': '''public class Context {
 public static final int BIND_AUTO_CREATE=1;public boolean available;public int binds,unbounds,receivers;public ServiceConnection connection;public android.os.IBinder binder;
 public Context getApplicationContext(){return this;}public ContentResolver getContentResolver(){return new ContentResolver();}
 public <T>T getSystemService(Class<T> cls){return cls.cast(new android.media.AudioManager());}
 public boolean bindService(Intent i,ServiceConnection c,int f){binds++;connection=c;return available;}
 public void unbindService(ServiceConnection c){unbounds++;}
 public Intent registerReceiver(BroadcastReceiver r,IntentFilter f,String p,android.os.Handler h){receivers++;return null;}
 public void unregisterReceiver(BroadcastReceiver r){}
}''',
'dev/fio/livi/AudioStartupTest': '''
import android.content.*;import android.os.*;import android.media.AudioManager;import android.provider.Settings;
public class AudioStartupTest {
 static class Audio extends Binder {int channel=1,writes;public String getInterfaceDescriptor(){return "com.iflytek.autofly.audioservice.aidl.IAudioServiceAIDL";}
 public boolean transact(int op,Parcel d,Parcel r,int f){if(op==26){channel=d.readInt();writes++;}r.writeInt(channel);return true;}}
 static class Source extends Binder {
 IBinder callback; int current=2, switches;
 void change(int next)throws Exception {
   Parcel d=Parcel.obtain();d.writeInt(next);d.writeInt(current);current=next;
   callback.transact(1,d,Parcel.obtain(),0);Handler.drain();
 }
 public String getInterfaceDescriptor(){return "com.incall.serversdk.source.ISourceManager";}public boolean transact(int o,Parcel d,Parcel r,int f){if(o==3)callback=d.readStrongBinder();if(o==5)r.writeInt(current);if(o==1){assert d.readInt()==2;switches++;current=2;}return true;}}
 static class Music extends Binder {boolean active=true;int plays;public String getInterfaceDescriptor(){return "com.incall.serversdk.bluetooth.music.IBluetoothMusicManager";}public boolean transact(int o,Parcel d,Parcel r,int f){if(o==3){r.writeInt(2);return true;}if(o==8){plays++;active=true;return true;}assert o==5;r.writeInt(active?1:0);return true;}}
 static class Manager extends Binder {Source source=new Source();Music music=new Music();public String getInterfaceDescriptor(){return "com.incall.serversdk.server.ISvrManager";}public boolean transact(int o,Parcel d,Parcel r,int f){r.writeStrongBinder(d.readString().equals("com.incall.SOURCE_SERVICE")?source:music);return true;}}
 static void settle(Context c)throws Exception {for(int i=0;i<200&&c.unbounds==0;i++){Thread.sleep(5);Handler.drain();}assert c.unbounds==1:"worker did not finish";}
 public static void main(String[] args)throws Exception {
  Context c=new Context();ChanganAudio audio=new ChanganAudio(c);audio.follow(true);assert c.binds==1;
  c.available=true;Handler.advance(1000);assert c.binds==2;Audio service=new Audio();c.connection.onServiceConnected(null,service);settle(c);
  for(int i=0;i<20;i++){audio.follow(true);Handler.advance(1000);}assert c.binds==2&&service.writes==1:"successful source selected again";
  audio.follow(false);
  Context slow=new Context();slow.available=true;ChanganAudio timed=new ChanganAudio(slow);timed.follow(true);ServiceConnection stale=slow.connection;
  Handler.advance(5000);assert slow.unbounds==1;Handler.advance(1000);assert slow.binds==2;
  Audio staleService=new Audio();stale.onServiceConnected(null,staleService);assert staleService.writes==0:"late timed-out connection wrote";
  timed.follow(false);Handler.advance(1000);assert slow.binds==2;
  Context protectedContext=new Context();protectedContext.available=true;ChanganAudio protectedAudio=new ChanganAudio(protectedContext);protectedAudio.follow(true);
  Audio protectedSource=new Audio();protectedSource.channel=9;protectedContext.connection.onServiceConnected(null,protectedSource);settle(protectedContext);
  for(int i=0;i<5;i++){protectedAudio.follow(true);Handler.advance(1000);}assert protectedSource.writes==0&&protectedContext.binds==1:"protected source retried";protectedAudio.follow(false);
  Context missing=new Context();ChanganAudio unavailable=new ChanganAudio(missing);unavailable.follow(true);
  for(int i=0;i<20;i++){Handler.advance(1000);unavailable.follow(true);}assert missing.binds==3:"unbounded retries";
  unavailable.follow(false);unavailable.follow(true);assert missing.binds==4:"budget did not reset";unavailable.follow(false);Handler.advance(1000);assert missing.binds==4:"retry after stop";
  Context raceContext=new Context();int[] playing={0};ServiceManager.manager=null;int before=ServiceManager.reads;
  RaceAudio race=new RaceAudio(raceContext,p->{if(p)playing[0]++;});race.follow(true);Handler.drain();assert ServiceManager.reads==before+1;
  ServiceManager.manager=new Manager();Handler.advance(1000);assert raceContext.receivers==1&&playing[0]==1:"race startup did not recover";
  for(int i=0;i<20;i++){race.follow(true);Handler.advance(1000);}assert ServiceManager.reads==before+2&&playing[0]==1:"successful listener restarted";Manager m=(Manager)ServiceManager.manager;
  m.source.change(3);assert m.source.switches==0;
  race.foreground(true);
  for(int protectedId:new int[]{10,11,12,13,14,15,16,19,20}){
   m.source.change(2);m.source.change(protectedId);assert m.source.switches==0;
  }
  m.source.change(2);m.source.change(3);assert m.source.switches==1;
  m.source.change(3);assert m.source.switches==1;
  m.source.change(2);m.music.active=false;m.source.change(5);assert m.source.switches==1;
  m.music.active=true;m.source.change(2);m.source.change(4);Handler.advance(500);
  assert m.source.switches==1;race.userTransport();Handler.advance(1500);assert m.source.switches==1;
  for(int test=0;test<3;test++) {
   race.skipTone(test!=0);AudioManager.refuse=test==2;
   m.source.change(2);m.music.active=false;AudioManager.tone=test!=1;
   m.source.change(4);assert AudioManager.requests==Math.max(0,test-1);
   Settings.System.track=test==1?"no":"yes";ContentResolver.observer.onChange(false);
   ContentResolver.observer.onChange(false);
   if(test==1){assert AudioManager.requests==0;AudioManager.tone=true;Handler.advance(100);}
   assert AudioManager.requests==test && AudioManager.releases==Math.min(test,1);
   Handler.advance(300);assert m.music.plays==test;
   AudioManager.tone=false;Handler.advance(200);
   assert m.music.plays==test+(test==1?1:0);
   Handler.advance(6000);assert m.music.plays==test+1;
  }
  race.follow(false);Handler.drain();
  ServiceManager.manager=null;before=ServiceManager.reads;RaceAudio absent=new RaceAudio(new Context(),p->{});absent.follow(true);Handler.drain();
  for(int i=0;i<20;i++){Handler.advance(1000);absent.follow(true);}assert ServiceManager.reads==before+3:"unbounded race retries";
  absent.follow(false);absent.follow(true);Handler.drain();assert ServiceManager.reads==before+4;absent.follow(false);Handler.advance(1000);assert ServiceManager.reads==before+4:"race retry after stop";
  Manager offManager=new Manager();ServiceManager.manager=offManager;offManager.music.active=false;
  RaceAudio off=new RaceAudio(new Context(),p->{});off.autoplay(false);off.foreground(true);off.follow(true);Handler.drain();
  assert offManager.music.plays==0&&offManager.source.switches==0:"disabled autoplay sent a command";
  off.autoplay(true);off.foreground(true);off.autoplay(false);Handler.drain();
  assert offManager.music.plays==0:"queued opt-in survived disabling";off.follow(false);Handler.drain();
  Manager playManager=new Manager();ServiceManager.manager=playManager;
  playManager.music.active=false;
  RaceAudio optin=new RaceAudio(new Context(),p->{});optin.autoplay(true);optin.follow(true);Handler.drain();
  assert playManager.music.plays==0;optin.foreground(true);Handler.drain();assert playManager.music.plays==1;
  playManager.music.active=false;optin.foreground(false);optin.foreground(true);Handler.drain();
  assert playManager.music.plays==1;optin.follow(false);Handler.drain();
  System.out.println("OK audio startup: transient failure recovers, success runs once, retries bounded and cancelled");
 }
}''',
}
with tempfile.TemporaryDirectory() as directory:
    temp = Path(directory)
    for name, body in files.items():
        path = temp / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + name.rsplit('/', 1)[0].replace('/', '.') + ';\n' + body)
    java = Path('/opt/homebrew/opt/openjdk/bin')
    src = root / 'LIVI-main/android/app/src/main/java/dev/fio/livi'
    jar = root / 'toolchain/android/platforms/android-36/android.jar'
    subprocess.run([java / 'javac', '-cp', jar, '-d', temp, *temp.rglob('*.java'),
                    src / 'RaceAudio.java', src / 'RaceResume.java', src / 'ChanganAudio.java'], check=True)
    subprocess.run([java / 'java', '-ea', '-cp', str(temp) + ':' + str(jar), 'dev.fio.livi.AudioStartupTest'], check=True)
