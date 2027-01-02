"""Run real helper dispatch and its lock in separate JVMs after caller timeouts."""
import subprocess
import time
from pathlib import Path
from tempfile import TemporaryDirectory

root=Path(__file__).resolve().parents[1]
sources={
 'android.os.IBinder':'public interface IBinder {}',
 'android.os.SystemClock':'public class SystemClock {public static long elapsedRealtime(){return 0;}}',
 'android.os.ServiceManager':'public class ServiceManager {public static IBinder getService(String name){return null;}}',
 'android.net.wifi.WifiInfo':'public class WifiInfo {public int getNetworkId(){return 42;}}',
 'org.json.JSONObject':'''public class JSONObject {
 private final java.util.Map<String,Object> fields=new java.util.HashMap<>();
 public JSONObject put(String name,Object value){fields.put(name,value);return this;}
 public int getInt(String name){return (Integer)fields.get(name);}
 public String toString(){return fields.toString();}
 }''',
 'dev.univ.nyanplay.WifiHal':'''class WifiHal {
 static class Result {int chip,mode,ap,sta,p2p,nan;boolean ap0,pair,available,current;
 boolean ready(){return true;}}
 static Result inspect(){return new Result();}
 }''',
 'android.net.wifi.IWifiManager':'''public class IWifiManager {
 public static class Stub {public static IWifiManager asInterface(android.os.IBinder ignored){return new IWifiManager();}}
 public int getWifiApEnabledState(){return 13;}
 public int getWifiEnabledState(){return 1;}
 public boolean isScanAlwaysAvailable(){return true;}
 public WifiInfo getConnectionInfo(String ignored){return new WifiInfo();}
 public boolean setWifiEnabled(String ignored,boolean start)throws Exception {
  if(start && Boolean.getBoolean("blockStart")){
   java.nio.file.Files.createFile(java.nio.file.Path.of(System.getProperty("ready")));
   long limit=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
   while(!java.nio.file.Files.exists(java.nio.file.Path.of(System.getProperty("release")))){
    if(System.nanoTime()>limit)throw new IllegalStateException("test release timeout");
    Thread.sleep(5);
   }
  }
  java.nio.file.Files.writeString(java.nio.file.Path.of(System.getProperty("events")),
   (start?"start":"stop")+":"+System.getProperty("request")+"\\n",
   java.nio.file.StandardOpenOption.CREATE,java.nio.file.StandardOpenOption.APPEND);
  return true;
 }
 }''',
 'dev.univ.nyanplay.CommandWorker':'''public class CommandWorker {
 public static void main(String[] args)throws Exception {
  java.nio.file.Files.createFile(java.nio.file.Path.of(System.getProperty("entered")));
  try(WifiCommandLock order=new WifiCommandLock(new java.io.File(args[0]),
    java.util.UUID.fromString(args[1]),Long.parseLong(args[2]))){
   java.lang.reflect.Method method=WifiHalRunner.class.getDeclaredMethod("run",String[].class,WifiCommandLock.class);
   method.setAccessible(true);
   method.invoke(null,(Object)new String[]{args[3],args[4],"42",args[2]},order);
  }
 }
 }'''
}

with TemporaryDirectory() as tmp:
    folder=Path(tmp)
    files=[]
    for name,body in sources.items():
        package,cls=name.rsplit('.',1)
        path=folder/(cls+'.java')
        path.write_text('package '+package+';\n'+body)
        files.append(path)
    subprocess.run(['javac','-d',tmp,root/'WifiCommandLock.java',root/'WifiHalRunner.java',*files],check=True)
    events=folder/'events'
    record=folder/'order'
    ready=folder/'ready'
    release=folder/'release'
    boot='00000000-0000-0000-0000-000000000001'
    children=[]
    def spawn(sequence,action,*,block=False,expires=10000,kernel_boot=boot):
        entered=folder/f'entered-{len(children)}'
        command=['java','-cp',tmp,'-Devents='+str(events),'-Drequest='+str(sequence),
                 '-Dentered='+str(entered),'-Dready='+str(ready),'-Drelease='+str(release),
                 '-DblockStart='+str(block).lower(),'dev.univ.nyanplay.CommandWorker',
                 str(record),kernel_boot,str(sequence),action,str(expires)]
        child=subprocess.Popen(command,stdout=subprocess.PIPE,stderr=subprocess.PIPE,text=True)
        children.append(child)
        return child,entered
    def wait_file(path):
        deadline=time.monotonic()+10
        while not path.exists():
            assert time.monotonic()<deadline,'test helper did not reach expected phase'
            time.sleep(.005)
    def finish(child,success=True):
        out,err=child.communicate(timeout=15)
        assert (child.returncode==0)==success,(out,err)
    def history():return events.read_text().splitlines() if events.exists() else []
    try:
        # A caller has timed out while its helper is paused inside the dispatch.
        # A concurrent stop cannot overtake that surviving helper.
        first,_=spawn(1,'start',block=True)
        wait_file(ready)
        second,entered=spawn(1,'stop')
        wait_file(entered)
        assert history()==[]
        release.touch()
        finish(first);finish(second)
        assert history()==['start:1','stop:1']

        # Stop wins before an older helper has even acquired the lock.
        child,_=spawn(2,'stop');finish(child)
        before=history()
        child,_=spawn(2,'start');finish(child)
        assert history()==before,'cancelled late helper enabled Wi-Fi'

        # An old stop surviving a timeout cannot disable a newer same-SSID link.
        child,_=spawn(3,'start');finish(child)
        child,_=spawn(4,'start');finish(child)
        before=history()
        child,_=spawn(3,'stop');finish(child)
        child,_=spawn(3,'start');finish(child)
        assert history()==before,'older command changed newer Wi-Fi ownership'

        # Expired requests never dispatch, and a real new boot resets the fence.
        child,_=spawn(5,'start',expires=-1);finish(child)
        assert history()==before
        child,_=spawn(1,'start',kernel_boot='00000000-0000-0000-0000-000000000002');finish(child)
        assert history()[-1]=='start:1' and record.stat().st_size==32

        # A damaged record must fail before touching the radio.
        record.write_bytes(b'broken')
        before=history()
        child,_=spawn(6,'start');finish(child,success=False)
        assert history()==before
        print('OK Wi-Fi helper: cross-process late start/stop, cancellation fence, expiry, boot and fail-closed record')
    finally:
        for child in children:
            if child.poll() is None:child.kill();child.wait()
