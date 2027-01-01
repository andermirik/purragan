from tempfile import TemporaryDirectory
from pathlib import Path
import subprocess
stubs={
"android.provider.Settings":"public class Settings {public static class Global { public static int getInt(Object c,String n,int d){return 9;} }}",
"android.content.Context":"""public class Context {
 public static final int BIND_AUTO_CREATE=1;
 public Context getApplicationContext(){return this;}
 public SharedPreferences getSharedPreferences(String k,int x){return p;}
 public final SharedPreferences p=new SharedPreferences();
 public Object getContentResolver(){return this;}
 public class PM {public android.content.res.Resources getResourcesForApplication(String k){return new android.content.res.Resources();}}
 public PM getPackageManager(){return new PM();}
 public boolean bindService(Intent i, ServiceConnection s,int flags){return false;}
 public void unbindService(ServiceConnection s){}
}""",
"android.content.SharedPreferences":"""public class SharedPreferences extends java.util.HashMap<String,Integer> {
 public int getInt(String n,int d){return getOrDefault(n,d);}
 public SharedPreferences edit(){return this;}
 public SharedPreferences putInt(String n,int v){put(n,v);return this;}
 public boolean commit(){return true;}
}""",
"android.content.ServiceConnection":"public interface ServiceConnection{default void onBindingDied(ComponentName n){}void onServiceConnected(ComponentName n,android.os.IBinder b);void onServiceDisconnected(ComponentName n);}",
"android.content.ComponentName":"public class ComponentName{}",
"android.content.Intent":"public class Intent{public Intent(String n){} public Intent setClassName(String p,String n){return this;}}",
"android.content.res.Resources":"""public class Resources {public int getIdentifier(String k,String n,String p){return 1;} public String getString(int n){return "XF6020";}}""",
"android.os.IBinder":"public interface IBinder {String getInterfaceDescriptor();boolean transact(int op,Parcel d,Parcel r,int f);}",
"android.os.RemoteException":"public class RemoteException extends Exception {}",
"android.os.Parcel":"""public class Parcel{
 public static Parcel obtain(){return new Parcel();}
 public int value;
 public void writeInterfaceToken(String s){}
 public void writeInt(int n){value+=n;}
 public int readInt(){return value;}
 public void readException(){}
 public void recycle(){}
}""",
"dev.univ.nyanplay.Challenge":"""import android.content.*; import android.os.*;
class PlaySettings{static final String PREFERENCES="test";}
public class Challenge extends Context implements IBinder {
 int mode=6,bypass=0,binds,gets,unbinds;
 ServiceConnection connection;
 Runnable duringBind,duringRead,afterMode;
 boolean failUnbind;
 java.util.List<Integer> writes=new java.util.ArrayList<>();
 public boolean bindService(Intent i,ServiceConnection link,int flags){
  binds++;connection=link;
  if(duringBind!=null){Runnable job=duringBind;duringBind=null;job.run();}
  link.onServiceConnected(new ComponentName(),this);return true;
 }
 public void unbindService(ServiceConnection s){unbinds++;if(failUnbind)throw new IllegalArgumentException("closed");}
 public String getInterfaceDescriptor(){return "com.iflytek.autofly.audioservice.aidl.IAudioServiceAIDL";}
 public boolean transact(int op,Parcel data,Parcel reply,int flags){
  switch(op){
  case 64: gets++;if(duringRead!=null){Runnable job=duringRead;duringRead=null;job.run();}reply.value=mode;break;
  case 65: reply.value=-2002;break;
  case 60: mode=data.value;writes.add(mode);
   if(afterMode!=null){Runnable job=afterMode;afterMode=null;job.run();}
   break;
  case 73: bypass=data.value;writes.add(bypass);break;
  case 74: reply.value=bypass;break;
  default: throw new AssertionError(op);
  }
  return true;
 }
 static MicSession start(Challenge c){
  MicSession voice=MicSession.claim(c,()->{});
  c.p.putInt(HfpDsp.KEY,1);
  voice.prepare(()->true);
  assert c.mode==4 && HfpDsp.pending(c);
  return voice;
 }
 private static void checkDelayedVoice() throws Exception {
   Challenge speaker=new Challenge();speaker.p.putInt(HfpDsp.KEY,1);
   MicSession.assistant(speaker,true,()->true);
   for(boolean call:new boolean[]{false,true}){
    java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
    java.util.concurrent.CountDownLatch restored=new java.util.concurrent.CountDownLatch(1);
    speaker.afterMode=()->{started.countDown();
     try{if(!release.await(3,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError();}
     catch(InterruptedException e){throw new AssertionError();}
     speaker.afterMode=restored::countDown;};
    MicSession request=MicSession.claim(speaker,()->{});
    request.prepareVoice(()->true);
    assert started.await(3,java.util.concurrent.TimeUnit.SECONDS);
    if(call)MicSession.bluetooth(true);
    request.close();release.countDown();
    if(call){
     MicSession.sync(speaker,()->true);
     assert speaker.mode==4;
     MicSession.bluetooth(false);
     MicSession.sync(speaker,()->true);
    }
    assert restored.await(3,java.util.concurrent.TimeUnit.SECONDS);
    assert speaker.mode==6;
    System.out.println("OK delayed DSP: HFP="+call+" writes="+speaker.writes+" binds="+speaker.binds);
   }
   MicSession.assistant(speaker,false,()->true);
 }
 public static void main(String[] args) throws Exception {
  checkDelayedVoice();
  Challenge c=new Challenge();
  MicSession voice=start(c);
  c.duringRead=()->MicSession.bluetooth(true);
  voice.close();
  assert c.mode==4 && HfpDsp.pending(c) && c.writes.size()==1:c.writes;
  MicSession.sync(c,()->true);
  assert c.mode==4 && c.writes.size()==1;
  MicSession.bluetooth(false);
  MicSession.sync(c,()->true);
  assert c.mode==6 && !HfpDsp.pending(c);
  Challenge d=new Challenge();
  MicSession v=MicSession.claim(d,()->{});
  d.p.putInt(HfpDsp.KEY,1);
  d.duringBind=()->d.p.putInt(HfpDsp.KEY,0);
  v.prepare(()->true);
  assert d.writes.isEmpty() && !HfpDsp.pending(d);
  MicSession.sync(d,()->true);
  assert d.mode==6 && d.writes.isEmpty();
  v.close();
  Challenge e=new Challenge();
  MicSession w=start(e);
  e.failUnbind=true;
  w.close();
  assert e.mode==6 && !HfpDsp.pending(e);
  Context activity=new Context(){
   public Context getApplicationContext(){return e;}
   public boolean bindService(Intent i,ServiceConnection link,int flags){throw new AssertionError();}
  };
  MicSession fromActivity=MicSession.claim(activity,()->{});
  fromActivity.prepare(()->true);
  assert e.mode==4;
  fromActivity.close();
  assert e.mode==6;
  Challenge f=new Challenge();
  MicSession x=start(f);
  MicSession.bluetooth(true);
  x.close();
  MicSession.sync(f,()->true);
  assert f.mode==4 && f.writes.size()==1;
  MicSession.bluetooth(false);
  MicSession.sync(f,()->true);
  Challenge partial=new Challenge();
  partial.bypass=1;
  partial.afterMode=()->MicSession.bluetooth(true);
  MicSession interrupted=start(partial);
  interrupted.close();
  assert partial.bypass==1 && partial.writes.size()==1;
  MicSession.sync(partial,()->true);
  assert partial.writes.equals(java.util.Arrays.asList(4,0)):partial.writes;
  assert HfpDsp.pending(partial);
  MicSession.bluetooth(false);
  MicSession.sync(partial,()->true);
  assert partial.writes.equals(java.util.Arrays.asList(4,0,1,6));
  assert !HfpDsp.pending(partial);
  Challenge warm=new Challenge();
  warm.p.putInt(HfpDsp.KEY,1);
  MicSession.assistant(warm,true,()->true);
  assert warm.binds==1 && warm.unbinds==0 && warm.mode==6;
  int reads=warm.gets;
  for(int n=0;n<1000;n++){
   MicSession command=MicSession.claim(warm,()->{});
   assert command!=null;
   command.close();
  }
  assert warm.binds==1 && warm.gets==reads && warm.writes.isEmpty() && warm.unbinds==0;
  warm.p.putInt(HfpDsp.KEY,2);
  MicSession.sync(warm,()->true);
  assert warm.mode==6 && warm.binds==1 && warm.unbinds==0;
  MicSession prompt=MicSession.claim(warm,()->{});
  prompt.prepare(()->true);
  assert warm.mode==9 && warm.binds==1;
  prompt.close();
  MicSession.sync(warm,()->true);
  assert warm.mode==6 && warm.unbinds==0;
  warm.p.putInt(HfpDsp.KEY,0);
  MicSession.sync(warm,()->true);
  assert warm.mode==6 && warm.unbinds==1 && !HfpDsp.pending(warm);
  warm.mode=4;
  warm.p.putInt(HfpDsp.KEY,1);
  MicSession.sync(warm,()->true);
  assert !HfpDsp.pending(warm) && warm.binds==2;
  MicSession.assistant(warm,false,()->true);
  assert warm.unbinds==2;
  Challenge disconnected=new Challenge();
  disconnected.p.putInt(HfpDsp.KEY,1);
  MicSession.assistant(disconnected,true,()->true);
  MicSession.bluetooth(true);MicSession.sync(disconnected,()->true);MicSession.bluetooth(false);
  disconnected.connection.onServiceDisconnected(null);
  MicSession.assistant(disconnected,false,()->true);
  assert disconnected.binds==2 && disconnected.unbinds==2;
  assert disconnected.mode==6 && !HfpDsp.pending(disconnected);
  Challenge recovery=new Challenge();
  recovery.p.putInt(HfpDsp.KEY,1);
  MicSession.assistant(recovery,true,()->true);
  MicSession.bluetooth(true);MicSession.sync(recovery,()->true);
  ServiceConnection first=recovery.connection;
  first.onServiceDisconnected(null);
  recovery.mode=6;
  java.util.concurrent.CountDownLatch applied=new java.util.concurrent.CountDownLatch(1);
  recovery.afterMode=applied::countDown;
  first.onServiceConnected(null,recovery);
  assert applied.await(3,java.util.concurrent.TimeUnit.SECONDS);
  assert recovery.binds==1 && recovery.mode==4;
  java.util.concurrent.CountDownLatch rebound=new java.util.concurrent.CountDownLatch(1);
  recovery.duringBind=rebound::countDown;
  first.onBindingDied(null);
  assert rebound.await(3,java.util.concurrent.TimeUnit.SECONDS);
  MicSession.bluetooth(true);
  MicSession.assistant(recovery,false,()->true);
  assert recovery.binds==2 && recovery.unbinds==2 && recovery.mode==4;
  MicSession.bluetooth(false);
  MicSession.sync(recovery,()->true);
  assert recovery.mode==6 && !HfpDsp.pending(recovery);
  first.onServiceConnected(null,recovery);
  assert recovery.binds==3 && recovery.unbinds==3;
  Challenge g=new Challenge();
  for(int n=0;n<1000;n++){MicSession idle=MicSession.claim(g,()->{});idle.prepare(()->true);idle.close();}
  assert g.binds==0;
  System.out.println("OK DSP call and preference races, recovery, context cleanup, idle skip");
 }
}"""
}
with TemporaryDirectory() as work:
 for k,s in stubs.items():
  pkg,name=k.rsplit(".",1)
  (Path(work)/(name+'.java')).write_text('package '+pkg+';\n'+s)
 subprocess.run(['javac','-d',work,'HfpDsp.java','DspProfile.java','MicSession.java',*Path(work).glob('*.java')],check=True)
 subprocess.run(['java','-ea','-cp',work,'dev.univ.nyanplay.Challenge'],check=True)
