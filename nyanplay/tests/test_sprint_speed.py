"""Run the production SprintSpeed against controlled SDK sessions and MAIN/worker queues."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
tools = Path('/opt/homebrew/opt/openjdk/bin')
files = {
'android/content/Context.java': '''package android.content;
public class Context {public Context getApplicationContext(){return this;}}''',
'android/os/Looper.java': '''package android.os;
public class Looper {
 private static final Thread owner=Thread.currentThread();private static final Looper main=new Looper();
 public static Looper getMainLooper(){return main;}
 public static Looper myLooper(){return Thread.currentThread()==owner?main:null;}
}''',
'android/os/Handler.java': '''package android.os;
import java.util.concurrent.ConcurrentLinkedQueue;
public class Handler {
 public static final ConcurrentLinkedQueue<Runnable> immediate=new ConcurrentLinkedQueue<>(),delayed=new ConcurrentLinkedQueue<>();
 public Handler(Looper looper){}
 public boolean post(Runnable r){immediate.add(r);return true;}
 public boolean postDelayed(Runnable r,long ms){assert ms==2500;delayed.add(r);return true;}
 public void removeCallbacks(Runnable r){immediate.remove(r);delayed.remove(r);}
 public static void drain(){Runnable r;while((r=immediate.poll())!=null)r.run();}
 public static void expire(){Runnable r;while((r=delayed.poll())!=null)immediate.add(r);drain();}
}''',
'android/os/SystemClock.java': '''package android.os;
public class SystemClock {public static long now=9000000000L;public static long elapsedRealtimeNanos(){return now;}}''',
'android/util/Log.java': '''package android.util;
public class Log {
 public static int warnings;public static final java.util.List<String> messages=new java.util.ArrayList<>();
 public static int w(String tag,String message){warnings++;messages.add(message);return 0;}
}''',
'android/car/hardware/CarPropertyValue.java': '''package android.car.hardware;
public class CarPropertyValue<T> {
 public static final int STATUS_AVAILABLE=0;final int id,area,status;final long time;final T value;
 public CarPropertyValue(int id,int area,int status,long time,T value){this.id=id;this.area=area;this.status=status;this.time=time;this.value=value;}
 public int getPropertyId(){return id;}public int getAreaId(){return area;}public int getStatus(){return status;}
 public long getTimestamp(){return time;}public T getValue(){return value;}
}''',
'android/car/hardware/property/CarPropertyManager.java': '''package android.car.hardware.property;
import android.car.hardware.CarPropertyValue;
public abstract class CarPropertyManager {
 public interface CarPropertyEventListener {void onChangeEvent(CarPropertyValue event);void onErrorEvent(int id,int area);}
 public abstract boolean registerListener(CarPropertyEventListener listener,int id,float hz)throws Exception;
 public abstract void unregisterListener(CarPropertyEventListener listener,int id);
}''',
'dev/univ/nyanplay/SprintSpeedTest.java': r'''package dev.univ.nyanplay;
import android.content.Context;
import android.os.*;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import java.util.*;
import java.util.concurrent.*;
import java.lang.reflect.Field;

class Sprint {
 double kmh=Double.NaN;String speedIssue="",validIssue="",gearIssue="";int gear=-1,samples;boolean valid;long timestamp,clock;
 void main(){assert Looper.myLooper()==Looper.getMainLooper():"Sprint mutated outside MAIN";}
 void gear(int value){main();gear=value;gearIssue=value<0?"unknown":"";}
 void validity(boolean value){main();valid=value;validIssue=value?"":"invalid";}
 void unavailable(String value){main();kmh=Double.NaN;speedIssue=value;}
 void stop(String value){main();}
 void resetFeed(String why,String waiting){gear(-1);validity(false);validIssue=waiting;unavailable(why);}
 void missed(String why,long now){unavailable(why);}
 void sample(long time,long now,double speed){main();samples++;timestamp=time;clock=now;kmh=speed;speedIssue="";}
}
class CarServiceAdapter {
 enum Status {CONNECTING,CONNECTED,DENIED,UNAVAILABLE,DISCONNECTED,CLOSED}
 interface Listener {void changed();}
 static CarServiceAdapter last;static int opens;
 volatile boolean connected,closed;volatile long generation=1;volatile Status status=Status.CONNECTING;
 Listener listener;Manager value;int gets,closes,refs=1;Runnable getHook;boolean allowUnconfirmedCleanup;
 static CarServiceAdapter open(Context context,Listener listener){
  opens++;CarServiceAdapter a=new CarServiceAdapter();a.listener=listener;last=a;a.changed();return a;
 }
 void changed(){new Handler(Looper.getMainLooper()).post(()->{if(!closed)listener.changed();});}
 void connect(Manager manager){generation++;value=manager;connected=true;status=Status.CONNECTED;changed();}
 void disconnect(){generation++;connected=false;status=Status.DISCONNECTED;changed();}
 void state(Status value){status=value;changed();}
 boolean isConnected(){return connected&&!closed;}long generation(){return generation;}Status status(){return status;}
 <T>T manager(String name,Class<T> cls){
  assert Looper.myLooper()!=Looper.getMainLooper():"manager obtained on MAIN";assert name.equals("property");gets++;
  if(getHook!=null){Runnable r=getHook;getHook=null;r.run();}
  return cls.cast(value);
 }
 void close(){
  assert Looper.myLooper()!=Looper.getMainLooper():"adapter closed on MAIN";
  assert allowUnconfirmedCleanup || value==null || value.ownListeners()==0:"adapter revoked before unsubscribe";
  closes++;refs--;closed=true;connected=false;status=Status.CLOSED;
 }
}
class Manager extends CarPropertyManager {
 static final int SPEED=291504647,GEAR=557921322,VALID=692073501;
 final List<Integer> registrations=new ArrayList<>(),unregistrations=new ArrayList<>();
 final List<Float> rates=new ArrayList<>();final Map<Integer,Set<CarPropertyEventListener>> listeners=new HashMap<>();
 final Map<Integer,CarPropertyValue> initial=new HashMap<>();
 int failId,throwId,wrappedId,blockId,unregisterFailure,persistentUnregister,errorBeforeInitial,errorAfterInitial;CarPropertyEventListener captured;
 Runnable registrationHook;CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
 final CarPropertyEventListener foreign=new CarPropertyEventListener(){public void onChangeEvent(CarPropertyValue e){}public void onErrorEvent(int i,int a){}};
 public boolean registerListener(CarPropertyEventListener listener,int id,float hz)throws Exception {
  assert Looper.myLooper()!=Looper.getMainLooper():"registration on MAIN";
  registrations.add(id);rates.add(hz);captured=listener;
  listeners.computeIfAbsent(id,k->new HashSet<>()).add(listener);
  if(errorBeforeInitial==id)listener.onErrorEvent(id,0);
  if(initial.containsKey(id))listener.onChangeEvent(initial.get(id));
  if(errorAfterInitial==id)listener.onErrorEvent(id,0);
  if(blockId==id){entered.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("register not released");}
  if(registrationHook!=null){Runnable r=registrationHook;registrationHook=null;r.run();}
  if(throwId==id)throw new SecurityException("private error text must not be logged");
  if(wrappedId==id)throw new RuntimeException(new SecurityException("private wrapped denial"));
  return failId!=id;
 }
 public void unregisterListener(CarPropertyEventListener listener,int id){
  assert Looper.myLooper()!=Looper.getMainLooper():"unregistration on MAIN";
  unregistrations.add(id);
  if(unregisterFailure==id){unregisterFailure=0;throw new IllegalStateException();}
  if(persistentUnregister==id)throw new IllegalStateException();
  Set<CarPropertyEventListener> set=listeners.get(id);if(set!=null)set.remove(listener);
 }
 int ownListeners(){int n=0;for(Set<CarPropertyEventListener> set:listeners.values())for(CarPropertyEventListener l:set)if(l!=foreign)n++;return n;}
 void fire(int id,int area,int status,long time,Object raw){
  for(CarPropertyEventListener l:new ArrayList<>(listeners.getOrDefault(id,Collections.emptySet())))
   l.onChangeEvent(new CarPropertyValue<>(id,area,status,time,raw));
 }
 void error(int id,int area){for(CarPropertyEventListener l:new ArrayList<>(listeners.getOrDefault(id,Collections.emptySet())))l.onErrorEvent(id,area);}
 void initialValues(){initial.put(SPEED,event(SPEED,12.5f));initial.put(GEAR,event(GEAR,new Integer[]{0,3}));initial.put(VALID,event(VALID,0));}
 static CarPropertyValue event(int id,Object raw){return new CarPropertyValue<>(id,0,0,8000000000L,raw);}
}
public class SprintSpeedTest {
 static ExecutorService worker;
 static void barrier()throws Exception {worker.submit(()->{}).get(5,TimeUnit.SECONDS);}
 static void pump()throws Exception {for(int i=0;i<6;i++){Handler.drain();barrier();}Handler.drain();}
 static SprintSpeed open(Sprint run)throws Exception {SprintSpeed speed=new SprintSpeed(new Context(),run);pump();return speed;}
 static void close(SprintSpeed speed)throws Exception {speed.close();pump();}
 static void initialAndSteady()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  assert a.gets==0&&Handler.delayed.isEmpty():"connecting started no-data timeout or SDK work";
  Manager m=new Manager();m.initialValues();a.connect(m);pump();
  assert m.registrations.equals(Arrays.asList(Manager.SPEED,Manager.GEAR,Manager.VALID));
  assert m.rates.equals(Arrays.asList(20f,1f,1f));assert a.gets==1;
  assert run.samples==1&&run.kmh==12.5&&run.gear==3&&run.valid;
  assert run.timestamp==8000000000L&&run.clock==SystemClock.now;
  for(int i=0;i<100;i++)a.changed();pump();
  assert a.gets==1&&m.registrations.size()==3:"same generation repeated SDK work";
  int before=run.samples;
  for(int i=0;i<1000;i++)m.fire(Manager.SPEED,0,0,8000000001L+i,15f);
  pump();assert run.samples==before+1000&&a.gets==1&&m.registrations.size()==3;
  Handler.expire();assert run.kmh==15&&run.valid:"no-data timeout erased valid samples";
  m.fire(Manager.SPEED,7,0,1,1f);m.fire(123,0,0,1,1f);pump();assert run.samples==before+1000;
  m.fire(Manager.SPEED,0,1,20,99f);pump();assert Double.isNaN(run.kmh);
  m.fire(Manager.SPEED,0,0,21,Double.valueOf(8));pump();assert Double.isNaN(run.kmh);
  m.fire(Manager.GEAR,0,0,22,new Integer[]{1,3});m.fire(Manager.VALID,0,0,23,1);pump();assert run.gear==-1&&!run.valid;
  m.fire(Manager.GEAR,0,0,23,new Object[]{0,3});pump();assert run.gear==3;
  for(Object malformed:new Object[]{new Object[]{0,"3"},new Object[]{1,3},new Object[]{0},new Object[]{0,null}}){
   m.fire(Manager.GEAR,0,0,23,malformed);pump();assert run.gear==-1;
  }
  m.fire(Manager.GEAR,0,0,24,new Integer[]{0,4});m.fire(Manager.VALID,0,0,25,0);pump();assert run.gear==4&&run.valid;
  close(speed);assert m.ownListeners()==0&&m.unregistrations.size()==3&&a.closes==1;
  int samples=run.samples;m.captured.onChangeEvent(Manager.event(Manager.SPEED,200f));pump();assert run.samples==samples;
  speed.close();pump();assert a.closes==1;
  System.out.println("WORK healthy session: 100 unchanged notifications + 1000 samples -> 1 manager lookup, 3 registrations, no resubscribe");
 }
 static void reconnectAndQueuedCallbacks()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  Manager old=new Manager();old.initialValues();a.connect(old);pump();
  CarPropertyManager.CarPropertyEventListener oldListener=old.captured;
  Runnable oldTimer=Handler.delayed.peek();int samples=run.samples;
  old.fire(Manager.SPEED,0,0,30,99f);old.error(Manager.SPEED,0);
  a.disconnect();Manager fresh=new Manager();fresh.initialValues();a.connect(fresh);pump();
  assert run.samples==samples+1&&run.kmh==12.5&&run.gear==3&&run.valid;
  assert old.ownListeners()==0&&old.unregistrations.size()==3&&fresh.registrations.size()==3;
  oldListener.onChangeEvent(Manager.event(Manager.SPEED,300f));oldListener.onErrorEvent(Manager.GEAR,0);oldTimer.run();pump();
  assert run.kmh==12.5&&run.gear==3&&run.valid:"old callbacks contaminated new generation";
  a.disconnect();pump();assert Double.isNaN(run.kmh)&&run.gear==-1&&!run.valid&&a.closes==0;
  Manager finalManager=new Manager();finalManager.initialValues();a.connect(finalManager);pump();assert run.kmh==12.5;
  close(speed);assert a.closes==1;
 }
 static void partialFailures()throws Exception {
  for(int id:new int[]{Manager.SPEED,Manager.GEAR,Manager.VALID})for(boolean throwing:new boolean[]{false,true}){
   Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
   Manager m=new Manager();m.initialValues();if(throwing)m.throwId=id;else m.failId=id;
   a.connect(m);pump();assert m.registrations.size()==3&&m.ownListeners()==2;
   assert m.unregistrations.equals(Arrays.asList(id));
   if(id==Manager.SPEED)assert run.samples==0&&Double.isNaN(run.kmh);
   if(id==Manager.GEAR)assert run.gear==-1;
   if(id==Manager.VALID)assert !run.valid;
   String issue=run.speedIssue;Handler.expire();assert run.speedIssue.equals(issue):"timeout hid property refusal";
   close(speed);assert m.ownListeners()==0&&m.unregistrations.size()==3;
  }
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  Manager rejected=new Manager();rejected.throwId=Manager.SPEED;
  a.connect(rejected);Handler.drain();barrier();
  Manager good=new Manager();good.initialValues();a.connect(good);pump();
  assert run.kmh==12.5&&run.speedIssue.isEmpty():"queued failure erased new generation";
  close(speed);
 }
 static void initialAndErrorOrdering()throws Exception {
  for(int id:new int[]{Manager.SPEED,Manager.GEAR,Manager.VALID})for(boolean errorLast:new boolean[]{false,true}){
   Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
   Manager m=new Manager();m.initialValues();if(errorLast)m.errorAfterInitial=id;else m.errorBeforeInitial=id;
   a.connect(m);pump();
   if(errorLast){
    if(id==Manager.SPEED)assert run.samples==0&&Double.isNaN(run.kmh):"initial speed overwrote error";
    if(id==Manager.GEAR)assert run.gear==-1:"initial gear overwrote error";
    if(id==Manager.VALID)assert !run.valid:"initial validity overwrote error";
   }else assert run.kmh==12.5&&run.gear==3&&run.valid:"newer initial sample did not recover";
   m.fire(Manager.SPEED,0,0,30,20f);m.fire(Manager.GEAR,0,0,30,new Integer[]{0,3});m.fire(Manager.VALID,0,0,30,0);
   m.error(id,0);pump();
   if(id==Manager.SPEED)assert Double.isNaN(run.kmh);
   if(id==Manager.GEAR)assert run.gear==-1;
   if(id==Manager.VALID)assert !run.valid;
   m.fire(Manager.SPEED,0,0,31,21f);m.fire(Manager.GEAR,0,0,31,new Integer[]{0,4});m.fire(Manager.VALID,0,0,31,0);pump();
   assert run.kmh==21&&run.gear==4&&run.valid:"event following accepted error did not recover";
   close(speed);
  }
 }
 static void timeoutAndStatuses()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  a.state(CarServiceAdapter.Status.DENIED);pump();assert run.speedIssue.contains("доступ");assert Handler.delayed.isEmpty();
  Manager m=new Manager();a.connect(m);pump();assert Handler.delayed.size()==1;
  Handler.expire();assert run.speedIssue.equals("ГУ не передаёт скорость")&&run.validIssue.equals("Нет статуса скорости");
  close(speed);
 }
 static void closeDuringRegistration()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  Manager m=new Manager();m.blockId=Manager.SPEED;a.connect(m);Handler.drain();
  assert m.entered.await(5,TimeUnit.SECONDS);
  try {
   speed.close();assert a.closes==0:"adapter closed before registration drained";
   m.captured.onChangeEvent(Manager.event(Manager.SPEED,100f));Handler.drain();assert run.samples==0;
  }finally{m.release.countDown();}
  pump();assert m.registrations.equals(Arrays.asList(Manager.SPEED));
  assert m.unregistrations.equals(Arrays.asList(Manager.SPEED))&&m.ownListeners()==0&&a.closes==1;
 }
 static void generationDuringSetup()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  Manager stale=new Manager(),fresh=new Manager();fresh.initialValues();
  a.connect(stale);a.getHook=()->a.connect(fresh);pump();
  assert stale.registrations.isEmpty()&&fresh.registrations.size()==3&&run.kmh==12.5;
  Manager replacing=new Manager(),last=new Manager();last.initialValues();
  replacing.registrationHook=()->a.connect(last);a.connect(replacing);pump();
  assert replacing.registrations.size()==1&&replacing.ownListeners()==0&&last.registrations.size()==3;
  close(speed);
 }
 static void sharedConsumer()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;a.refs=2;
  Manager m=new Manager();m.listeners.computeIfAbsent(Manager.SPEED,k->new HashSet<>()).add(m.foreign);
  a.connect(m);pump();close(speed);
  assert a.refs==1&&m.listeners.get(Manager.SPEED).contains(m.foreign)&&m.ownListeners()==0;
 }
 static void nativeWrappedDenial()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;
  Manager m=new Manager();a.connect(m);
  a.getHook=()->{throw new RuntimeException(new SecurityException("private native constructor denial"));};pump();
  assert run.speedIssue.equals("ГУ запретило доступ к скорости"):"Native constructor wrapped denial misclassified: "+run.speedIssue;
  close(speed);
  run=new Sprint();speed=open(run);a=CarServiceAdapter.last;m=new Manager();m.wrappedId=Manager.GEAR;
  a.connect(m);pump();assert run.gearIssue.equals("Нет доступа к передаче"):"Wrapped register denial misclassified";
  close(speed);
  run=new Sprint();speed=open(run);a=CarServiceAdapter.last;m=new Manager();a.connect(m);
  a.getHook=()->{throw new RuntimeException(){public synchronized Throwable getCause(){return this;}};};pump();
  assert run.speedIssue.equals("Служба скорости недоступна"):"Cyclic cause must terminate safely";
  close(speed);
 }
 static void transientCleanup()throws Exception {
  Sprint run=new Sprint();SprintSpeed speed=open(run);CarServiceAdapter a=CarServiceAdapter.last;a.refs=2;
  Manager m=new Manager();m.listeners.computeIfAbsent(Manager.SPEED,k->new HashSet<>()).add(m.foreign);
  a.connect(m);pump();m.unregisterFailure=Manager.GEAR;close(speed);
  assert m.ownListeners()==0:"One-shot unregister failure left a subscription behind";
  assert m.unregistrations.equals(Arrays.asList(Manager.SPEED,Manager.GEAR,Manager.VALID,Manager.GEAR)):
   "Final cleanup must reconcile only failed properties after the first pass";
  assert a.closes==1&&a.refs==1&&m.listeners.get(Manager.SPEED).contains(m.foreign);
  assert m.registrations.size()==3:"Cleanup must not resubscribe";
  run=new Sprint();speed=open(run);a=CarServiceAdapter.last;a.allowUnconfirmedCleanup=true;
  m=new Manager();a.connect(m);pump();m.persistentUnregister=Manager.GEAR;int logs=android.util.Log.warnings;
  close(speed);assert a.closes==1&&m.ownListeners()==1:"Permanent failure must release adapter without claiming cleanup";
  assert m.unregistrations.equals(Arrays.asList(Manager.SPEED,Manager.GEAR,Manager.VALID,Manager.GEAR));
  assert android.util.Log.warnings>logs;
  assert android.util.Log.messages.contains("Sprint cleanup unconfirmed 2"):"Persistent cleanup must be reported as unconfirmed";
  for(String message:android.util.Log.messages)assert !message.contains("private"):"Exception payload leaked to logs";
 }
 public static void main(String[] args)throws Exception {
  assert SprintSpeedTest.class.desiredAssertionStatus();Looper.getMainLooper();
  Field field=SprintSpeed.class.getDeclaredField("worker");field.setAccessible(true);worker=(ExecutorService)field.get(null);
  try {
   if(args.length>0){
    if(args[0].equals("wrapped"))nativeWrappedDenial();
    else if(args[0].equals("cleanup"))transientCleanup();
    else throw new IllegalArgumentException(args[0]);
    return;
   }
   initialAndSteady();reconnectAndQueuedCallbacks();partialFailures();initialAndErrorOrdering();timeoutAndStatuses();
   closeDuringRegistration();generationDuringSetup();sharedConsumer();nativeWrappedDenial();transientCleanup();
   System.out.println("OK production SprintSpeed: OEM adapter, three signals, buffered initial data, metadata, per-generation callbacks, reconnect, partial failure, close/register race, shared consumer");
  }finally{worker.shutdownNow();}
 }
}
'''
}
with TemporaryDirectory() as directory:
    folder = Path(directory)
    paths = []
    for name, body in files.items():
        path = folder / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
        paths.append(path)
    subprocess.run([tools / 'javac', '--release', '8', '-Xlint:-options', '-d', folder,
                    *paths, root / 'SprintSpeed.java'], check=True)
    subprocess.run([tools / 'java', '-ea', '-cp', folder, 'dev.univ.nyanplay.SprintSpeedTest'],
                   check=True, timeout=30)
