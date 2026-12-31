"""Exercise the production ISG worker and optional property client against Binder-session doubles."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
source=(root/'IsgMemory.java').read_text()
a=source.index('    private boolean current(')
b=source.index('    private static String connectionStatus(',a)
flow=source[a:b]
a=source.index('    private static final class Client {')
ignition=next(line for line in source.splitlines() if 'static final int IGNITION=' in line)
client=ignition+'\n'+source[a:source.rindex('\n}')]
sync=source[source.index('    static void sync('):source.index('    static TextView controls(')]
fixture=r'''package dev.univ.nyanplay;
class SystemClock {static long time;static int calls,hookAt;static Runnable hook;static long elapsedRealtime(){if(++calls==hookAt&&hook!=null){hook.run();hook=null;}return time;}}
class Context {int value,starts,stops;void startForegroundService(Intent i){starts++;}void stopService(Intent i){stops++;}}
class Intent {Intent(Context c,Class<?> type){}}
class IsgMemory {
 static IsgMemory active;static String status;static final String IDLE="idle";
 static int wanted(Context c){return c.value;}
'''+sync+r'''
 static final String WAIT="wait";boolean closed;int revision,observedRevision,target=1;
 CarServiceAdapter adapter=new CarServiceAdapter();Client client;final IsgPolicy policy=new IsgPolicy();
 final Worker worker=new Worker();int stops;
 int wanted(IsgMemory s){return target;}void fail(String s){status=s;closed=true;stops++;}
 static final String DENIED="denied";
 static String connectionStatus(CarServiceAdapter.Status s){return "disconnected";}
 class Worker {int posts;void removeCallbacks(Runnable r){}void postDelayed(Runnable r,int ms){assert ms==1000;posts++;}}
 void run(long time){SystemClock.time=time;SystemClock.calls=0;tick.run();}
'''+flow+client+r'''}
class CarServiceAdapter {
 enum Status {CONNECTED,DISCONNECTED} boolean connected=true,unavailable,failWrite,closeOnRead,changeGeneration;
 long generation=1;int ignition=4,actual=2,writes,reads;long timestamp=1;
 boolean isConnected(){return connected;}long generation(){return generation;}Status status(){return connected?Status.CONNECTED:Status.DISCONNECTED;}
 <T>T manager(String name,Class<T> type){
  final long original=generation;
  return type.cast(new android.car.hardware.property.CarPropertyManager(){
   public <V>android.car.hardware.CarPropertyValue<V> getProperty(Class<V> cls,int p,int a){return read(cls,p,a);}
   public <V>void setProperty(Class<V> cls,int p,int a,V value)throws Exception{
    if(generation!=original)throw new java.io.IOException("Old manager revoked");
    set(cls,p,a,value);
   }
  });
 }
 <T>android.car.hardware.CarPropertyValue<T> read(Class<T> type,int property,int area){
  reads++;assert type==Integer.class;
  if(closeOnRead)connected=false;
  if(changeGeneration){generation++;changeGeneration=false;}
  int value=property==289408009?ignition:actual;
  return new android.car.hardware.CarPropertyValue<T>(unavailable?1:0,timestamp,type.cast(value));
 }
 <T>void set(Class<T> type,int property,int area,T value)throws Exception {
  assert property==557846434&&area==16777216&&type==Integer.class;writes++;
  if(failWrite)throw new java.io.IOException();actual=(Integer)value;
 }
}
public class IsgFlowTest {
 public static void main(String[] args){
  Context context=new Context();
  IsgMemory.active=new IsgMemory();context.value=1;IsgMemory.sync(context);assert context.starts==0;
  context.value=0;IsgMemory.sync(context);assert context.stops==1 && IsgMemory.active.closed;
  context.value=2;IsgMemory.sync(context);assert context.starts==1;
  IsgMemory.active.run(1000);assert IsgMemory.active.adapter.reads==0;
  for(int target:new int[]{1,2}){
   IsgMemory normal=new IsgMemory();normal.target=target;normal.adapter.actual=3-target;
   normal.run(1000);assert normal.adapter.writes==0;
   normal.run(2000);assert normal.adapter.writes==1;
   normal.run(3000);assert normal.adapter.writes==1;assert normal.status.contains(target==2?"включено":"выключено");
   normal.run(4000);assert normal.adapter.writes==1;
  }
  IsgMemory disabled=new IsgMemory();disabled.target=0;disabled.run(1000);
  assert disabled.adapter.reads==0&&disabled.adapter.writes==0&&disabled.worker.posts==0;
  IsgMemory unavailable=new IsgMemory();unavailable.adapter.unavailable=true;
  for(int i=1;i<30;i++)unavailable.run(i*1000);assert unavailable.adapter.writes==0;
  IsgMemory power=new IsgMemory();power.adapter.ignition=2;
  power.run(1000);power.run(2000);assert power.adapter.writes==0;
  IsgMemory lost=new IsgMemory();lost.adapter.connected=false;lost.run(1000);
  assert lost.adapter.reads==0&&lost.adapter.writes==0;
  lost.adapter.connected=true;lost.run(2000);lost.adapter.closeOnRead=true;lost.run(3000);
  assert lost.adapter.writes==0;
  IsgMemory stale=new IsgMemory();stale.run(1000);stale.adapter.changeGeneration=true;stale.run(2000);
  assert stale.adapter.writes==0;
  IsgMemory unknown=new IsgMemory();unknown.adapter.failWrite=true;
  unknown.run(1000);unknown.run(2000);assert unknown.adapter.writes==1;
  for(int i=3;i<15;i++)unknown.run(i*1000);assert unknown.adapter.writes==1:"write was replayed before observation";
  unknown.adapter.actual=1;unknown.run(15000);assert unknown.adapter.writes==1;
  IsgMemory preDispatch=new IsgMemory();preDispatch.run(1000);
  SystemClock.hookAt=2;SystemClock.hook=()->preDispatch.adapter.generation++;
  preDispatch.run(2000);assert preDispatch.adapter.writes==0:"new generation used stale observations";
  SystemClock.hookAt=0;
  IsgMemory invalidTime=new IsgMemory();invalidTime.adapter.timestamp=-1;
  invalidTime.run(1000);invalidTime.run(2000);assert invalidTime.adapter.writes==0;
  System.out.println("OK production ISG: both positions/readback, disabled, unavailable, ignition, disconnect, generation change, unknown write, timestamp");
 }
}
'''
with TemporaryDirectory() as d:
 folder=Path(d)
 files={
 'dev/univ/nyanplay/IsgFlowTest.java':fixture,
 'android/car/hardware/CarPropertyValue.java':'''package android.car.hardware;
 public class CarPropertyValue<T> {final int status;final long timestamp;final T value;
 public CarPropertyValue(int s,long t,T v){status=s;timestamp=t;value=v;}
 public int getStatus(){return status;}public long getTimestamp(){return timestamp;}public T getValue(){return value;}}''',
 'android/car/hardware/property/CarPropertyManager.java':'''package android.car.hardware.property;
 public abstract class CarPropertyManager {
 public abstract <T>android.car.hardware.CarPropertyValue<T> getProperty(Class<T> c,int p,int a)throws Exception;
 public abstract <T>void setProperty(Class<T> c,int p,int a,T v)throws Exception;}''',
 'android/util/Log.java':'package android.util;public class Log {public static int w(String a,String b){return 0;}}'}
 paths=[]
 for name,text in files.items():
  path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(text);paths.append(path)
 tools=Path('/opt/homebrew/opt/openjdk/bin')
 subprocess.run([tools/'javac','--release','8','-d',folder,*paths,root/'IsgPolicy.java'],check=True)
 subprocess.run([tools/'java','-ea','-cp',folder,'dev.univ.nyanplay.IsgFlowTest'],check=True)
