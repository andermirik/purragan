"""Exercise OEM audio startup recovery with the production Java controllers."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
files = {
'org/json/JSONException':'public class JSONException extends Exception {}',
'org/json/JSONObject':'''public class JSONObject extends java.util.HashMap<String,Object>{
 public JSONObject put(String k,int v)throws JSONException{super.put(k,v);return this;}
 public JSONObject put(String k,Object v){super.put(k,v);return this;}
}''',
'android/view/KeyEvent':'''public class KeyEvent {
 public static final int ACTION_DOWN=0;int code,action;long stamp=android.os.SystemClock.uptimeMillis();public int device=1,repeat;public boolean canceled;
 public KeyEvent(int code,int action){this.code=code;this.action=action;}
 public boolean isCanceled(){return canceled;}public boolean isLongPress(){return false;}public int getRepeatCount(){return repeat;}
 public int getDeviceId(){return device;}public long getDownTime(){return stamp;}public long getEventTime(){return android.os.SystemClock.uptimeMillis();}
 public int getAction(){return action;}public int getKeyCode(){return code;}
}''',
'android/view/ViewConfiguration':'public class ViewConfiguration { public static int getLongPressTimeout(){return 500;} }',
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
'android/os/Bundle':'public class Bundle {}',
'android/os/ResultReceiver': '''public class ResultReceiver extends Binder {
 private final Handler worker;
 public static final ResultReceiver CREATOR=new ResultReceiver(null);
 public ResultReceiver createFromParcel(Parcel p){return (ResultReceiver)p.readStrongBinder();}
 public ResultReceiver(Handler h){worker=h;}
 protected void onReceiveResult(int code,Bundle bundle){}
 public void writeToParcel(Parcel p,int flags){p.writeStrongBinder(this);}
 public void send(int code,Bundle bundle){worker.post(()->onReceiveResult(code,bundle));}
}''',
'android/os/IBinder': '''public interface IBinder {int FIRST_CALL_TRANSACTION=1,FLAG_ONEWAY=1;default boolean isBinderAlive(){return true;}int INTERFACE_TRANSACTION=1598968902;String getInterfaceDescriptor() throws RemoteException;boolean transact(int op,Parcel d,Parcel r,int f) throws RemoteException;}''',
'android/os/Binder': '''public class Binder implements IBinder {public static int uid=20;public static int getCallingUid(){return uid;}public String getInterfaceDescriptor(){return "";}public boolean transact(int o,Parcel d,Parcel r,int f)throws RemoteException{return onTransact(o,d,r,f);}protected boolean onTransact(int o,Parcel d,Parcel r,int f)throws RemoteException{return false;}}''',
'android/os/RemoteException': 'public class RemoteException extends Exception {}',
'android/os/Parcel': '''public class Parcel {java.util.List<Object> values=new java.util.ArrayList<>();int pos;
 public static Parcel obtain(){return new Parcel();}public void recycle(){}public void writeInterfaceToken(String s){}public void enforceInterface(String s){}public void readException(){}public void writeNoException(){}
 public void writeInt(int n){values.add(n);}public int readInt(){return (Integer)values.get(pos++);}
 public int dataAvail(){return 4*(values.size()-pos);} public int dataPosition(){return pos*4;}public void setDataPosition(int n){pos=n/4;}
 public void writeLong(long n){values.add(n);}public long readLong(){return (Long)values.get(pos++);}
 public void writeString(String s){values.add(s);}public String readString(){return (String)values.get(pos++);}
 public void writeStrongBinder(IBinder b){values.add(b);}public IBinder readStrongBinder(){return (IBinder)values.get(pos++);}
}''',
'android/os/ServiceManager': '''public class ServiceManager {public static IBinder manager;public static int reads;public static IBinder getService(String n){reads++;return manager;}}''',
'android/os/SystemClock': 'public class SystemClock {public static long uptimeMillis(){return Handler.now;}public static long elapsedRealtime(){return Handler.now;}}',
'android/util/Log': 'public class Log {public static String metadata;public static int i(String t,String s){if(s.startsWith("Stock metadata "))metadata=s;return 0;}public static int w(String t,String s){return 0;}}',
'android/media/AudioManager': '''public class AudioManager {public static final int MODE_NORMAL=0;public int getMode(){return 0;}public static final int STREAM_MUSIC=3,AUDIOFOCUS_GAIN_TRANSIENT=2,AUDIOFOCUS_REQUEST_GRANTED=1;
 public static boolean tone,refuse; public static int requests,releases;
 public interface OnAudioFocusChangeListener {void onAudioFocusChange(int change);}
 public boolean isMusicActive(){return tone;}
 public int requestAudioFocus(OnAudioFocusChangeListener listener,int stream,int type) {
    assert stream==3 && type==2 && tone;requests++;return refuse?0:1;
 }
 public int abandonAudioFocus(OnAudioFocusChangeListener listener){releases++;return 1;}}''',
'android/provider/Settings': '''public class Settings {public static class System {public static int tts;public static String track="no";public static String getString(android.content.ContentResolver r,String n){return track;}public static int getInt(android.content.ContentResolver r,String n,int d){return tts;}public static android.net.Uri getUriFor(String n){return null;}}}''',
'android/content/ContentResolver': '''public class ContentResolver {public static android.database.ContentObserver observer;public void registerContentObserver(android.net.Uri u,boolean b,android.database.ContentObserver o){observer=o;}public void unregisterContentObserver(android.database.ContentObserver o){}}''',
'android/database/ContentObserver': '''public class ContentObserver {public ContentObserver(android.os.Handler h){}public void onChange(boolean b){}}''',
'android/content/Intent': '''public class Intent {public String action;public int state; public Intent(String s){action=s;}public Intent setClassName(String p,String c){return this;}public String getAction(){return action;}public int getIntExtra(String s,int d){return state;}public <T>T getParcelableExtra(String s){return null;}public boolean hasExtra(String s){return false;}}''',
'android/content/IntentFilter': 'public class IntentFilter {public IntentFilter(String s){}public void addAction(String s){}}',
'android/content/BroadcastReceiver': 'public abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}',
'android/os/Process':'public class Process {public static int myUid(){return 10;}}',
'android/content/pm/ApplicationInfo':'''public class ApplicationInfo {
 public int uid=20;public String dataDir="/fixture/player",sourceDir="/fixture/app.apk";
}''',
'android/content/pm/PackageManager':'''public class PackageManager {
 public static final int SIGNATURE_MATCH=0;
 public int signature;
 public static class NameNotFoundException extends Exception {}
 public ApplicationInfo getApplicationInfo(String pkg,int f)throws NameNotFoundException {
  assert pkg.equals("dev.fio.livi")||pkg.equals("com.iflytek.autofly.mediagroup");return new ApplicationInfo();
 }
 public int checkSignatures(int a,int b){assert a==20 && b==10;return signature;}
}''',
'android/content/Context': '''public class Context {
 public final android.content.pm.PackageManager pm=new android.content.pm.PackageManager();
 public android.content.pm.PackageManager getPackageManager(){return pm;}
 public android.content.pm.ApplicationInfo getApplicationInfo(){return new android.content.pm.ApplicationInfo();}
 public static final int BIND_AUTO_CREATE=1;public boolean available;public int binds,unbounds,receivers;public BroadcastReceiver events;public ServiceConnection connection;public android.os.IBinder binder;
 public Context getApplicationContext(){return this;}public ContentResolver getContentResolver(){return new ContentResolver();}
 public <T>T getSystemService(Class<T> cls){return cls.cast(new android.media.AudioManager());}
 public ServiceConnection wake;public int wakes,wakeReleases;public boolean denyWake;
 public ServiceConnection player;public int playerBinds,playerUnbinds;public boolean playerAvailable;
 public ServiceConnection tracks;public int trackBinds,trackReleases;public boolean trackAvailable;
 public boolean bindService(Intent i,ServiceConnection c,int f){
  if("com.iflytek.autofly.mediarpc.IRemoteInterface".equals(i.action)) {
   if(f!=0){
    assert f==BIND_AUTO_CREATE && c!=player;
    wakes++;wake=c;if(denyWake)throw new SecurityException();return playerAvailable;
   }
   player=c;playerBinds++;return playerAvailable;
  }
  if("com.iflytek.autofly.bluetoothservice".equals(i.action)){tracks=c;trackBinds++;return trackAvailable;}
  binds++;connection=c;return available;
 }
 public void unbindService(ServiceConnection c){if(c==wake){wakeReleases++;return;}if(c==player){playerUnbinds++;return;}if(c==tracks){trackReleases++;return;}unbounds++;}
 public Intent registerReceiver(BroadcastReceiver r,IntentFilter f,String p,android.os.Handler h){events=r;receivers++;return null;}
 public void unregisterReceiver(BroadcastReceiver r){}
}''',
'dev/univ/nyanplay/ReceiverInstaller':'class ReceiverInstaller {static final String PACKAGE="dev.fio.livi";}',
'dev/univ/nyanplay/DeviceShell': '''class DeviceShell {
 static String response; static int calls;static boolean slow;
 static String quote(String s){return s;}
 static String query(android.content.Context c,String cmd,String header,int timeout,java.util.function.BooleanSupplier valid,
                     java.util.function.LongSupplier remaining){
  assert remaining.getAsLong()==5000;
  assert header.equals("NYAN_STOCK_SOURCE") && cmd.contains("dev.univ.nyanplay.StockPreference /fixture/player");
  assert valid.getAsBoolean();calls++;
  if(slow)android.os.Handler.advance(6000);
  return response;
 }
}''',
'dev/univ/nyanplay/SourceTest': '''import android.os.*;
import dev.univ.nyanui.StockSource;
public class SourceTest {
 static boolean active;
 static class Answer extends ResultReceiver {
  final java.util.concurrent.CountDownLatch returned=new java.util.concurrent.CountDownLatch(1);
  int result=-1;
  Answer(){super(null);}
  public void send(int code,Bundle bundle){result=code;returned.countDown();}
 }
 public static void main(String[] args)throws Exception {
  android.content.Context app=new android.content.Context();
  StockSourceBinder b=new StockSourceBinder(app,()->active);
  assert !StockSource.request(b,new Answer());
  active=true;Binder.uid=21;assert !StockSource.request(b,new Answer());
  Binder.uid=20;app.pm.signature=-1;assert !StockSource.request(b,new Answer());
  assert DeviceShell.calls==0;
  app.pm.signature=0;
  for(String answer:new String[]{StockPreference.YES,"TIMEOUT","ROOT_UNAVAILABLE",null,"{}","late"}){
   DeviceShell.slow="late".equals(answer);DeviceShell.response=DeviceShell.slow?StockPreference.YES:answer;
   Answer cb=new Answer();assert StockSource.request(b,cb);
   assert cb.returned.await(2,java.util.concurrent.TimeUnit.SECONDS);
   assert cb.result==(StockPreference.YES.equals(answer)?1:0);
  }
  assert DeviceShell.calls==6;
  System.out.println("OK Bluetooth source IPC: identity, signature, active session, explicit confirmation, stale and failed reads");
 }
}''',
'dev/fio/livi/AudioStartupTest': '''
import android.content.*;import android.os.*;import android.media.AudioManager;import android.provider.Settings;
public class AudioStartupTest {
 // UNI-V platformservice.a.b registers type 2 once but posts its cached
 // AvrcpMediaInfo to all listeners on each register, even the same binder.
 static class MusicBus extends Binder {
  IBinder listener;String cache="first",display,artist="artist",album="record",shownArtist,shownAlbum;int requests,releases,rejections;boolean accepting=true,notifying,loseReply,silent;
  public String getInterfaceDescriptor(){return "com.iflytek.autofly.bluetoothservice.aidl.IBluetoothServiceAIDL";}
  public boolean transact(int op,Parcel d,Parcel r,int f)throws RemoteException {
   assert !notifying:"reentrant call during synchronous listener callback";
   IBinder token=d.readStrongBinder();assert d.readInt()==2;
   if(op==1){
    assert listener==null || listener==token;
    if(rejections>0){rejections--;r.writeInt(-1);return true;}
    listener=token;requests++;if(!silent)emit(1,cache);
    if(loseReply){loseReply=false;throw new RemoteException();}
   } else {assert op==2 && listener==token;listener=null;releases++;}
   r.writeInt(0);return true;
  }
  void playback(boolean playing)throws RemoteException {
   notifying=true;
   try{assert listener.transact(playing?2:1,Parcel.obtain(),Parcel.obtain(),0);}finally{notifying=false;}
  }
  void emit(int type,String name)throws RemoteException {
   if(type==1){cache=name;if(accepting){display=name;shownArtist=artist;shownAlbum=album;}}
   Parcel data=Parcel.obtain();data.writeInt(type);data.writeInt(type==1?1:0);
   if(type==1){data.writeString(name);data.writeString(artist);data.writeString(album);data.writeLong(123);}
   data.writeLong(45);notifying=true;
   try{assert listener.transact(4,data,Parcel.obtain(),0);}finally{notifying=false;}
  }
 }
 static class Reader extends Binder {
  int reads;boolean defer,dead,legacy;ResultReceiver callback;
  public boolean isBinderAlive(){return !dead;}
  public boolean transact(int o,Parcel d,Parcel r,int f) {
   assert o==1 && f==FLAG_ONEWAY && r==null;
   reads++;
   if(legacy)return false;
   callback=(ResultReceiver)d.readStrongBinder();
   assert d.dataAvail()==0;
   if(!defer)callback.send(1,null);
   return true;
  }
 }
 static void sourceTest()throws Exception {
  for(String scenario:new String[]{"confirm","other","unknown","timeout","legacy","dead","pause","lost","channel",
      "return","focus","service","connected","call","stop","lateReader","silent","camera","interrupted",
      "queuedFocus","queuedDisconnect","queuedVisibility","duringCheck","queuedPause","queuedConnected","queuedGone","queuedRoute"}) {
   Context hu=new Context();hu.available=hu.trackAvailable=hu.playerAvailable=true;
   Manager m=new Manager();ServiceManager.manager=m;
   Reader reader=new Reader();reader.defer=true;reader.legacy=scenario.equals("legacy");
   RaceAudio controls=new RaceAudio(hu,p->{});
   controls.foreground(true);controls.windowFocus(true);controls.follow(true);Handler.drain();
   controls.channel.projection(true,true,true,false);
   Audio selected=new Audio();selected.channel=10;hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);
   MusicBus bus=new MusicBus();hu.tracks.onServiceConnected(null,bus);Handler.drain();
   if(scenario.equals("lateReader")){settleRecovery();assert hu.wakes==0;}
   controls.sourceReader(reader);Handler.drain();Handler.advance(1100);
   assert reader.reads==1 && hu.wakes==0:scenario;
   int answer=1;
   if(scenario.startsWith("queued"))reader.callback.send(1,null);
   switch(scenario){
    case "other":answer=0;break;
    case "queuedPause":bus.playback(false);break;
    case "queuedRoute":m.source.changeQueued(0);m.source.changeQueued(2);break;
    case "queuedGone":hu.player.onServiceConnected(null,new Remote());hu.player.onServiceDisconnected(null);break;
    case "queuedConnected":hu.player.onServiceConnected(null,new Remote());break;
    case "queuedFocus":controls.windowFocus(false);controls.windowFocus(true);break;
    case "queuedVisibility":controls.foreground(false);controls.foreground(true);break;
    case "queuedDisconnect":controls.sourceReader(null);controls.sourceReader(new Reader());break;
    case "duringCheck":m.music.onRead=()->{controls.windowFocus(false);controls.windowFocus(true);};break;
    case "unknown":answer=2;break;
    case "timeout":Handler.advance(5000);break;
    case "dead":reader.dead=true;break;
    case "pause":bus.playback(false);bus.playback(true);break;
    case "lost":m.music.active=false;break;
    case "channel":selected.channel=1;break;
    case "return":m.source.change(0);m.source.change(2);break;
    case "focus":controls.windowFocus(false);controls.windowFocus(true);break;
    case "service":controls.sourceReader(null);controls.sourceReader(new Reader());break;
    case "connected":hu.player.onServiceConnected(null,new Remote());break;
    case "call":Intent hfp=new Intent("android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED");
     hfp.state=2;hu.events.onReceive(hu,hfp);break;
    case "stop":controls.follow(false);break;
    case "camera":controls.foreground(false);break;
    case "interrupted":Settings.System.tts=1;break;
   }
   if(reader.callback!=null && !scenario.equals("silent")){
    reader.callback.send(answer,null);reader.callback.send(1,null);
   }
   Handler.drain();
   if(bus.listener!=null){
    for(int i=0;i<10000;i++)bus.emit(2,null);
    bus.emit(1,"changed");
   }
   settleRecovery();Settings.System.tts=0;
   assert hu.wakes==(scenario.equals("confirm")||scenario.equals("lateReader")?1:0):scenario;
   assert reader.reads==1 && m.music.ops==0 && m.source.switches==0 && selected.writes==0:scenario;
   controls.follow(false);Handler.drain();
  }
 }
 static void pauseBeforeService()throws Exception {
  Context hu=new Context();hu.trackAvailable=hu.playerAvailable=true;
  StockTrack tracks=new StockTrack(hu,new Handler(),()->true,()->true,()->true,new java.util.concurrent.atomic.AtomicLong());
  tracks.player.sourceReader(new Reader());tracks.follow(true);tracks.playback(false);
  hu.tracks.onServiceConnected(null,new MusicBus());settleRecovery();
  assert hu.wakes==0:"late metadata service forgot AVRCP pause";
  tracks.follow(false);tracks.disconnected();tracks.follow(true);settleRecovery();
  assert hu.wakes==1:"previous phone pause blocked new phone";
  tracks.close();
 }
 static void coldPlayerTest()throws Exception {
  sourceTest();pauseBeforeService();clusterTest();lateClusterTest();warmupTest();
  int focus=AudioManager.requests;
  for(String scenario:new String[]{"lateMusic","started","warm","paused","pauseEvent","hidden","focus","channel","call","tts",
      "route","profile","closed","timeout","denied","lateFocus","switch","null","death","cancel","lateChannel","reconnect",
      "returnToBt","routeDuringRead","cancelFocus","cancelHidden","closeWhileStarting","pauseReturn","pauseAway",
      "resumeAway","pauseServiceRestart","refused","passiveRestart"}) {
   Context hu=new Context();hu.available=hu.trackAvailable=hu.playerAvailable=true;
   Manager m=new Manager();ServiceManager.manager=m;
   RaceAudio controls=new RaceAudio(hu,p->{});
   Reader reader=new Reader();controls.sourceReader(reader);
   controls.foreground(true);controls.windowFocus(!scenario.equals("lateFocus"));controls.follow(true);Handler.drain();
   controls.channel.projection(true,true,true,false);
   Audio selected=new Audio();selected.channel=10;
   if(!scenario.equals("lateChannel")){hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);}
   MusicBus bus=new MusicBus();bus.accepting=false;hu.tracks.onServiceConnected(null,bus);Handler.drain();
   Remote stock=new Remote();stock.route="26";stock.music=bus;
   Handler.advance(400);assert hu.wakes==0:"must allow passive bind first";
   boolean eligible=false;
   switch(scenario) {
    case "returnToBt":m.source.change(0);m.source.change(2);eligible=true;break;
    case "passiveRestart":
     hu.player.onServiceConnected(null,stock);settleRecovery();
     assert reader.reads==0;hu.player.onBindingDied(null);Handler.drain();Handler.advance(1100);
     assert hu.playerBinds==2;eligible=true;break;
    case "lateMusic":
     m.music.active=false;Handler.advance(800);assert hu.wakes==0 && reader.reads==0;
     m.music.active=true;Handler.advance(500);eligible=true;break;
    case "warm":hu.player.onServiceConnected(null,stock);break;
    case "paused":m.music.active=false;break;
    case "pauseEvent":bus.playback(false);break;
    case "pauseServiceRestart":
     bus.playback(false);hu.tracks.onServiceDisconnected(null);Handler.drain();
     hu.tracks.onServiceConnected(null,new MusicBus());break;
    case "hidden":controls.foreground(false);break;
    case "focus":controls.windowFocus(false);break;
    case "channel":selected.channel=1;break;
    case "call":Intent hfp=new Intent("android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED");
     hfp.state=2;hu.events.onReceive(hu,hfp);break;
    case "tts":Settings.System.tts=1;break;
    case "route":m.source.current=3;break;
    case "pauseReturn":bus.playback(false);m.source.change(0);m.source.change(2);break;
    case "pauseAway":m.source.change(0);bus.playback(false);m.source.change(2);break;
    case "resumeAway":bus.playback(false);m.source.change(0);bus.playback(true);m.source.change(2);eligible=true;break;
    case "routeDuringRead":m.music.onRead=()->m.source.current=3;break;
    case "profile":m.music.a2dp=false;break;
    case "closed":controls.follow(false);break;
    case "lateFocus":settleRecovery();assert hu.wakes==0;controls.windowFocus(true);eligible=true;break;
    case "lateChannel":settleRecovery();assert hu.wakes==0;
     hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);eligible=true;break;
    default:eligible=true;
   }
   hu.denyWake=scenario.equals("denied");
   if(scenario.equals("refused"))hu.playerAvailable=false;
   Handler.drain();Handler.advance(1100);
   if(eligible) {
    assert hu.wakes==1:scenario;
    ServiceConnection first=hu.wake;
    switch(scenario) {
     case "started":
      bus.accepting=true;first.onServiceConnected(null,stock);hu.player.onServiceConnected(null,stock);break;
     case "denied":case "refused":case "switch":m.source.change(3);break;
     case "reconnect":m.source.change(3);m.source.change(2);break;
     case "null":first.onNullBinding(null);break;
     case "death":first.onBindingDied(null);break;
     case "cancel":bus.playback(false);break;
     case "cancelFocus":controls.windowFocus(false);break;
     case "cancelHidden":controls.foreground(false);break;
     case "closeWhileStarting":controls.follow(false);break;
    }
    Handler.drain();
    if(scenario.startsWith("cancel") || scenario.equals("closeWhileStarting")
        || scenario.equals("started") || scenario.equals("death") || scenario.equals("null")
        || scenario.equals("denied") || scenario.equals("switch"))assert hu.wakeReleases==1:scenario;
    settleRecovery();
    assert hu.wakeReleases==1:scenario;
    if(scenario.equals("started"))assert "first".equals(bus.display) && bus.requests==2;
    int reads=m.music.profileReads;
    if(bus.listener!=null)for(int n=0;n<10000;n++)bus.emit(2,"pos");
    settleRecovery();assert m.music.profileReads==reads;
    first.onServiceConnected(null,stock);
    if(bus.listener!=null){bus.playback(true);bus.emit(1,"next");}
   }
   settleRecovery();Settings.System.tts=0;
   assert reader.reads==(eligible?1:0) && hu.wakes==(eligible?1:0):scenario;
   // Failed binds must not disable the existing Bluetooth priority setting.
   int expectedSwitches=scenario.equals("denied") || scenario.equals("refused")?1:0;
   assert m.source.switches==expectedSwitches && selected.writes==0 && m.music.ops==0 && focus==AudioManager.requests:scenario;
   controls.follow(false);Handler.drain();assert hu.wakeReleases==hu.wakes:scenario;
   if(scenario.equals("started")){
    // Returning from another audio route must not count as a new projection.
    for(int pass=0;pass<2;pass++){
     if(pass==1)controls.newProjection();
     controls.follow(true);Handler.drain();controls.channel.projection(true,true,true,false);
     hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);
     hu.tracks.onServiceConnected(null,new MusicBus());settleRecovery();
     assert hu.wakes==1+pass && hu.wakes==hu.wakeReleases;
     controls.follow(false);Handler.drain();
    }
   }
  }
 }
 static void registrationTest()throws Exception {
  Context hu=new Context();
  Manager m=new Manager();ServiceManager.manager=m;
  RaceAudio controls=new RaceAudio(hu,p->{});controls.follow(true);Handler.drain();
  assert hu.trackBinds==1;hu.trackAvailable=true;
  Handler.advance(1500);assert hu.trackBinds==2:"transient bind failure";
  m.music.remote=0;
  MusicBus bus=new MusicBus();hu.tracks.onServiceConnected(null,bus);Handler.drain();
  assert bus.requests==0;
  m.music.remote=2;Handler.advance(1500);Handler.advance(1500);Handler.advance(3000);
  assert bus.requests==1:"readiness was not retried";
  controls.follow(false);Handler.drain();assert bus.releases==1;
  Context retry=new Context();retry.trackAvailable=true;
  RaceAudio resub=new RaceAudio(retry,p->{});resub.follow(true);Handler.drain();
  MusicBus slow=new MusicBus();slow.rejections=1;retry.tracks.onServiceConnected(null,slow);Handler.drain();
  assert slow.requests==0;Handler.advance(1500);Handler.advance(1500);Handler.advance(3000);
  assert slow.requests==1 && retry.trackBinds==1:"registration not retried";
  resub.follow(false);Handler.drain();assert slow.releases==1;
  Context dropped=new Context();dropped.trackAvailable=dropped.playerAvailable=true;
  m.music.active=true;
  RaceAudio repaired=new RaceAudio(dropped,p->{});repaired.follow(true);Handler.drain();
  MusicBus missing=new MusicBus();missing.loseReply=true;missing.accepting=false;
  Remote stock=new Remote();stock.route="26";stock.type=0;stock.music=missing;
  dropped.player.onServiceConnected(null,stock);dropped.tracks.onServiceConnected(null,missing);Handler.drain();
  Handler.advance(500);assert missing.requests==1 && stock.queries==0;
  Handler.advance(500);assert missing.requests==2 && missing.display==null;
  missing.accepting=true;settleRecovery();
  assert missing.requests==3 && stock.queries==4 && "first".equals(missing.display);
  repaired.follow(false);Handler.drain();assert missing.releases==1;
  Context silent=new Context();silent.trackAvailable=true;
  RaceAudio timeout=new RaceAudio(silent,p->{});timeout.follow(true);Handler.drain();
  ServiceConnection stale=silent.tracks;Handler.advance(5500);Handler.advance(1500);
  assert silent.trackBinds==2 && silent.trackReleases==1:"missing bind timeout";
  MusicBus late=new MusicBus();stale.onServiceConnected(null,late);Handler.drain();
  assert late.requests==0:"late connection registered after timeout";
  for(int n=0;n<10;n++)Handler.advance(5500);
  assert silent.trackBinds==3 && silent.trackReleases==3;
  timeout.follow(false);Handler.drain();
  Context absent=new Context();RaceAudio lost=new RaceAudio(absent,p->{});lost.follow(true);Handler.drain();
  for(int n=0;n<20;n++)Handler.advance(1500);
  assert absent.trackBinds==3:"unbounded binds";
  lost.follow(false);Handler.drain();
  Context gone=new Context();RaceAudio close=new RaceAudio(gone,p->{});close.follow(true);Handler.drain();
  close.follow(false);Handler.drain();Handler.advance(3000);
  assert gone.trackBinds==1:"bind after close";
 }
 static void warmupTest()throws Exception{
  for(String scenario:new String[]{"pause","change","close","focus"}){
   Context hu=new Context();hu.available=hu.trackAvailable=true;
   Manager m=new Manager();ServiceManager.manager=m;
   Cluster cluster=m.cluster=new Cluster();cluster.transportReady=false;
   RaceAudio controls=new RaceAudio(hu,p->{});
   controls.foreground(true);controls.windowFocus(true);controls.follow(true);Handler.drain();
   controls.channel.projection(true,true,true,false);
   Audio selected=new Audio();selected.channel=10;
   hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);
   MusicBus bus=new MusicBus();hu.tracks.onServiceConnected(null,bus);Handler.drain();Handler.advance(1000);
   assert cluster.calls==1 && cluster.delivered==0;
   if(scenario.equals("close")){
    IBinder old=m.watch;
    controls.follow(false);Handler.drain();assert m.watch==null;
    Parcel d=Parcel.obtain();d.writeInt(1);old.transact(1,d,Parcel.obtain(),0);
    settleRecovery();assert cluster.calls==1;continue;
   }
   if(scenario.equals("pause"))bus.playback(false);
   if(scenario.equals("change"))bus.emit(1,"next");
   if(scenario.equals("focus"))controls.windowFocus(false);
   Handler.drain();Handler.advance(1000);
   if(scenario.equals("focus")){controls.windowFocus(true);Handler.drain();Handler.advance(1000);}
   cluster.transportReady=true;settleRecovery();
   if(scenario.equals("pause")){
    assert cluster.delivered==0;bus.playback(true);settleRecovery();
   }
   assert cluster.delivered==1:scenario;
   assert cluster.payload.contains(scenario.equals("change")?"songName=next":"songName=first");
   controls.follow(false);Handler.drain();
  }
 }
 static void lateClusterTest()throws Exception{
  Context hu=new Context();hu.available=hu.trackAvailable=true;
  Manager m=new Manager();ServiceManager.manager=m;
  Cluster cluster=m.cluster=new Cluster();
  RaceAudio controls=new RaceAudio(hu,p->{});
  controls.foreground(true);controls.windowFocus(true);controls.follow(true);Handler.drain();
  controls.channel.projection(true,true,true,false);
  MusicBus bus=new MusicBus();bus.loseReply=true;bus.cache="Мой «трек»";
  hu.tracks.onServiceConnected(null,bus);settleRecovery();
  assert bus.requests==2 && cluster.calls==0;
  Audio selected=new Audio();selected.channel=10;
  hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);settleRecovery();
  assert cluster.calls==2 && cluster.payload.contains("songName=Мой «трек»");
  m.connection(false);m.cluster=null;settleRecovery();
  cluster=m.cluster=new Cluster();m.connection(true);m.connection(true);settleRecovery();
  assert cluster.calls==2 && cluster.payload.contains("Мой «трек»");
  controls.windowFocus(false);bus.emit(1,bus.cache);settleRecovery();
  controls.windowFocus(true);settleRecovery();assert cluster.calls==3;
  Settings.System.tts=1;bus.emit(1,"navigation");settleRecovery();
  assert cluster.calls==3;
  Settings.System.tts=0;bus.emit(1,"");settleRecovery();assert cluster.calls==3;
  controls.follow(false);Handler.drain();
  System.out.println("OK cluster late BT, lost registration reply, no player, first title, TTS, deduplication and pause");
 }
 static void clusterTest()throws Exception{
  Context hu=new Context();hu.available=hu.trackAvailable=hu.playerAvailable=true;
  Manager m=new Manager();ServiceManager.manager=m;
  RaceAudio controls=new RaceAudio(hu,p->{});
  controls.foreground(true);controls.windowFocus(true);controls.follow(true);Handler.drain();
  controls.channel.projection(true,true,true,false);
  Audio selected=new Audio();selected.channel=10;
  hu.connection.onServiceConnected(null,selected);waitSelected(controls.channel);
  MusicBus bus=new MusicBus();hu.tracks.onServiceConnected(null,bus);Handler.drain();
  Remote stock=new Remote();stock.route="26";stock.type=0;stock.music=bus;
  controls.windowFocus(false);
  hu.player.onServiceConnected(null,stock);settleRecovery();
  controls.windowFocus(true);Handler.drain();Handler.advance(1000);
  Cluster cluster=m.cluster=new Cluster();cluster.transportReady=false;
  Handler.advance(1000);assert cluster.calls==1 && cluster.delivered==0;
  String first=cluster.payload;cluster.transportReady=true;settleRecovery();
  assert first.equals(cluster.payload) && cluster.delivered==1;
  assert cluster.calls==2 && cluster.payload.contains("songName=first") && cluster.payload.contains("singerName=artist");
  for(int n=0;n<100;n++){bus.emit(2,"");bus.emit(1,"first");}
  settleRecovery();assert cluster.calls==2;
  bus.emit(1,"second");bus.emit(1,"third");settleRecovery();
  assert cluster.calls==3 && cluster.payload.contains("songName=third");
  assert cluster.payload.contains("sourceID=") && cluster.payload.contains("programName=third");
  bus.emit(1,"paused");bus.playback(false);settleRecovery();assert cluster.calls==3;
  bus.playback(true);settleRecovery();assert cluster.calls==4;
  Intent hfp=new Intent("android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED");
  hfp.state=2;hu.events.onReceive(hu,hfp);settleRecovery();assert cluster.calls==4;
  hfp.state=0;hu.events.onReceive(hu,hfp);settleRecovery();
  assert cluster.calls==5 && cluster.payload.contains("songName=paused");
  hfp.state=2;hu.events.onReceive(hu,hfp);bus.emit(1,"incoming");settleRecovery();assert cluster.calls==5;
  hfp.state=0;hu.events.onReceive(hu,hfp);settleRecovery();
  assert cluster.calls==6 && cluster.payload.contains("songName=incoming");
  m.music.active=false;bus.playback(false);hfp.state=2;hu.events.onReceive(hu,hfp);
  hfp.state=0;hu.events.onReceive(hu,hfp);settleRecovery();assert cluster.calls==6;
  m.music.active=true;bus.playback(false);settleRecovery();
  hfp.state=2;hu.events.onReceive(hu,hfp);settleRecovery();assert cluster.calls==6;
  hfp.state=0;hu.events.onReceive(hu,hfp);settleRecovery();assert cluster.calls==7;
  bus.playback(true);settleRecovery();assert cluster.calls==7;
  bus.playback(false);bus.playback(true);settleRecovery();
  assert cluster.calls==8 && cluster.payload.contains("songName=incoming");
  hfp.state=2;hu.events.onReceive(hu,hfp);bus.playback(false);settleRecovery();
  assert cluster.calls==8;
  hfp.state=0;hu.events.onReceive(hu,hfp);settleRecovery();assert cluster.calls==9;
  for(int n=0;n<100;n++)bus.playback(true);
  settleRecovery();assert cluster.calls==9;
  hfp.state=2;hu.events.onReceive(hu,hfp);bus.playback(false);settleRecovery();
  m.music.active=false;hfp.state=0;hu.events.onReceive(hu,hfp);
  Handler.drain();Handler.advance(1000);assert cluster.calls==9;
  bus.playback(false);Handler.drain();Handler.advance(1000);assert cluster.calls==9;
  m.music.active=true;settleRecovery();assert cluster.calls==10;
  bus.emit(1,"other");m.source.change(3);settleRecovery();assert cluster.calls==10;
  assert hu.wakes==0 && m.music.plays==0;
  controls.follow(false);Handler.drain();assert m.watch==null;
 }
 static void settleRecovery(){
  Handler.drain();for(int i=0;i<12;i++)Handler.advance(500);
 }
 static void recoveryTest()throws Exception {
  Context hu=new Context();hu.trackAvailable=hu.playerAvailable=true;
  int focus=AudioManager.requests;
  Manager m=new Manager();ServiceManager.manager=m;m.music.active=true;
  RaceAudio controls=new RaceAudio(hu,p->{});controls.foreground(false);controls.follow(true);Handler.drain();
  MusicBus bus=new MusicBus();bus.accepting=false;hu.tracks.onServiceConnected(null,bus);settleRecovery();
  assert hu.playerBinds==1:"no background connection to the stock player";
  assert bus.display==null && bus.requests==1:"broadcast without a player";
  Remote stock=new Remote();stock.route="26";stock.type=0;stock.music=bus;
  bus.accepting=true;hu.player.onServiceConnected(null,stock);settleRecovery();
  assert "first".equals(bus.display) && stock.reads>0:"missed music already in progress";
  assert "Stock metadata result CURRENT".equals(android.util.Log.metadata);
  int after=bus.requests,reads=stock.reads;
  for(int n=0;n<10000;n++)bus.emit(2,null);
  for(int n=0;n<100;n++)bus.emit(1,"first");
  settleRecovery();assert bus.requests==after && stock.reads==reads;
  bus.emit(1,"second");settleRecovery();
  assert bus.requests==after && stock.reads==reads+1:"current track replayed";
  assert stock.queries==2*stock.reads;
  reads=stock.reads;
  after=bus.requests;
  m.music.active=false;bus.playback(false);settleRecovery();
  bus.display="stale";bus.playback(true);settleRecovery();
  assert bus.requests==after && stock.reads==reads:"A2DP was paused";
  bus.playback(false);Handler.drain();
  m.music.active=true;bus.playback(true);Handler.drain();bus.playback(false);settleRecovery();
  assert bus.requests==after:"pending recovery after pause";
  m.music.active=false;bus.playback(true);Handler.drain();Handler.advance(1100);
  assert bus.requests==after;
  m.music.active=true;settleRecovery();
  assert "second".equals(bus.display):"playing state lagged behind start without another callback";
  m.music.active=false;bus.playback(false);bus.playback(true);Handler.drain();Handler.advance(1100);
  bus.playback(false);bus.display="old";m.music.active=true;settleRecovery();
  assert "old".equals(bus.display):"pause did not cancel retry";
  bus.playback(true);settleRecovery();assert "second".equals(bus.display);
  int resumed=bus.requests,checks=stock.reads;
  for(int n=0;n<20;n++){bus.playback(true);Handler.drain();Handler.advance(1000);}
  assert bus.requests==resumed && stock.reads==checks:"duplicate start polled player";
  hu.player.onServiceDisconnected(null);Handler.drain();bus.display="old";
  Remote radio=new Remote();radio.route="11";radio.type=2;
  hu.player.onServiceConnected(null,radio);settleRecovery();
  assert radio.reads==0 && bus.requests==resumed;
  hu.player.onServiceDisconnected(null);Handler.drain();hu.player.onServiceConnected(null,stock);settleRecovery();
  assert "second".equals(bus.display):"service reconnect";
  int current=bus.requests;
  bus.playback(false);bus.playback(true);settleRecovery();
  assert bus.requests==current:"already up to date";
  bus.display="stale";stock.malformed=true;
  bus.playback(false);bus.playback(true);settleRecovery();
  assert bus.requests==current:"unexpected OEM parcel";
  stock.malformed=false;stock.empty=true;
  bus.playback(false);bus.playback(true);settleRecovery();
  assert bus.requests==current+2:"valid empty AudioParcel was not repaired";
  stock.empty=false;
  stock.route="01";stock.type=-1;bus.display=null;bus.accepting=false;
  bus.playback(false);bus.playback(true);settleRecovery();
  assert bus.requests==current+3 && bus.display==null;
  assert "Stock metadata result IDLE".equals(android.util.Log.metadata):"idle mistaken for confirmed recovery";
  bus.accepting=true;
  stock.route="26";stock.type=0;
  bus.display="old";bus.playback(false);bus.playback(true);Handler.drain();
  Intent hfp=new Intent("android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED");hfp.state=2;
  hu.events.onReceive(hu,hfp);settleRecovery();
  assert bus.requests==current+3 && hu.playerUnbinds==1:"recovery during call";
  hfp.state=0;hu.events.onReceive(hu,hfp);Handler.drain();
  hu.player.onServiceConnected(null,stock);settleRecovery();
  assert "second".equals(bus.display) && bus.requests==current+4:"return from call";
  ServiceConnection dead=hu.player;dead.onBindingDied(null);Handler.drain();
  hu.playerAvailable=false;Handler.advance(1100);hu.playerAvailable=true;Handler.advance(1100);
  assert hu.player!=dead && hu.playerBinds==4;
  int old=stock.queries;
  dead.onServiceConnected(null,stock);settleRecovery();assert stock.queries==old;
  hu.player.onServiceConnected(null,stock);bus.accepting=false;bus.display="old";settleRecovery();
  assert bus.requests==current+6 && stock.queries==old+4:"unexpected readback or replay count";
  assert "Stock metadata result STALE".equals(android.util.Log.metadata);
  assert hu.binds==0 && m.source.switches==0 && m.music.ops==0 && focus==AudioManager.requests:"recovery changed focus/source or playback";
  ServiceConnection stale=hu.player;controls.follow(false);Handler.drain();
  assert hu.playerUnbinds==4;int end=stock.queries;
  stale.onServiceConnected(null,stock);settleRecovery();assert stock.queries==end;
 }
 static void missingTitle()throws Exception {
  for(String initial:new String[]{"26","01",null}){
   Context hu=new Context();hu.trackAvailable=hu.playerAvailable=true;
   StockTrack tracks=new StockTrack(hu,new Handler(),()->true,()->true,()->false,new java.util.concurrent.atomic.AtomicLong());
   tracks.follow(true);
   MusicBus bus=new MusicBus();bus.accepting=false;
   Remote stock=new Remote();stock.route=initial;stock.type=-1;stock.music=bus;
   hu.tracks.onServiceConnected(null,bus);hu.player.onServiceConnected(null,stock);
   Handler.drain();Handler.advance(1100);
   assert bus.display==null;
   stock.route="26";stock.type=0;bus.accepting=true;
   settleRecovery();
   assert "first".equals(bus.display) && bus.requests==(initial==null?2:3);
   int sent=bus.requests;settleRecovery();assert bus.requests==sent;
   tracks.close();Handler.drain();
  }
  for(String source:new String[]{"26","01","other"}){
   Context hu=new Context();hu.trackAvailable=hu.playerAvailable=true;
   StockTrack tracks=new StockTrack(hu,new Handler(),()->true,()->true,()->false,new java.util.concurrent.atomic.AtomicLong());
   tracks.follow(true);
   MusicBus bus=new MusicBus();bus.silent=true;
   hu.tracks.onServiceConnected(null,bus);Handler.drain();
   assert bus.requests==1;
   Remote stock=new Remote();stock.route=source;stock.music=bus;
   hu.player.onServiceConnected(null,stock);Handler.drain();
   tracks.projectionChanged(false);
   bus.silent=false;bus.accepting=false;settleRecovery();
   assert bus.requests==(source.equals("26")?3:1):bus.requests;
   bus.accepting=true;tracks.projectionChanged(true);settleRecovery();
   if(source.equals("26"))assert "first".equals(bus.display) && bus.requests==4;
   else assert bus.requests==1;
   tracks.close();Handler.drain();
  }
 }
 static void trackTest()throws Exception {
  Context hu=new Context();hu.trackAvailable=hu.playerAvailable=true;
  Manager m=new Manager();ServiceManager.manager=m;m.music.active=true;
  RaceAudio controls=new RaceAudio(hu,p->{});controls.follow(true);Handler.drain();
  assert hu.trackBinds==1:"no background Bluetooth metadata subscription";
  MusicBus bus=new MusicBus();bus.accepting=false;hu.tracks.onServiceConnected(null,bus);Handler.drain();
  assert bus.display==null && bus.requests==1:"broadcast without a player";
  Remote stock=new Remote();stock.route="26";stock.music=bus;
  hu.player.onServiceConnected(null,stock);bus.accepting=true;settleRecovery();
  assert bus.requests==2 && "first".equals(bus.display):"first title lost or replayed repeatedly";
  int queries=stock.queries;
  for(int n=0;n<10000;n++)bus.emit(2,null);
  for(int n=0;n<100;n++)bus.emit(1,"first");
  settleRecovery();assert bus.requests==2 && stock.queries==queries;
  // Two dropped updates, only the last one matters.
  bus.accepting=false;bus.emit(1,"second");bus.emit(1,"third");Handler.drain();
  assert "first".equals(bus.display);bus.accepting=true;settleRecovery();
  assert "third".equals(bus.display) && bus.requests==3 && stock.queries==queries+4:"lost title or echo loop";
  bus.emit(1,"next");Handler.drain();m.source.change(3);settleRecovery();
  assert bus.requests==3 && m.source.switches==0;
  m.source.change(2);hu.player.onServiceConnected(null,stock);settleRecovery();
  assert bus.requests==3:"replayed current on return";
  Intent hfp=new Intent("android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED");hfp.state=2;
  hu.events.onReceive(hu,hfp);bus.accepting=false;bus.emit(1,"during call");settleRecovery();
  assert bus.requests==3;hfp.state=0;hu.events.onReceive(hu,hfp);bus.accepting=true;
  hu.player.onServiceConnected(null,stock);settleRecovery();assert bus.requests==4;
  bus.accepting=false;bus.artist="other";bus.emit(1,"during call");bus.accepting=true;settleRecovery();
  assert bus.requests==5:"same title but another artist";
  bus.accepting=false;bus.album="other";bus.emit(1,"during call");bus.accepting=true;settleRecovery();
  assert bus.requests==6:"same title and artist but another album";
  bus.emit(1,"before tts");Handler.drain();Settings.System.tts=1;ContentResolver.observer.onChange(false);
  settleRecovery();assert bus.requests==6;
  Settings.System.tts=0;ContentResolver.observer.onChange(false);
  hu.player.onServiceConnected(null,stock);settleRecovery();assert bus.requests==6;
  bus.accepting=false;bus.emit(1,"while switching");Handler.drain();m.source.current=3;settleRecovery();
  assert bus.requests==6:"stale source";m.source.current=2;
  bus.emit(1,"profile down");Handler.drain();m.music.a2dp=false;settleRecovery();
  assert bus.requests==6:"profile disconnected without broadcast";m.music.a2dp=true;
  bus.emit(1,"old service");Handler.drain();hu.tracks.onServiceDisconnected(null);Handler.drain();
  MusicBus replacement=new MusicBus();stock.music=replacement;hu.tracks.onServiceConnected(null,replacement);Handler.drain();
  bus.emit(1,"stale");settleRecovery();
  assert bus.requests==6 && replacement.requests==1;
  replacement.emit(1,"last");Handler.drain();controls.follow(false);settleRecovery();
  assert replacement.requests==1 && replacement.releases==1 && hu.trackReleases==1 && m.music.ops==0;
  assert hu.binds==0 && m.source.switches==0;
 }
 static class Remote extends Binder {
 int queries,reads;String route="01";int type=-1;MusicBus music;boolean malformed,empty;
 public String getInterfaceDescriptor(){return "com.iflytek.autofly.mediarpc.IRemoteInterface";}
 public boolean transact(int o,Parcel d,Parcel r,int f){
  queries++;
  if(o==18)r.writeString(route);
  else if(o==17)r.writeInt(type);
  else {
   assert o==14 && "26".equals(route) && d.readInt()==0:"unexpected MediaGroup command "+o;
   assert !music.notifying;reads++;
   r.writeInt(1);r.writeInt(0);r.writeInt(21);r.writeString("java.lang.Class");
   r.writeInt(malformed?Integer.MAX_VALUE:4);r.writeInt(1234);
   if(empty){r.writeInt(-1);return true;}
   r.writeInt(4);r.writeString("com.iflytek.autofly.mediarpc.MusicParcel");
   r.writeInt(0);r.writeString(music.shownAlbum);r.writeString("123");r.writeString("");
   r.writeString(music.shownArtist);r.writeString(music.display);r.writeString("26");
  }
  return true;
 }
 }
 static class Audio extends Binder {volatile int channel=1,writes;public String getInterfaceDescriptor(){return "com.iflytek.autofly.audioservice.aidl.IAudioServiceAIDL";}
 public boolean transact(int op,Parcel d,Parcel r,int f){if(op==26){channel=d.readInt();writes++;}r.writeInt(channel);return true;}}
 static class Source extends Binder {
 IBinder callback; int current=2, switches;
 void change(int next)throws Exception {changeQueued(next);Handler.drain();}
 void changeQueued(int next)throws Exception {
   Parcel d=Parcel.obtain();d.writeInt(next);d.writeInt(current);current=next;
   callback.transact(1,d,Parcel.obtain(),0);
 }
 public String getInterfaceDescriptor(){return "com.incall.serversdk.source.ISourceManager";}public boolean transact(int o,Parcel d,Parcel r,int f){if(o==3)callback=d.readStrongBinder();if(o==5)r.writeInt(current);if(o==1){assert d.readInt()==2;switches++;current=2;}return true;}}
 static class Music extends Binder {Runnable onRead;boolean active=true,a2dp=true;int ops,last,plays,remote=2,profileReads;public String getInterfaceDescriptor(){return "com.incall.serversdk.bluetooth.music.IBluetoothMusicManager";}public boolean transact(int o,Parcel d,Parcel r,int f){if(o==2){r.writeInt(a2dp?1:0);return true;}if(o==3){profileReads++;r.writeInt(remote);return true;}if(o==8||o==9||o==11||o==12){ops++;last=o;if(o==8){plays++;active=true;}if(o==9)active=false;return true;}assert o==5;if(onRead!=null)onRead.run();r.writeInt(active?1:0);return true;}}
 static class Cluster extends Binder {
  int calls,delivered;boolean transportReady=true;String payload;
  public String getInterfaceDescriptor(){return "com.incall.serversdk.interactive.IDouInteractiveManager";}
  public boolean transact(int o,Parcel d,Parcel r,int f){
   assert o==37 && f==0;
   calls++;payload=d.readString();if(transportReady)delivered++;
   assert payload.contains("sourceType=20") && payload.contains("playStatus=2");
   return true;
  }
 }
 static class Manager extends Binder {
 IBinder watch;
 void connection(boolean up)throws Exception{
  Parcel d=Parcel.obtain();d.writeInt(up?1:0);
  assert watch.transact(1,d,Parcel.obtain(),0);
  Handler.drain();
 }
 Cluster cluster;Source source=new Source();Music music=new Music();public String getInterfaceDescriptor(){return "com.incall.serversdk.server.ISvrManager";}public boolean transact(int o,Parcel d,Parcel r,int f){String name=d.readString();
 if(o==4 || o==5){
  assert name.equals("com.incall.double.INTERACTIVE_SERVICE");
  IBinder callback=d.readStrongBinder();
  if(o==4){assert watch==null;watch=callback;}
  else{assert watch==callback;watch=null;}
  return true;
 }
 assert o==6;
 r.writeStrongBinder(name.equals("com.incall.SOURCE_SERVICE")?source:name.equals("com.incall.double.INTERACTIVE_SERVICE")?cluster:music);return true;}}
 static void waitSelected(ChanganAudio channel)throws Exception {
  for(int n=0;n<250&&!channel.bluetoothNow();n++){Thread.sleep(5);Handler.drain();}
  assert channel.bluetoothNow();
 }
 public static void main(String[] args)throws Exception {
  Context c=new Context();ChanganAudio audio=new ChanganAudio(c,()->{});audio.follow(true);assert c.binds==1;
  c.available=true;Handler.advance(1000);assert c.binds==2;Audio service=new Audio();c.connection.onServiceConnected(null,service);waitSelected(audio);
  for(int i=0;i<20;i++){audio.follow(true);Handler.advance(1000);}assert c.binds==2&&service.writes==1:"successful source selected again";
  audio.follow(false);
  Context slow=new Context();slow.available=true;ChanganAudio timed=new ChanganAudio(slow,()->{});timed.follow(true);ServiceConnection stale=slow.connection;
  Handler.advance(5000);assert slow.unbounds==1;Handler.advance(1000);assert slow.binds==2;
  Audio staleService=new Audio();stale.onServiceConnected(null,staleService);assert staleService.writes==0:"late timed-out connection wrote";
  timed.follow(false);Handler.advance(1000);assert slow.binds==2;
  Context protectedContext=new Context();protectedContext.available=true;ChanganAudio protectedAudio=new ChanganAudio(protectedContext,()->{});protectedAudio.follow(true);
  Audio protectedSource=new Audio();protectedSource.channel=9;protectedContext.connection.onServiceConnected(null,protectedSource);Thread.sleep(40);
  assert protectedSource.writes==0;protectedSource.channel=1;
  waitSelected(protectedAudio);
  assert protectedSource.channel==10 && protectedSource.writes==1:"protected marked selected";
  protectedAudio.follow(false);
  Context missing=new Context();ChanganAudio unavailable=new ChanganAudio(missing,()->{});unavailable.follow(true);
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
  Manager cold=new Manager();cold.music.active=false;cold.music.remote=0;cold.music.a2dp=false;
  ServiceManager.manager=cold;Context hu=new Context();hu.available=hu.playerAvailable=true;
  RaceAudio controls=new RaceAudio(hu,p->{});controls.autoplay(false);controls.foreground(true);controls.follow(true);Handler.drain();
  ChanganAudio channel=controls.channel;
  channel.projection(true,true,controls.transportReady(),false);
  assert !controls.transportReady() && hu.binds==0;
  Intent profile=new Intent("android.bluetooth.avrcp-controller.profile.action.CONNECTION_STATE_CHANGED");
  profile.state=2;cold.music.remote=2;hu.events.onReceive(hu,profile);Handler.drain();
  assert !controls.transportReady():"missing A2DP";
  Intent stream=new Intent("android.bluetooth.a2dp-sink.profile.action.CONNECTION_STATE_CHANGED");
  stream.state=2;hu.events.onReceive(hu,stream);Handler.drain();
  assert !controls.transportReady();
  cold.music.a2dp=true;Handler.advance(1000);
  assert controls.transportReady():"binder caught up after broadcast";
  int reads=cold.music.profileReads;Handler.advance(10000);assert reads==cold.music.profileReads;
  channel.projection(false,true,true,false);
  channel.projection(true,false,true,false);
  assert hu.binds==0:"wrong route or camera";
  for(int n=0;n<100;n++)channel.projection(true,true,controls.transportReady(),false);
  assert hu.binds==1;
  Audio selected=new Audio();hu.connection.onServiceConnected(null,selected);
  for(int i=0;i<200&&!channel.bluetoothNow();i++){Thread.sleep(5);Handler.drain();}
  assert channel.bluetoothNow();
  assert selected.channel==10 && selected.writes==1 && cold.music.plays==0;
  controls.wheel(new android.view.KeyEvent(87,0));Handler.drain();
  Remote stock=new Remote();hu.player.onServiceConnected(null,stock);Handler.drain();
  controls.wheel(new android.view.KeyEvent(87,1));Handler.drain();
  assert cold.music.ops==0:"split key across service connection";
  for(int n=0;n<10000;n++) {
   channel.projection(true,true,controls.transportReady(),false);
  }
  assert hu.playerBinds==1 && stock.queries==0 && hu.binds==1 && selected.writes==1;
  for(int n=0;n<16;n++) {
   int queries=stock.queries;
   stock.route=n==0?"26":n==1?"21":"01";stock.type=n==2?2:-1;
   selected.channel=n==3?9:10;
   android.view.KeyEvent down=new android.view.KeyEvent(87,0),up=new android.view.KeyEvent(87,1);
   if(n!=4)controls.wheel(down);
   Handler.drain();
   if(n==5)stock.route="26";if(n==6)controls.cancelWheel();if(n==7)up.canceled=true;
   if(n==8)up.device=2;if(n==9){down.repeat=1;controls.wheel(down);}
   if(n==10)Handler.advance(600);
   if(n==11)cold.music.remote=0;
   if(n==12)hu.events.onReceive(hu,profile);
   if(n==13)cold.source.current=3;
   if(n==14)controls.foreground(false);
   controls.wheel(up);Handler.drain();
   assert cold.music.ops==(n==15?1:0):n;
   if(n==0||n==1)assert stock.queries-queries==1;
   if(n==15)assert stock.queries-queries==4;
   cold.music.remote=2;cold.source.current=2;controls.foreground(true);
  }
  assert cold.music.last==11;
  controls.wheel(new android.view.KeyEvent(87,0));Handler.drain();
  hu.events.onReceive(hu,new Intent("android.bluetooth.avrcp-controller.profile.action.TRACK_EVENT"));
  controls.wheel(new android.view.KeyEvent(87,1));Handler.drain();
  assert cold.music.ops==2 && cold.music.last==11:"metadata swallowed NEXT";
  for(int[] pair:new int[][]{{88,12},{85,8},{85,9},{126,8},{127,9}}){
    controls.wheel(new android.view.KeyEvent(pair[0],0));
    controls.wheel(new android.view.KeyEvent(pair[0],1));Handler.drain();
    assert cold.music.last==pair[1];
  }
  assert cold.music.ops==7;
  channel.projection(true,false,true,false);channel.projection(true,true,true,false);
  selected.channel=1;hu.connection.onServiceConnected(null,selected);Thread.sleep(25);Handler.drain();
  assert hu.binds==2 && selected.writes==1:"settings return overrode manual source";
  profile.state=0;hu.events.onReceive(hu,profile);Handler.drain();
  assert hu.playerUnbinds==1;assert !controls.transportReady();channel.projection(true,true,false,false);
  cold.music.remote=0;profile.state=2;hu.events.onReceive(hu,profile);Handler.drain();
  reads=cold.music.profileReads;
  for(int n=0;n<10;n++)Handler.advance(1000);
  assert cold.music.profileReads==reads+3:"unbounded readiness queries";
  hu.events.onReceive(hu,profile);
  profile.state=0;hu.events.onReceive(hu,profile);
  reads=cold.music.profileReads;Handler.advance(1000);
  assert cold.music.profileReads==reads:"query after disconnect";
  cold.music.remote=2;profile.state=2;hu.events.onReceive(hu,profile);Handler.drain();
  channel.projection(true,true,controls.transportReady(),false);assert hu.binds==3;
  channel.projection(false,false,false,false);controls.follow(false);Handler.drain();
  assert !controls.transportReady() && cold.music.plays==2;
  Manager offManager=new Manager();ServiceManager.manager=offManager;offManager.music.active=false;
  RaceAudio off=new RaceAudio(new Context(),p->{});off.autoplay(false);off.foreground(true);off.follow(true);Handler.drain();
  assert offManager.music.plays==0&&offManager.source.switches==0:"disabled autoplay sent a command";
  off.autoplay(true);off.foreground(true);off.autoplay(false);Handler.drain();
  assert offManager.music.plays==0:"queued opt-in survived disabling";off.follow(false);Handler.drain();
  Manager playManager=new Manager();ServiceManager.manager=playManager;
  playManager.music.active=false;
  Context call=new Context();call.available=true;playManager.source.current=1;
  RaceAudio optin=new RaceAudio(call,p->{});optin.autoplay(true);optin.follow(true);Handler.drain();
  Intent hfp=new Intent("android.bluetooth.headsetclient.profile.action.AUDIO_STATE_CHANGED");hfp.state=2;
  call.events.onReceive(call,hfp);optin.foreground(true);Handler.drain();
  assert optin.blocked();optin.channel.projection(true,true,optin.transportReady(),optin.blocked());
  Handler.advance(60000);assert call.binds==0 && playManager.music.plays==0;
  hfp.state=0;call.events.onReceive(call,hfp);assert !optin.blocked();
  optin.channel.projection(true,true,optin.transportReady(),optin.blocked());
  Audio active=new Audio();call.connection.onServiceConnected(null,active);waitSelected(optin.channel);
  assert playManager.music.plays==0;
  playManager.source.change(2);assert playManager.music.plays==1;
  playManager.music.active=false;optin.foreground(false);optin.foreground(true);Handler.drain();
  assert playManager.music.plays==1;optin.follow(false);Handler.drain();
  recoveryTest();missingTitle();trackTest();registrationTest();coldPlayerTest();
  System.out.println("OK saved BT source: late, stale, refused, duplicate and cancelled confirmations, one read per projection");
  System.out.println("OK MediaGroup cold bind, playback guards, cleanup, no source, focus or play requests");
  System.out.println("OK Bluetooth recovery: late start, reconnect, pause, CURRENT/IDLE/STALE, zero transport/focus commands");
  System.out.println("OK Bluetooth metadata: cold start, track changes, calls, source, service retry, 10000 positions, no transport commands");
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
                    root / 'nyanplay/StockPreference.java',root / 'nyanplay/StockSourceBinder.java',
                    root / 'shared/StockSource.java',src / 'RaceAudio.java', src / 'RaceResume.java', src / 'ChanganAudio.java', src / 'StockPlayer.java', src / 'StockTrack.java'], check=True)
    for test in ('dev.univ.nyanplay.SourceTest','dev.fio.livi.AudioStartupTest'):
        subprocess.run([java / 'java', '-ea', '-cp', str(temp) + ':' + str(jar), test], check=True)
