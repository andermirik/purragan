"""Exercise the native OEM relay with identity-aware Binder and Parcel stand-ins."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
jdk = Path('/opt/homebrew/opt/openjdk/bin')
files = {
    'android/os/RemoteException': 'public class RemoteException extends Exception {public RemoteException(String s){super(s);}}',
    'android/os/IInterface': 'public interface IInterface {}',
    'android/os/IBinder': '''public interface IBinder {
 int INTERFACE_TRANSACTION=1598968902,FLAG_ONEWAY=1;
 interface DeathRecipient {void binderDied();}
 boolean transact(int c,Parcel d,Parcel r,int f)throws RemoteException;
 String getInterfaceDescriptor()throws RemoteException;
 void linkToDeath(DeathRecipient d,int flags)throws RemoteException;
 boolean unlinkToDeath(DeathRecipient d,int flags);
}''',
    'android/os/Binder': '''public class Binder implements IBinder {
 public static int uid=12345;String descriptor;
 public static int getCallingUid(){return uid;}
 public static long clearCallingIdentity(){int before=uid;uid=1000;return before;}
 public static void restoreCallingIdentity(long token){uid=(int)token;}
 public void attachInterface(IInterface i,String d){descriptor=d;}
 public String getInterfaceDescriptor(){return descriptor;}
 public final boolean transact(int c,Parcel d,Parcel r,int f)throws RemoteException {
  d.setDataPosition(0);try{return onTransact(c,d,r,f);}finally{if(r!=null)r.setDataPosition(0);}
 }
 protected boolean onTransact(int c,Parcel d,Parcel r,int f)throws RemoteException{return false;}
 public void linkToDeath(DeathRecipient d,int f){}
 public boolean unlinkToDeath(DeathRecipient d,int f){return true;}
}''',
    'android/os/Parcel': '''import java.util.*;
public class Parcel {
 final java.util.List<Object> values=new ArrayList<>();int at;
 public static Parcel obtain(){return new Parcel();} public void recycle(){}
 public void writeInterfaceToken(String d){writeString(d);}
 public void enforceInterface(String d){if(!d.equals(readString()))throw new SecurityException();}
 public void writeString(String s){values.add(s);} public String readString(){return (String)values.get(at++);}
 public void writeInt(int n){values.add(n);} public int readInt(){return (Integer)values.get(at++);}
 public void writeStrongBinder(IBinder b){values.add(b);} public IBinder readStrongBinder(){return (IBinder)values.get(at++);}
 public void writeNoException(){writeInt(0);} public void readException(){if(readInt()!=0)throw new SecurityException();}
 public void setDataPosition(int n){at=n;}
}''',
    'android/os/Looper': 'public class Looper {}',
    'android/os/HandlerThread': 'public class HandlerThread {public HandlerThread(String s){}public void start(){}public Looper getLooper(){return new Looper();}}',
    'android/os/Handler': '''public class Handler {
 static final java.util.ArrayDeque<Runnable> queue=new java.util.ArrayDeque<>();
 public static int posts,delayed;public static long lastDelay;
 public Handler(Looper l){}public boolean post(Runnable r){posts++;queue.add(r);return true;}
 public boolean postDelayed(Runnable r,long delay){delayed++;lastDelay=delay;return true;} public void removeCallbacks(Runnable r){}
 public static void clear(){queue.clear();}
 public static void drain(){int count=0;while(!queue.isEmpty()){if(++count>100)throw new AssertionError("loop");queue.remove().run();}}
}''',
    'android/content/ComponentName': 'public class ComponentName {public ComponentName(String p,String c){}}',
    'android/content/Intent': 'public class Intent {public Intent(){}public Intent(String a){}public Intent setComponent(ComponentName c){return this;}}',
    'android/content/ServiceConnection': '''public interface ServiceConnection {
 void onServiceConnected(ComponentName n,android.os.IBinder b);void onServiceDisconnected(ComponentName n);
 default void onBindingDied(ComponentName n){} default void onNullBinding(ComponentName n){}
}''',
    'android/content/pm/ApplicationInfo': 'public class ApplicationInfo {public int uid=12345;}',
    'android/content/pm/PackageManager': 'public class PackageManager {public ApplicationInfo getApplicationInfo(String p,int f){return new ApplicationInfo();}}',
    'android/content/Context': '''public class Context {
 public static final int BIND_AUTO_CREATE=1;
 public static int binds;
 public final java.util.List<ServiceConnection> bindings=new java.util.ArrayList<>();
 public String getPackageName(){return "com.incall.apps.vehiclesetting";}
 public Context getApplicationContext(){return this;}
 public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}
 public boolean bindService(Intent i,ServiceConnection c,int f){binds++;bindings.add(c);return true;}
 public void unbindService(ServiceConnection c){}
}''',
    'android/util/Log': 'public class Log {public static int w(String t,String m){return 0;}}',
    'dev/univ/nyanplay/car/BrokerTest': '''import android.os.*;
import java.lang.reflect.*;
public class BrokerTest {
 static final String CAR="android.car.ICar",PROPERTY="android.car.hardware.property.ICarProperty";
 static void field(Object o,String name,Object value)throws Exception {
  Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);f.set(o,value);
 }
 static Object field(Object o,String name)throws Exception {
  Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);
 }
 static void invoke(Object o,String name,Class<?>[] types,Object... args)throws Exception {
  Method m=o.getClass().getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(o,args);
 }
 static class Property extends Binder {
  int calls,flags,reads,writes,descriptors;boolean fail;IBinder callback;
  Property(){attachInterface(null,PROPERTY);}
  public String getInterfaceDescriptor(){descriptors++;return super.getInterfaceDescriptor();}
  protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
   assert Binder.getCallingUid()==1000;data.enforceInterface(PROPERTY);
   calls++;this.flags=flags;callback=data.readStrongBinder();
   assert code==7 || code==8;assert data.readInt()==557846434;
   if(code==7)reads++;else {assert data.readInt()==1;writes++;}
   if(fail)throw new RemoteException("fixture");
   if(reply!=null){reply.writeNoException();reply.writeStrongBinder(callback);}return true;
  }
 }
 static class Car extends Binder {
  final Property property=new Property();int calls;
  Car(){attachInterface(null,CAR);}
  protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
   assert Binder.getCallingUid()==1000;data.enforceInterface(CAR);calls++;
   if(code==2){String name=data.readString();reply.writeNoException();reply.writeStrongBinder(name.equals("missing")?null:property);}
   else if(code==3){reply.writeNoException();reply.writeInt(5);}else throw new AssertionError();return true;
  }
 }
 static Parcel request(String descriptor){Parcel p=Parcel.obtain();p.writeInterfaceToken(descriptor);return p;}
 static IBinder manager(CarServiceBroker.Top top,String name)throws Exception {
  Parcel p=request(CAR),r=Parcel.obtain();p.writeString(name);assert top.transact(2,p,r,0);r.readException();return r.readStrongBinder();
 }
 static void rejected(IBinder b,int code,String descriptor)throws Exception {
  try{b.transact(code,request(descriptor),Parcel.obtain(),0);throw new AssertionError("accepted");}
  catch(SecurityException|RemoteException expected){}
 }
 public static void main(String[] args)throws Exception {
  assert BrokerTest.class.desiredAssertionStatus();
  Constructor<CarServiceBroker> c=CarServiceBroker.class.getDeclaredConstructor(android.content.Context.class);c.setAccessible(true);
  CarServiceBroker broker=c.newInstance(new android.content.Context());Car target=new Car();
  CarServiceBroker.Generation g=broker.new Generation("aabbccddeeff00112233445566778899",12345,target);
  field(broker,"current",g);
  IBinder cabin=manager(g.top,"cabin"),sensor=manager(g.top,"sensor");
  assert cabin==sensor:"aliases must reuse exact relay";
  assert manager(g.top,"missing")==null;
  Parcel read=request(CAR),readReply=Parcel.obtain();g.top.transact(3,read,readReply,0);readReply.readException();assert readReply.readInt()==5;
  int carCalls=target.calls;
  rejected(g.top,1,CAR);assert target.calls==carCalls;
  Binder.uid=23456;rejected(g.top,2,CAR);rejected(cabin,7,PROPERTY);assert target.property.calls==0;
  Binder.uid=12345;Binder callback=new Binder();Parcel data=request(PROPERTY),reply=Parcel.obtain();
  data.writeStrongBinder(callback);data.writeInt(557846434);assert cabin.transact(7,data,reply,0);
  reply.readException();assert reply.readStrongBinder()==callback;assert target.property.callback==callback;
  assert Binder.uid==12345;
  data=request(PROPERTY);data.writeStrongBinder(callback);data.writeInt(557846434);
  assert cabin.transact(7,data,null,IBinder.FLAG_ONEWAY);assert target.property.flags==IBinder.FLAG_ONEWAY;
  target.property.fail=true;data=request(PROPERTY);data.writeStrongBinder(callback);data.writeInt(557846434);
  try{cabin.transact(7,data,Parcel.obtain(),0);throw new AssertionError();}catch(RemoteException expected){}
  assert Binder.uid==12345:"identity must restore on exception";
  // The resident relay does not rebuild/bootstrap anything on steady traffic.
  // Count actual forwarding work, including a write which transmits then throws.
  target.property.fail=false;
  int oldReads=target.property.reads,oldCalls=target.property.calls,oldTop=target.calls;
  int oldDescriptors=target.property.descriptors,oldBinds=android.content.Context.binds,oldPosts=Handler.posts;
  for(int index=0;index<1000;index++) {
   Parcel p=request(PROPERTY);p.writeStrongBinder(callback);p.writeInt(557846434);
   assert cabin.transact(7,p,Parcel.obtain(),0);
  }
  assert target.property.reads-oldReads==1000 && target.property.calls-oldCalls==1000;
  assert target.calls==oldTop && target.property.descriptors==oldDescriptors;
  assert android.content.Context.binds==oldBinds && Handler.posts==oldPosts;
  target.property.fail=true;int oldWrites=target.property.writes;
  Parcel mutation=request(PROPERTY);mutation.writeStrongBinder(callback);mutation.writeInt(557846434);mutation.writeInt(1);
  try{cabin.transact(8,mutation,Parcel.obtain(),0);throw new AssertionError();}catch(RemoteException expected){}
  assert target.property.writes-oldWrites==1 && target.property.calls-oldCalls==1001;
  assert target.calls==oldTop && android.content.Context.binds==oldBinds && Handler.posts==oldPosts;
  target.property.fail=false;int count=target.property.calls;
  Parcel revoke=Parcel.obtain();assert g.top.transact(100,request(CAR),revoke,0);revoke.readException();
  rejected(cabin,7,PROPERTY);rejected(g.top,2,CAR);assert target.property.calls==count;
  CarServiceBroker.Generation newer=broker.new Generation("ffeeddccbbaa00998877665544332211",12345,target);
  field(broker,"current",newer);assert manager(newer.top,"cabin")!=cabin;
  rejected(cabin,7,PROPERTY);
  // Bootstrap registration and CarService loss use the exact same top Binder.
  CarServiceBroker lifecycle=c.newInstance(new android.content.Context());Car backend=new Car();
  final IBinder[] registered={null};final int[] notifications={0};
  Binder registry=new Binder(){protected boolean onTransact(int code,Parcel d,Parcel r,int f) {
   assert Binder.uid==1000;d.enforceInterface("dev.univ.nyanplay.CAR_BROKER");
   assert d.readInt()==1;assert d.readString().equals("00112233445566778899aabbccddeeff");
   IBinder relay=d.readStrongBinder();
   if(code==1)registered[0]=relay;else {assert code==2;assert registered[0]==relay;}
   notifications[0]++;r.writeNoException();return true;
  }};
  field(lifecycle,"nonce","00112233445566778899aabbccddeeff");field(lifecycle,"appUid",12345);
  Object carBinding=field(lifecycle,"car"),registryBinding=field(lifecycle,"registry");
  field(carBinding,"target",backend);field(registryBinding,"target",registry);
  Binder.uid=1000;invoke(lifecycle,"publish",new Class<?>[0]);
  assert notifications[0]==1 && registered[0]!=null;
  Binder.uid=12345;IBinder stale=manager((CarServiceBroker.Top)registered[0],"cabin");
  Binder.uid=1000;invoke(lifecycle,"lost",new Class<?>[]{boolean.class,IBinder.class},true,backend);
  assert notifications[0]==2;assert field(lifecycle,"current")==null;
  assert field(lifecycle,"nonce").equals("00112233445566778899aabbccddeeff");
  Binder.uid=12345;rejected(stale,7,PROPERTY);
  // Real callback queuing: an unannounced backend replacement invalidates the
  // old native managers, publishes tx2, then registers the replacement relay.
  java.nio.file.Path token=java.nio.file.Paths.get(args[0]);
  java.nio.file.Files.write(token,"00112233445566778899aabbccddeeff".getBytes("US-ASCII"));
  Handler.clear();android.content.Context ctx=new android.content.Context();
  CarServiceBroker queued=c.newInstance(ctx);Handler.clear();
  field(queued,"nonce","00112233445566778899aabbccddeeff");field(queued,"appUid",12345);
  Object qbCar=field(queued,"car"),qbRegistry=field(queued,"registry");
  invoke(qbRegistry,"bind",new Class<?>[0]);invoke(qbCar,"bind",new Class<?>[0]);
  android.content.ServiceConnection registryConnection=ctx.bindings.get(0),carConnection=ctx.bindings.get(1);
  Binder.uid=1000;registryConnection.onServiceConnected(null,registry);carConnection.onServiceConnected(null,backend);Handler.drain();
  IBinder firstTop=registered[0];Binder.uid=12345;IBinder firstManager=manager((CarServiceBroker.Top)firstTop,"cabin");
  Car replacement=new Car();int before=notifications[0];Binder.uid=1000;
  carConnection.onServiceConnected(null,replacement);Handler.drain();
  assert notifications[0]==before+2 && registered[0]!=firstTop;
  assert field(field(queued,"current"),"target")==replacement;
  Binder.uid=12345;rejected(firstManager,7,PROPERTY);
  // Queue every stale callback before unbinding; none may mutate a later bind.
  Binder.uid=1000;Car obsolete=new Car();
  carConnection.onServiceConnected(null,obsolete);carConnection.onServiceDisconnected(null);
  carConnection.onBindingDied(null);carConnection.onNullBinding(null);
  invoke(qbCar,"unbind",new Class<?>[0]);invoke(qbCar,"bind",new Class<?>[0]);
  android.content.ServiceConnection nextConnection=ctx.bindings.get(2);
  Car latest=new Car();nextConnection.onServiceConnected(null,latest);Handler.drain();
  assert field(qbCar,"target")==latest;assert field(field(queued,"current"),"target")==latest;
  assert field(qbCar,"connection")==nextConnection && field(qbCar,"bound").equals(Boolean.TRUE);
  // Null-binding must wait before attempting another bind; real disconnection
  // still queues its immediate watcher so normal recovery does not slow down.
  int boundBefore=android.content.Context.binds,delayedBefore=Handler.delayed;
  nextConnection.onNullBinding(null);Handler.drain();
  assert !((Boolean)field(qbCar,"bound"));assert android.content.Context.binds==boundBefore;
  assert Handler.delayed==delayedBefore+1 && Handler.lastDelay==1000;
  invoke(qbCar,"bind",new Class<?>[0]);
  android.content.ServiceConnection afterNull=ctx.bindings.get(3);Car recovered=new Car();
  afterNull.onServiceConnected(null,recovered);Handler.drain();
  int immediateBefore=Handler.posts;delayedBefore=Handler.delayed;
  afterNull.onServiceDisconnected(null);Handler.drain();
  assert Handler.posts>=immediateBefore+2 && Handler.delayed==delayedBefore+1;
  assert field(qbCar,"target")==null && field(queued,"current")==null;
  java.nio.file.Files.delete(token);
  ((Runnable)field(queued,"watch")).run();Handler.drain();
  assert field(queued,"nonce")==null && !((Boolean)field(qbCar,"bound")) && !((Boolean)field(qbRegistry,"bound"));
  int bindsAfterClose=android.content.Context.binds;
  for(int i=0;i<100;i++)((Runnable)field(queued,"watch")).run();
  assert android.content.Context.binds==bindsAfterClose;
  java.nio.file.Files.write(token,"bbaabbccddeeff001122334455667788".getBytes("US-ASCII"));
  ((Runnable)field(queued,"watch")).run();
  assert android.content.Context.binds==bindsAfterClose+2;
  java.nio.file.Files.delete(token);
  ((Runnable)field(queued,"watch")).run();Handler.drain();
  assert field(queued,"nonce")==null && !((Boolean)field(qbCar,"bound")) && !((Boolean)field(qbRegistry,"bound"));
  System.out.println("OK native relay UID, identity, aliases, callback, oneway, failure, revoke, replacement and queued stale callbacks");
  System.out.println("WORK 1000 unchanged reads: 1000 native manager transactions, 0 manager discovery/metadata/binds/worker posts; 1 ambiguous mutation: 1 write, 0 replay");
 }
}''',
}

with TemporaryDirectory() as directory:
    base = Path(directory).resolve()
    sources = []
    for name, body in files.items():
        path = base / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + name.rsplit('/', 1)[0].replace('/', '.') + ';\n' + body)
        sources.append(path)
    source = root / 'car-helper/dev/univ/nyanplay/car/CarServiceBroker.java'
    fixture = base / source.name
    fixture.write_text(source.read_text().replace('/data/local/tmp/nyanplay-hook/control/car-token', str(base / 'car-token')))
    source = fixture
    subprocess.run([jdk / 'javac', '--release', '8', '-d', base, *sources, source], check=True)
    subprocess.run([jdk / 'java', '-ea', '-cp', base, 'dev.univ.nyanplay.car.BrokerTest', base / 'car-token'], check=True)
