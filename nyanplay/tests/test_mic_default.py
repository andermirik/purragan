"""Run the production DSP memory against a fake head unit and an Android preference store."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
files = {
    'android/content/SharedPreferences': '''public class SharedPreferences {
 private final java.util.Map<String,Integer> data=new java.util.HashMap<>();
 public boolean contains(String k){return data.containsKey(k);}
 public int getInt(String k,int d){return data.getOrDefault(k,d);}
 public SharedPreferences edit(){return this;}
 public SharedPreferences putInt(String k,int v){data.put(k,v);return this;}
 public boolean writable=true;
 public SharedPreferences remove(String k){data.remove(k);return this;}
 public void apply(){} public boolean commit(){return writable;}
}''',
    'android/content/Context': '''public class Context {
 private final SharedPreferences store=new SharedPreferences();
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String name,int mode){return store;}
}''',
    'android/os/Looper':'public class Looper {public static Looper getMainLooper(){return null;}}',
    'android/os/Handler':'''public class Handler {
 public Handler(Looper l){}
 public void post(Runnable r){r.run();}
 public void postDelayed(Runnable r,int delay){if(delay<10000)r.run();}
 public void removeCallbacksAndMessages(Object token){}
}''',
    'android/util/Log':'public class Log {public static void w(String tag,String message){assert message.startsWith("Mic DSP");}}',
    'android/car/hardware/CarPropertyValue':'''public class CarPropertyValue<T> {
 final T value;
 public CarPropertyValue(T n){value=n;}
 public int getPropertyId(){return 0x21404008;} public int getAreaId(){return 0x01000000;}
 public int getStatus(){return 0;} public long getTimestamp(){return 1;} public T getValue(){return value;}
}''',
    'android/car/hardware/property/CarPropertyManager':'''import android.car.hardware.CarPropertyValue;
public class CarPropertyManager {
 public int level=8,writes,reads,missing;
 public CarPropertyValue<Integer> getProperty(Class<Integer> t,int p,int a){reads++;if(missing>0){missing--;return null;}return new CarPropertyValue<>(level);}
 public void setProperty(Class<Integer> t,int p,int a,Integer n){assert p==0x21404008 && a==0x01000000;writes++;level=n;}
}''',
    'dev/univ/nyanplay/DefaultTest':'''import android.content.Context;
import android.car.hardware.property.CarPropertyManager;
class PlaySettings {static final String PREFERENCES="test";}
class HfpGainService {static void sync(Context c,boolean refresh){assert refresh;}}
class CarServiceAdapter {
 static final CarPropertyManager unit=new CarPropertyManager();
 static Runnable notify;
 enum Status {CONNECTING}
 static CarServiceAdapter open(Context c,Runnable callback){notify=callback;return new CarServiceAdapter();}
 void close(){} boolean isConnected(){return true;} long generation(){return 1;}
 Status status(){return Status.CONNECTING;}
 <T> T manager(String key,Class<T> cls){return cls.cast(unit);}
}
public class DefaultTest {
 static void start(Context c){
  CarServiceAdapter.notify=null;
  new MicGainMemory(c,new android.os.Handler(null)).schedule(0);
  if(CarServiceAdapter.notify!=null)CarServiceAdapter.notify.run();
 }
 public static void main(String[] args){
  Context c=new Context();CarPropertyManager dsp=CarServiceAdapter.unit;
  assert MicGainMemory.wanted(c)==20 && MicGainMemory.initial(c)==MicGain.NONE;
  start(c);
  assert dsp.level==20 && dsp.writes==1 && MicGainMemory.initial(c)==8;
  assert MicGainMemory.label(c).contains("ГУ подтвердило 20");
  start(c);assert dsp.writes==1;
  dsp.level=3;start(c);assert dsp.level==20 && dsp.writes==2 && MicGainMemory.initial(c)==8;
  for(int n:new int[]{0,12,20}){MicGainMemory.choose(c,n);start(c);assert dsp.level==n;}
  MicGainMemory.choose(c,MicGain.NONE);int reads=dsp.reads;dsp.level=6;start(c);
  assert dsp.level==6 && dsp.reads==reads && MicGainMemory.wanted(c)==MicGain.NONE;
  MicGainMemory.choose(c,MicGainMemory.initial(c));start(c);assert dsp.level==8;
  Context full=new Context();android.content.SharedPreferences prefs=full.getSharedPreferences("test",0);
  prefs.writable=false;int before=dsp.writes;start(full);start(full);
  assert dsp.writes==before && MicGainMemory.initial(full)==MicGain.NONE:"failed commit retained in memory";
  prefs.writable=true;dsp.level=9;start(full);
  assert dsp.level==20 && MicGainMemory.initial(full)==9;
  Context slow=new Context();dsp.level=7;dsp.missing=1;before=dsp.reads;start(slow);
  assert dsp.level==20 && MicGainMemory.initial(slow)==7 && dsp.reads==before+3;
  Context absent=new Context();dsp.level=4;dsp.missing=10;before=dsp.reads;start(absent);
  assert dsp.level==20 && dsp.reads-before<=7 && MicGainMemory.initial(absent)==MicGain.NONE;
  dsp.missing=0;start(absent);assert MicGainMemory.initial(absent)==MicGain.NONE;
  System.out.println("OK microphone DSP: automatic 20, confirmed readback, no-op, wake, saved levels, opt-out and restore");
 }
}'''
}
with TemporaryDirectory() as temp:
    folder=Path(temp)
    for name,body in files.items():
        path=folder/(name+'.java')
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/', '.')+';\n'+body)
    subprocess.run(['javac','-d',folder,*folder.rglob('*.java'),root/'MicGain.java',root/'MicGainMemory.java'],check=True)
    subprocess.run(['java','-ea','-cp',folder,'dev.univ.nyanplay.DefaultTest'],check=True)
