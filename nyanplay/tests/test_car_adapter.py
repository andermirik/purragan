"""Exercise the production adapter/registration lifecycle with an installed-SDK fixture."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
sources = {
    'android/content/Context.java': '''package android.content;
public class Context {
 final java.io.File files;public Context(java.io.File f){files=f;}
 public Context getApplicationContext(){return this;}public java.io.File getFilesDir(){return files;}
}''',
    'android/content/Intent.java': 'package android.content; public class Intent {}',
    'android/app/Service.java': '''package android.app;public abstract class Service {
 public abstract android.os.IBinder onBind(android.content.Intent i);
}''',
    'android/os/RemoteException.java': 'package android.os; public class RemoteException extends Exception {}',
    'android/os/Looper.java': 'package android.os; public class Looper {public static Looper getMainLooper(){return new Looper();}}',
    'android/os/Handler.java': '''package android.os;public class Handler {
 public Handler(Looper l){}public boolean post(Runnable r){r.run();return true;}
}''',
    'android/os/IBinder.java': '''package android.os;public interface IBinder {
 int INTERFACE_TRANSACTION=1598968902;
 interface DeathRecipient {void binderDied();}
 void linkToDeath(DeathRecipient d,int f)throws RemoteException;
 boolean unlinkToDeath(DeathRecipient d,int f);
 boolean isBinderAlive();
 boolean transact(int c,Parcel p,Parcel r,int f)throws RemoteException;
}''',
    'android/os/Binder.java': '''package android.os;public class Binder implements IBinder {
 public static int uid=1000;public static int getCallingUid(){return uid;}
 public void linkToDeath(DeathRecipient d,int f)throws RemoteException {}
 public boolean unlinkToDeath(DeathRecipient d,int f){return true;}
 public boolean isBinderAlive(){return true;}
 public boolean transact(int c,Parcel p,Parcel r,int f)throws RemoteException{return onTransact(c,p,r,f);}
 protected boolean onTransact(int c,Parcel p,Parcel r,int f)throws RemoteException{return false;}
}''',
    'android/os/Parcel.java': '''package android.os;public class Parcel {
 final java.util.List<Object> values=new java.util.ArrayList<>();int at;
 public static Parcel obtain(){return new Parcel();}public void recycle(){}
 public void writeInterfaceToken(String s){writeString(s);}
 public void enforceInterface(String s){if(!s.equals(readString()))throw new SecurityException();}
 public void writeString(String s){values.add(s);}public String readString(){return (String)values.get(at++);}
 public void writeInt(int n){values.add(n);}public int readInt(){return (Integer)values.get(at++);}
 public void writeStrongBinder(IBinder b){values.add(b);}public IBinder readStrongBinder(){return (IBinder)values.get(at++);}
 public int dataAvail(){return values.size()-at;}public void writeNoException(){}public void readException(){}
}''',
    'android/util/Log.java': 'package android.util; public class Log {public static void w(String t,String m){}}',
    'android/system/Os.java': '''package android.system;public class Os {
 public static void chmod(String f,int mode)throws Exception {
  if(mode!=0600)throw new AssertionError();
  java.nio.file.Files.setPosixFilePermissions(java.nio.file.Paths.get(f),
   java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
 }
}''',
    'android/car/ICar.java': '''package android.car;public interface ICar {
 android.os.IBinder getCarService(String s);
 class Stub {public static ICar asInterface(android.os.IBinder b){return (ICar)b;}}
}''',
    'android/car/Car.java': '''package android.car;public class Car {
 public static int creates,disconnects;final ICar remote;
 final java.util.Map<String,Object> managers=new java.util.HashMap<>();
 public Car(android.content.Context c,ICar r,android.os.Handler h){remote=r;creates++;}
 public Object getCarManager(String s){
  if(s.equals("input")||s.equals("wt_car_input"))return null;
  if(s.equals("missing"))return null;
  if(!managers.containsKey(s))managers.put(s,s.equals("property")?
   new android.car.hardware.property.CarPropertyManager():new Object());
  return managers.get(s);
 }
 public void disconnect(){disconnects++;}
}''',
    'android/car/hardware/CarPropertyValue.java': '''package android.car.hardware;public class CarPropertyValue<T> {
 public int status=1;public long timestamp=123456789012345678L;public T value;
 public int getStatus(){return status;}public long getTimestamp(){return timestamp;}public T getValue(){return value;}
}''',
    'android/car/hardware/property/CarPropertyManager.java': '''package android.car.hardware.property;
public class CarPropertyManager {
 public int writes;public boolean fail;
 public <T>android.car.hardware.CarPropertyValue<T> getProperty(Class<T> t,int p,int a){
  android.car.hardware.CarPropertyValue<T> v=new android.car.hardware.CarPropertyValue<>();v.value=t.cast(2);return v;
 }
 public <T>void setProperty(Class<T> t,int p,int a,T v){writes++;if(fail)throw new IllegalStateException("uncertain");}
}''',
    'android/car/input/CarInputManager.java': '''package android.car.input;public class CarInputManager {
 public static int creates;
 public CarInputManager(android.os.IBinder b,android.content.Context c,android.os.Handler h){creates++;}
 public void onCarDisconnected(){}
}''',
    'dev/univ/nyanplay/SuperRaceService.java': '''package dev.univ.nyanplay;
class BluetoothEqService {static int musicSession(){return 42;}}
class SuperRaceService {static boolean requested,pending;static void carAdapter(android.content.Context c,boolean b,boolean cleanup){requested=b;pending=cleanup;}}
''',
    'dev/univ/nyanplay/OptionalTest.java': '''package dev.univ.nyanplay;public class OptionalTest {
 public static void main(String[] args)throws Exception {
  CarServiceAdapter adapter=CarServiceAdapter.open(new android.content.Context(new java.io.File(args[0])),null);
  assert !adapter.isConnected();adapter.close();assert adapter.status()==CarServiceAdapter.Status.CLOSED;
  System.out.println("OK car adapter opens/closes without optional android.car library");
 }
}''',
    'dev/univ/nyanplay/AdapterTest.java': '''package dev.univ.nyanplay;
import android.os.*;import java.io.*;import java.nio.file.*;import android.car.*;
public class AdapterTest {
 static class Relay extends Binder implements ICar {
  DeathRecipient death;int revoked;boolean dead;
  public IBinder getCarService(String s){assert s.equals("car_inputkey");return this;}
  public void linkToDeath(DeathRecipient d,int f)throws RemoteException {if(dead)throw new RemoteException();death=d;}
  public boolean unlinkToDeath(DeathRecipient d,int f){return true;}
  protected boolean onTransact(int c,Parcel p,Parcel r,int f){
   assert c==100;p.enforceInterface("android.car.ICar");revoked++;r.writeNoException();return true;
  }
 }
 static int send(IBinder registry,int code,int version,String token,IBinder relay)throws Exception {
  Parcel p=Parcel.obtain(),r=Parcel.obtain();p.writeInterfaceToken("dev.univ.nyanplay.CAR_BROKER");
  p.writeInt(version);p.writeString(token);p.writeStrongBinder(relay);registry.transact(code,p,r,0);r.readException();return code==3?r.readInt():0;
 }
 static String token(Path directory)throws Exception{return new String(Files.readAllBytes(directory.resolve("car-broker.token")),"US-ASCII");}
 static void fails(Class<? extends Throwable> expected,Checked operation)throws Exception {
  try{operation.run();throw new AssertionError("Expected "+expected);}catch(Throwable t){if(!expected.isInstance(t))throw t;}
 }
 interface Checked {void run()throws Exception;}
 static void drain()throws Exception {
  java.lang.reflect.Field field=CarServiceAdapter.class.getDeclaredField("CLEANUP");field.setAccessible(true);
  ((java.util.concurrent.ExecutorService)field.get(null)).submit(()->{}).get(5,java.util.concurrent.TimeUnit.SECONDS);
 }
 public static void main(String[] args)throws Exception {
  Path directory=Paths.get(args[0]);android.content.Context context=new android.content.Context(directory.toFile());
  int[] events={0};CarServiceAdapter first=CarServiceAdapter.open(context,()->events[0]++);
  assert events[0]==1 && !first.isConnected() && SuperRaceService.requested;
  String nonce=token(directory);assert nonce.matches("[0-9a-f]{64}");
  assert Files.getPosixFilePermissions(directory.resolve("car-broker.token")).equals(
   java.nio.file.attribute.PosixFilePermissions.fromString("rw-------"));
  CarServiceAdapter second=CarServiceAdapter.open(context,null);assert nonce.equals(token(directory));
  IBinder registry=new CarBrokerService().onBind(null);Relay relay=new Relay();
  Binder.uid=12345;fails(SecurityException.class,()->send(registry,1,1,nonce,relay));
  Binder.uid=1000;fails(SecurityException.class,()->send(registry,1,1,"wrong",relay));
  fails(IllegalArgumentException.class,()->send(registry,1,2,nonce,relay));assert !first.isConnected();
  CarServiceAdapter.transportStatus("ROOT_UNAVAILABLE");assert first.status()==CarServiceAdapter.Status.DENIED;
  send(registry,1,1,nonce,relay);assert first.isConnected() && second.isConnected() && Car.creates==1;
  assert send(registry,3,1,nonce,relay)==42 && send(registry,3,1,nonce,new Relay())==0;
  fails(SecurityException.class,()->send(registry,3,1,"wrong",relay));
  long generation=first.generation();send(registry,1,1,nonce,relay);assert first.generation()==generation && Car.creates==1;
  CarServiceAdapter.transportStatus("WRONG_BUILD");assert first.status()==CarServiceAdapter.Status.CONNECTED;
  assert first.manager("audio")==second.manager("audio");assert first.car()==second.car();
  fails(UnsupportedOperationException.class,()->first.manager("missing"));
  assert first.manager("input")==first.manager("wt_car_input");assert android.car.input.CarInputManager.creates==1;
  assert first.manager("car_inputkey")!=first.manager("input");
  android.car.hardware.CarPropertyValue<Integer> observed=first.read(Integer.class,557846434,16777216);
  assert observed.getStatus()==1 && observed.getTimestamp()==123456789012345678L && observed.getValue()==2;
  android.car.hardware.property.CarPropertyManager properties=first.manager("property",android.car.hardware.property.CarPropertyManager.class);
  first.set(Integer.class,557846434,16777216,1);assert properties.writes==1;
  properties.fail=true;fails(IllegalStateException.class,()->first.set(Integer.class,557846434,16777216,2));
  assert properties.writes==2:"Setter retried";
  send(registry,2,1,nonce,new Relay());assert first.isConnected():"Stale invalidation disconnected live session";
  relay.death.binderDied();drain();assert !first.isConnected() && first.generation()>generation && Car.disconnects==1;
  generation=first.generation();Relay next=new Relay();send(registry,1,1,nonce,next);
  assert first.isConnected() && first.generation()>generation && Car.creates==2;
  assert first.manager("audio")!=null;
  int[] cleaned={0};first.onClose(()->{assert next.revoked==0;cleaned[0]++;});
  second.onClose(()->{assert next.revoked==0;cleaned[0]++;});
  first.close();drain();assert cleaned[0]==1 && first.status()==CarServiceAdapter.Status.CLOSED && second.isConnected() && next.revoked==0;
  fails(IllegalStateException.class,()->first.manager("audio"));assert Files.exists(directory.resolve("car-broker.token"));
  second.close();second.close();drain();assert cleaned[0]==2 && next.revoked==1 && !SuperRaceService.requested && !SuperRaceService.pending;
  assert !Files.exists(directory.resolve("car-broker.token"));
  CarServiceAdapter third=CarServiceAdapter.open(context,null);String rotated=token(directory);assert !rotated.equals(nonce);
  fails(SecurityException.class,()->send(registry,1,1,nonce,new Relay()));
  Relay dead=new Relay();dead.dead=true;fails(IllegalStateException.class,()->send(registry,1,1,rotated,dead));
  drain();assert !third.isConnected() && dead.revoked==1;
  third.close();assert SuperRaceService.pending;
  System.out.println("OK production car adapter: UID/token auth, native SDK, metadata, input alias, no write retry, generation/death/reconnect, shared clients, revoke and token rotation");
 }
}''',
}

with TemporaryDirectory() as temporary:
    folder = Path(temporary)
    files = []
    for relative, source in sources.items():
        path = folder / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(source)
        files.append(path)
    classes = folder / 'classes'
    javac = Path('/opt/homebrew/opt/openjdk/bin/javac')
    subprocess.run([javac, '--release', '8', '-d', classes, *files,
                    root / 'CarServiceAdapter.java', root / 'CarBrokerService.java'], check=True)
    state = folder / 'private'
    state.mkdir()
    subprocess.run([javac.with_name('java'), '-ea', '-cp', classes,
                    'dev.univ.nyanplay.AdapterTest', state], check=True)
    (classes / 'android/car').rename(folder / 'optional-car-library')
    subprocess.run([javac.with_name('java'), '-ea', '-cp', classes,
                    'dev.univ.nyanplay.OptionalTest', state], check=True)
