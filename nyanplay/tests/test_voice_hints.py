"""Run production scheduling without a projection, voice service or Android shell."""
from pathlib import Path
import tempfile, subprocess

stubs={
'android/content/pm/PackageManager':'''public class PackageManager {
 public static final int MATCH_DISABLED_COMPONENTS=1;
 public static class NameNotFoundException extends Exception {}
 public boolean missing;
 public Object getApplicationInfo(String pkg,int mask)throws NameNotFoundException{
  assert pkg.equals("stock") && mask==1;
  if(missing)throw new NameNotFoundException();
  return this;
 }
}''',
'android/content/Context':'''public class Context {
 public final android.content.pm.PackageManager pm=new android.content.pm.PackageManager();
 public android.content.pm.PackageManager getPackageManager(){return pm;}
 public Context getApplicationContext(){return this;}
}''',
'android/os/Looper':'''public class Looper {public static Looper getMainLooper(){return null;}}''',
'android/os/Handler':'''public class Handler {
 public static Runnable next;public static long delay;
 public Handler(Looper l){}
 public void postDelayed(Runnable job,long ms){assert next==null;next=job;delay=ms;}
 public void removeCallbacks(Runnable job){assert job==next;next=null;}
 public static void tick(){Runnable job=next;next=null;job.run();}
}''',
'android/util/Log':'''public class Log {
 public static void i(String tag,String msg){dev.univ.nyanplay.GuideTest.done.release();}
 public static void w(String tag,String msg){throw new AssertionError();}
}''',
'dev/univ/nyanplay/GuideTest':'''import android.os.Handler;
import android.content.Context;
import java.util.concurrent.*;
class VoiceStock {static final String PACKAGE="stock";}
class SuperRaceService {
 static int loads;static String assets(Context c){loads++;return "local";}
 static String launcher(String dir){return dir;}
}
class DeviceShell {
 static String response; static int calls;
 static CountDownLatch wait;
 static String run(Context c,String command,String header,int timeout,java.util.function.BooleanSupplier valid)throws Exception{
  assert command.equals("local hint") && valid.getAsBoolean();
  calls++;if(wait!=null)wait.await();
  return response;
 }
}
public class GuideTest {
 public static final Semaphore done=new Semaphore(0);
 static void settle()throws Exception{
  assert done.tryAcquire(3,TimeUnit.SECONDS);
  synchronized(VoiceHints.class){} // include completion of the retry decision
 }
 public static void main(String[] args)throws Exception{
  Context app=new Context();
  app.pm.missing=true;VoiceHints.attach(app);settle();
  assert SuperRaceService.loads==0 && DeviceShell.calls==0 && Handler.next==null;
  app.pm.missing=false;
  DeviceShell.response="WAIT_TARGET";
  VoiceHints.attach(app);settle();
  for(int n=0;n<5;n++){
   assert Handler.delay==(1000L<<n);
   Handler.tick();settle();
  }
  assert DeviceShell.calls==6 && Handler.next==null;
  DeviceShell.response="ROOT_UNAVAILABLE";VoiceHints.attach(app);settle();
  Runnable stale=Handler.next;assert stale!=null;
  DeviceShell.response="READY_ENABLED";VoiceHints.attach(app);settle();
  stale.run();assert Handler.next==null && DeviceShell.calls==8;
  DeviceShell.wait=new CountDownLatch(1);
  VoiceHints.attach(app);
  for(int i=0;i<1000;i++)VoiceHints.attach(app);
  VoiceHints.restored(app);VoiceHints.restored(app);
  DeviceShell.wait.countDown();settle();settle();
  assert DeviceShell.calls==10 && Handler.next==null;
  for(String status:new String[]{"UNCERTAIN","WRONG_BUILD","UPDATE_REBOOT","READY_ENABLED"}){
   DeviceShell.response=status;VoiceHints.attach(app);settle();assert Handler.next==null;
  }
  assert DeviceShell.calls==14;
  System.out.println("OK stock guide without CarPlay: bounded boot retries, no duplicate work, restoration, incompatible version");
 }
}'''
}
with tempfile.TemporaryDirectory() as work:
    for key,body in stubs.items():
        f=Path(work,key+'.java')
        f.parent.mkdir(parents=True,exist_ok=True)
        f.write_text('package '+key.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    subprocess.run(['javac','-d',work,'VoiceHints.java',*Path(work).rglob('*.java')],check=True)
    subprocess.run(['java','-ea','-cp',work,'dev.univ.nyanplay.GuideTest'],check=True,timeout=12)
