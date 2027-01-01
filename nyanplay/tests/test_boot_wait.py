"""Exercise the production startup wait while ADB preparation exceeds the UI's former 50 s limit."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
source=(root/'MainActivity.java').read_text()
a=source.index('    private final Runnable waitForAp=')
b=source.index('    static boolean hotspot()',a)
wait=source[a:b]
wake_source=(root/'LocalWifiService.java').read_text()
a=wake_source.index('    private static final String WAIT_WAKE=')
b=wake_source.index('    private final SharedPreferences.OnSharedPreferenceChangeListener',a)
wake=wake_source[a:b]+wake_source[wake_source.index('    private static boolean needsWake('):wake_source.index('    static void watch(')]
fixture='''package dev.univ.nyanplay;
class MainActivity extends Context {
 boolean active=true,leaving,localRequested=true,failed;
 int checks,failures,connections,begins;
 boolean mayContinue(){return allowed;} boolean allowed=true;
 void begin(){begins++;}
 static boolean ap;
 boolean isFinishing(){return false;} boolean isDestroyed(){return false;}
 final Home home=new Home(); final Timer timer=new Timer();
 final Input input=new Input(); Input getIntent(){return input;}
 void networkFailure(){failures++;} void connect(boolean system){assert system;connections++;}
 void showOptions(String message){throw new AssertionError(message);}
 void tick(){waitForAp.run();}
 static boolean hotspot(){return ap;}
 static class Home {void status(String s){}}
 static class Timer {int posts;void postDelayed(Runnable r,int ms){assert ms==500;posts++;}}
 static class Input {Input putExtra(String key,boolean val){assert key.equals("startup_failed")&&val;return this;}}
'''+wait+'''}
class NetworkUi {static final int ERROR=4;}
class VoiceHints {static int checks;static boolean stock;static boolean present(Context c){return stock;}static void attach(Context c){checks++;}}
class LocalWifiService extends Context {
 static final String SHUTDOWN_HU="android.intent.action.ACTION_SHUTDOWN_HU";
 final Prefs startupPreferences=new Prefs();
 static class Prefs {
  boolean wait;
  Prefs edit(){return this;}void apply(){}
  boolean getBoolean(String k,boolean fallback){return wait;}
  Prefs putBoolean(String k,boolean v){wait=v;return this;}
  Prefs remove(String k){wait=false;return this;}
 }
 Handler timer(){return wakeTimer;}
 boolean watching(){return needsWake(this);}
 void deliver(String action){wakeReceiver.onReceive(this,new Intent(action));}
'''+wake+'''
 static void clearBootPair(Context c){}
 static void pending(Context c,long time){}
 static void bootNote(Context c,String note){}
 static boolean busy=true;
 static int state;
 static boolean isBusy(){return busy;}
 static int phase(MainActivity c){return state;}
 static String last(MainActivity c){return "waiting for ADB";}
}
class ProfileDsp {static int mode;static int manual(Context c){return mode;}}
class BluetoothEqService {static int calls;static final String WAKE="wake";static void sync(Context c,boolean refresh,String reason){calls++;}}
class InternetSession {static boolean held;static boolean active(Context c){return held;}}
class Context {
 static int MODE_PRIVATE=0;
 LocalWifiService.Prefs getSharedPreferences(String k,int m){return ((LocalWifiService)this).startupPreferences;}
}
class Handler {
 Runnable task; Handler(Looper l){}
 void removeCallbacks(Runnable r){task=null;}
 void postDelayed(Runnable r,int delay){task=r;}
 void tick(){if(task!=null)task.run();}
}
class Looper {static Looper getMainLooper(){return null;}}
class Intent {static final String ACTION_SCREEN_ON="screen";String action;Intent(String a){action=a;}String getAction(){return action;}}
abstract class BroadcastReceiver {public abstract void onReceive(Context c,Intent i);}
class PlaySettings {static String PREFERENCES="nyanplay";static boolean enabled=true;static boolean boot(Context c){return enabled;}}
class BootReceiver {
 static void screenOn(Context c){}
 static final String ACTION_BOOT_HU="android.intent.action.ACTION_BOOT_HU";
 static int launches; static boolean seen;static void powerOff(){seen=false;}
 void onReceive(Context c,Intent i){assert i.getAction().equals(ACTION_BOOT_HU);if(!seen)launches++;seen=true;}
}
public class WaitTest {
 public static void main(String[] args) {
  MainActivity waiting=new MainActivity();
  for(int i=0;i<150;i++)waiting.tick();
  assert waiting.failures==0 && waiting.connections==0 && waiting.timer.posts==150;
  LocalWifiService.busy=false;MainActivity.ap=true;waiting.tick();
  assert waiting.failures==0 && waiting.connections==1;
  MainActivity failure=new MainActivity();LocalWifiService.state=NetworkUi.ERROR;
  failure.tick();assert failure.failures==1 && failure.connections==0;
  MainActivity stale=new MainActivity();stale.allowed=false;stale.tick();
  assert stale.failures==0 && stale.connections==0 && stale.timer.posts==0;
  MainActivity hidden=new MainActivity();hidden.active=false;hidden.tick();
  assert hidden.failures==0 && hidden.connections==0 && hidden.timer.posts==0;
  InternetSession.held=true;MainActivity held=new MainActivity();held.tick();
  assert held.begins==1 && held.connections==0 && held.timer.posts==0;InternetSession.held=false;
  LocalWifiService power=new LocalWifiService();
  power.deliver(BootReceiver.ACTION_BOOT_HU);assert BootReceiver.launches==1;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(BootReceiver.ACTION_BOOT_HU);
  power.deliver(BootReceiver.ACTION_BOOT_HU);assert BootReceiver.launches==2;
  PlaySettings.enabled=false;int prior=VoiceHints.checks;
  assert !power.watching();
  VoiceHints.stock=true;assert power.watching();
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(BootReceiver.ACTION_BOOT_HU);
  assert BootReceiver.launches==2 && VoiceHints.checks==prior+1;
  ProfileDsp.mode=3;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(BootReceiver.ACTION_BOOT_HU);
  assert BluetoothEqService.calls==1 && BootReceiver.launches==2;
  InternetSession.held=true;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(BootReceiver.ACTION_BOOT_HU);
  assert BootReceiver.launches==3;
  InternetSession.held=false;PlaySettings.enabled=true;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(BootReceiver.ACTION_BOOT_HU);
  assert BootReceiver.launches==4;
  power.deliver(Intent.ACTION_SCREEN_ON);power.timer().tick();assert BootReceiver.launches==4;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(Intent.ACTION_SCREEN_ON);
  power.timer().tick();assert BootReceiver.launches==5;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(Intent.ACTION_SCREEN_ON);
  power.deliver(BootReceiver.ACTION_BOOT_HU);assert power.timer().task==null && BootReceiver.launches==6;
  power.deliver(LocalWifiService.SHUTDOWN_HU);power.deliver(Intent.ACTION_SCREEN_ON);
  LocalWifiService.coldBoot(power);power.timer().tick();assert BootReceiver.launches==6;
  System.out.println("OK startup wait: slow preparation, completion, failure, hidden activity and wake deduplication");
 }
}
'''
with TemporaryDirectory() as d:
    path=Path(d)/'WaitTest.java'
    path.write_text(fixture)
    subprocess.run([tools/'javac','-d',d,path],check=True)
    subprocess.run([tools/'java','-ea','-cp',d,'dev.univ.nyanplay.WaitTest'],check=True)
