"""Run HFP service sync, start and mixer recovery on a synchronous host worker."""
from pathlib import Path
import subprocess
import tempfile

source = (Path(__file__).resolve().parents[1] / 'HfpGainService.java').read_text()


def section(start, end):
    return source[source.index(start):source.index(end, source.index(start))]


test = """
import java.util.function.BooleanSupplier;
class Prefs extends java.util.HashMap<String,Integer> {
 int getInt(String k,int d){return getOrDefault(k,d);}
 boolean getBoolean(String k,boolean d){return false;}
 Prefs edit(){return this;}
 Prefs putInt(String k,int v){put(k,v);return this;}
 void apply(){}
}
class Context {
 static int MODE_PRIVATE,boot=9,starts,stops;
 static final Prefs prefs=new Prefs();
 Prefs getSharedPreferences(String name,int mode){return prefs;}
 Context getContentResolver(){return this;}
 void startForegroundService(Intent i){starts++;}
 void stopSelf(int id){stops++;}
}
class Settings {static class Global {static int getInt(Context c,String key,int fallback){return c.boot;}}}
class PlaySettings {static String PREFERENCES="test";}
class Intent {
 Intent(Context c,Class<?> s){}
 Intent putExtra(String key,boolean flag){return this;}
 boolean getBooleanExtra(String key,boolean fallback){return fallback;}
}
class MicGain {static final int NONE=-1;}
class MicGainMemory {
 static int level=-1;
 static int wanted(Context c){return level;}
 static void unavailable(){}
 void schedule(int delay){}
}
class MicSession {
 static boolean held;
 static int restores;
 static boolean active(){return held;} static boolean prepared(){return false;}
 static void sync(Context c,BooleanSupplier valid){
  if(valid.getAsBoolean() && !held && HfpDsp.saved){HfpDsp.saved=false;restores++;}
 }
}
class HfpDsp {
 static boolean saved;
 static int mode;
 static int choice(Context c){return mode;}
 static boolean pending(Context c){return saved;}
 static void update(Context c,boolean active,BooleanSupplier ready){}
}
class ShellPassword {ShellPassword(Context c){} String read(){throw new AssertionError();}}
class AdbProbe {
 static int calls;static boolean available;
 static String hfpGain(boolean open,int mask,boolean disabling,java.util.function.Supplier<String> unused,BooleanSupplier ready){
  assert ready.getAsBoolean() && !open && disabling && mask==2;
  calls++;
  return available?"NYAN_MIC gain ok 0":"unavailable";
 }
}
class Handler {void postDelayed(Runnable job,int delay){job.run();}}
class SystemClock {static void sleep(int ms){}}
class Log {static void w(String t,String s){} static void i(String t,String s){}}
class HfpGainService extends Context {
 static final int START_STICKY=1,START_NOT_STICKY=2;
 void probeVoiceChannel(){}
""" + section('    static final String KEY=', '    private final HandlerThread') + """
 Handler worker=new Handler();
""" + section('    private volatile int generation;', '    static String manual(') + section(
    '    private volatile int last=', '    static String label(') + section(
    '    @Override public int onStartCommand', '    // A sticky restart') + section(
    '    private void schedule(boolean', '    @Override public void onDestroy') + """
 public static void main(String[] args){
  HfpGainService service=new HfpGainService();
  sync(service);assert starts==0;
  prefs.putInt(MASK,2).putInt(BOOT,8);sync(service);assert starts==0;
  prefs.putInt(BOOT,9);boot=-1;sync(service);assert starts==0;
  boot=9;
  for(int target:new int[]{MicGain.NONE,5}){
   MicGainMemory.level=target;
   prefs.putInt(MASK,2);AdbProbe.available=false;
   int before=starts,attempts=AdbProbe.calls;
   sync(service);assert starts==before+1;
   owned=savedMask(service);service.mcu=new MicGainMemory();
   service.onStartCommand(null,0,1);
   assert AdbProbe.calls==attempts+3 && savedMask(service)==2;
   if(!running)owned=0; // simulate process death while disabled
   AdbProbe.available=true;sync(service);assert starts==before+2;
   if(!running)owned=savedMask(service);
   service.onStartCommand(null,0,2);
   assert AdbProbe.calls==attempts+4 && savedMask(service)==0;
   for(int i=0;i<1000;i++)sync(service);
   assert starts==before+2 && AdbProbe.calls==attempts+4;
  }
  assert stops==2;
  int attempts=AdbProbe.calls,before=starts;
  voiceChoice=HfpDsp.mode=1;
  HfpDsp.saved=true;MicSession.held=true;
  sync(service);assert starts==before;
  MicSession.held=false;HfpDsp.mode=0;
  sync(service);assert starts==before+1;
  service.onStartCommand(null,0,3);
  assert MicSession.restores==1 && !HfpDsp.saved && AdbProbe.calls==attempts;
  HfpDsp.mode=2;
  sync(service);service.onStartCommand(null,0,4);
  for(int n=0;n<1000;n++)sync(service);
  assert starts==before+2 && AdbProbe.calls==attempts && MicSession.restores==1;
  System.out.println("OK HFP recovery: same boot, ADB retry, restart, MCU active, unchanged");
 }
}
"""
test = test.replace('android.content.SharedPreferences', 'Prefs').replace('android.provider.', '').replace(
    'android.os.', '').replace('@Override ', '')
with tempfile.TemporaryDirectory() as temp:
    path = Path(temp) / 'HfpGainService.java'
    path.write_text(test)
    subprocess.run(['javac', str(path)], check=True)
    subprocess.run(['java', '-ea', '-cp', temp, 'HfpGainService'], check=True)
