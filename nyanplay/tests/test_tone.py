"""Exercise the Android service's real volume ramp on a deterministic worker."""
from pathlib import Path
import tempfile,subprocess
src = Path("BluetoothEqService.java").read_text()
methods = src[src.index("    static final String TONE="):src.index("    private final ProBinding binding=")]
methods = methods.replace("android.provider.Settings.Global.getInt", "Volume.read").replace("android.database.ContentObserver", "Object")
assert 'Settings.Global.getUriFor(MEDIA_VOLUME),false,volumeObserver' in src
assert 'unregisterContentObserver(volumeObserver)' in src
assert 'ProfileDsp.' not in methods and 'DeviceShell.' not in methods
test="""
package dev.univ.nyanplay;
import java.util.ArrayDeque;
import dev.univ.nyanplay.BtSession.Status;
class Context {}
class AudioHistory {}
class Volume {
 static int level=5,calls;
 static int read(Object resolver,String key,int unknown){
  assert key.equals("android.car.VOLUME_GROUP/1");
  calls++;
  if(level==-2)throw new SecurityException();
  return level;
 }
}
class Worker {
 final ArrayDeque<Runnable> jobs=new ArrayDeque<>();
 void post(Runnable r){jobs.add(r);}
 void postDelayed(Runnable r,int ms){assert ms==35 || ms==1200;post(r);}
 void removeCallbacks(Runnable r){jobs.removeIf(job->job==r);}
 void finish(){int i=0;while(!jobs.isEmpty()){assert ++i<20;jobs.remove().run();}}
}
class BluetoothEqService extends Context implements ProBinding.Host,ProBinding.Engine,ProEq.Writer {
 static BluetoothEqService instance;
 static Status connection=Status.READY;
 static boolean enabled(Context c){return instance.on;}
 static boolean bluetooth(Context c){return !instance.wifi;}
 static BluetoothEqService prefs(Context c){return instance;}
 boolean getBoolean(String key,boolean fallback){assert key.equals(TONE)&&fallback;return option;}
 Object getContentResolver(){return this;}
 final Worker worker=new Worker();
 static class Tap {int closes;void close(){closes++;}} final Tap spectrum=new Tap();
 final ProBinding binding=new ProBinding();
 boolean on=true,option=true,wifi,legacy,broken,lost;
 int generation=1,reads,writes,opens,closed,retries,reports;
 Object attempt;
 ProEq target=ProEq.Profile.PURR.eq;
 ProEq actual;
 boolean current(int t){return instance==this && t==generation && on && !wifi;}
 void report(int t,Object a,String m,Status s,boolean retry){assert lost?(s==Status.CONFLICT && !retry):(s==Status.UNAVAILABLE && retry);reports++;}
 void check(int t,boolean retry){assert !retry;retries++;}
 public BtSession read(){
  String row="H T:49:00000001:00000003:48000:3 "+(reads++==0?"":"E:49:1 ");
  return BtSession.parse("{\\"bt\\":\\"142|"+row+"|142\\"}");
 }
 public ProBinding.Engine create(int id,int rate,ProEq eq){assert id==49 && rate==48000;opens++;actual=eq;return this;}
 public int handle(){return 7;}
 public boolean ownsEffect(){return !lost;} public boolean controlled(){return !lost;}
 public boolean protectedBands(){return !legacy;}
 public void enable(){}
 public void duck(int percent){throw new AssertionError();}
 public void close(){closed++;}
 public int matchedBands(ProEq t){return actual.same(t)?10:0;}
 public void input(float value){throw new AssertionError("Unexpected global gain change");}
 public void band(int index,float value){if(broken)throw new IllegalStateException();writes++;}
 public void update(ProEq previous,ProEq next){assert previous.same(actual);next.update(previous,this,!legacy);actual=next;}
"""+methods+"""
 void bind()throws Exception{
  assert binding.attach(this,target,()->true,true)==Status.READY;
  stopTone();boundToken=generation;refreshTone();
 }
 void test()throws Exception{
  instance=this;volumeObserver=new Object();
  bind();assert correction.equals(MOVING);
  int first=writes;
  for(int n=0;n<1000;n++)refreshTone();
  assert first==writes && worker.jobs.size()==1;
  binding.release();worker.finish();
  assert spectrum.closes>0 && boundToken<0 && !ramping && worker.jobs.isEmpty();
  reads=opens=closed=0;
  bind();worker.finish();
  assert actual.same(target.compensated(8)) && toneStatus(this).contains("+4 дБ");
  assert binding.inspect(read(),target).contains("10 из 10");
  int r=reads,w=writes;
  for(int n=0;n<1000;n++)refreshTone();
  assert reads==r && writes==w && opens==1 && closed==0;
  Volume.level=14;refreshTone();assert correction.equals(MOVING);
  Volume.level=10;refreshTone();worker.finish();assert actual.same(target.compensated(4));
  Volume.level=13;refreshTone();worker.finish();assert actual.same(target.compensated(1));
  Volume.level=14;refreshTone();worker.finish();assert actual.same(target);
  w=writes;Volume.level=16;refreshTone();assert writes==w && reads==r;
  Volume.level=13;refreshTone();worker.finish();assert actual.same(target.compensated(1));
  for(int unknown:new int[]{21,-1,-2,0}){
   Volume.level=6;refreshTone();worker.finish();Volume.level=unknown;refreshTone();worker.finish();
   assert actual.same(target);
  }
  Volume.level=6;refreshTone();worker.finish();
  option=false;toneChanged();worker.finish();assert actual.same(target);
  int calls=Volume.calls;refreshTone();assert Volume.calls==calls;
  option=true;toneChanged();worker.finish();assert actual.same(target.compensated(8));
  volumeObserver=null;refreshTone();worker.finish();assert actual.same(target);
  volumeObserver=new Object();refreshTone();int before=writes;
  wifi=true;worker.finish();assert writes==before;wifi=false;
  refreshTone();before=writes;on=false;worker.finish();assert writes==before;on=true;
  refreshTone();before=writes;generation++;worker.finish();assert writes==before;
  target=ProEq.Profile.GALLOP.eq;bind();worker.finish();assert actual.same(target.compensated(8));
  target=ProEq.Profile.PURR.eq;bind();worker.finish();assert actual.same(target.compensated(8));
  target=ProEq.Profile.FLAT.eq;bind();worker.finish();assert actual.same(target);
  target=new ProEq(0,0,0,0,0,1,0,0,0,0);bind();worker.finish();assert actual.same(target.compensated(8));
  lost=true;Volume.level=14;refreshTone();worker.finish();
  assert !legacyOnly && !binding.attached() && closed==1 && reports==1 && retries==0;
  reads=closed=reports=0;generation++;lost=false;Volume.level=5;bind();worker.finish();
  broken=true;Volume.level=14;refreshTone();worker.finish();
  assert legacyOnly && retries==1 && closed==1 && reports==1;
  reads=0;generation++;legacy=true;broken=false;Volume.level=5;bind();worker.finish();
  assert actual.same(target) && correction.contains("Базовая");
  System.out.println("OK tone: live volume, 1000 no-op, partial update, ramp cancellation, denied, fallback, Race, flat and manual");
 }
 public static void main(String[] args)throws Exception{new BluetoothEqService().test();}
}
"""
with tempfile.TemporaryDirectory() as work:
    stub=Path(work,"BluetoothEqService.java")
    stub.write_text(test)
    subprocess.run(["javac","-d",work,"BtSession.java","ProEq.java","ProBinding.java",stub],check=True)
    subprocess.run(["java","-ea","-cp",work,"dev.univ.nyanplay.BluetoothEqService"],check=True)
