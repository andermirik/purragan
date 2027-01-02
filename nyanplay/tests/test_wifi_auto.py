"""Run the production auto controller and Wi-Fi controller with virtual time/radio."""
import runpy
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

root=Path(__file__).resolve().parents[1]
src=runpy.run_path(str(root/'tests/test_wifi_trial.py'))['src'].copy()
src['android.os.Looper']='public class Looper {public static Looper getMainLooper(){return new Looper();}}'
src['android.os.Handler']='''public class Handler {
 static class Task {Runnable work;long due;Task(Runnable r,long d){work=r;due=d;}}
 static java.util.List<Task> tasks=new java.util.ArrayList<>();
 public Handler(Looper l){}
 public boolean post(Runnable r){return postDelayed(r,0);}
 public boolean postDelayed(Runnable r,long delay){tasks.add(new Task(r,SystemClock.elapsedRealtime()+delay));return true;}
 public void removeCallbacks(Runnable r){tasks.removeIf(t->t.work==r);}
 public static boolean next(){
  if(tasks.isEmpty())return false;
  tasks.sort((a,b)->Long.compare(a.due,b.due));Task t=tasks.remove(0);
  SystemClock.now=Math.max(SystemClock.now,t.due);t.work.run();return true;
 }
}'''
src['android.os.SystemClock']='''public class SystemClock {
 public static long now;public static Runnable duringSleep;
 public static long elapsedRealtime(){return now;}
 public static long elapsedRealtimeNanos(){return now*1000000;}
 public static void sleep(int n){now+=n;if(duringSleep!=null){Runnable r=duringSleep;duringSleep=null;r.run();}}
}'''
src['dev.univ.nyanplay.AutoTest']='''
import android.content.Context;
import android.net.wifi.*;
import android.os.*;
class LocalWifiService {
 static boolean busy;static java.util.ArrayDeque<Runnable> jobs=new java.util.ArrayDeque<>();
 static boolean isBusy(){return busy;}
 static boolean trial(Runnable r){if(busy)return false;busy=true;jobs.add(r);return true;}
 static boolean next(){if(jobs.isEmpty())return false;try{jobs.remove().run();}finally{busy=false;}return true;}
}
public class AutoTest {
 static void settle(){int n=0;while(LocalWifiService.next() || Handler.next())assert ++n<50:"unexpected retries";}
 static Context phone(){
  Context c=new Context();c.wifi.target.allowedKeyManagement.set(1);
  c.prefs.putBoolean(WifiTrial.FLAG,true).putBoolean(WifiAuto.FLAG,true).commit();
  assert new WifiTrial(c).remember(c.wifi.target);return c;
 }
 static void reset(){DeviceShell.supported=true;DeviceShell.drop=false;DeviceShell.lose=false;DeviceShell.delayEnable=false;DeviceShell.rejectStop=false;MainActivity.ap=true;}
 public static void main(String[] args){
  reset();Context c=phone();c.prefs.putBoolean(WifiAuto.FLAG,false).commit();
  int reads=c.wifi.reads;
  WifiAuto a=new WifiAuto(c);a.session(true);settle();assert c.wifi.requests==0 && c.wifi.reads==reads:"disabled auto read Wi-Fi profiles";
  c.prefs.putBoolean(WifiAuto.FLAG,true).commit();settle();assert c.wifi.requests==1;
  a.session(true);settle();assert c.wifi.requests==1:"duplicate session";
  a.session(false);settle();assert c.wifi.state==1;
  a.session(true);settle();assert c.wifi.requests==2;
  WifiAuto.stop(c);settle();assert c.wifi.state==1;
  a.session(true);settle();assert c.wifi.requests==2:"stop must suppress current session";
  a.session(false);a.session(true);settle();assert c.wifi.requests==3;
  c.prefs.putBoolean(WifiTrial.FLAG,false).commit();settle();assert c.wifi.state==1;
  a.close();settle();assert c.prefs.listeners.isEmpty();

  c=phone();a=new WifiAuto(c);a.session(true);assert Handler.next();
  a.session(false);settle();assert c.wifi.requests==0:"disconnect before worker";a.close();settle();

  c=phone();a=new WifiAuto(c);a.session(true);
  LocalWifiService.busy=true;assert Handler.next();assert c.wifi.requests==0;
  LocalWifiService.busy=false;settle();assert c.wifi.requests==1;a.close();settle();

  c=phone();a=new WifiAuto(c);a.session(true);Context during=c;
  SystemClock.duringSleep=()->during.prefs.putBoolean(WifiAuto.FLAG,false).commit();
  settle();assert c.wifi.requests==1 && c.wifi.state==1:"flag off during DHCP must roll back";a.close();settle();

  c=phone();a=new WifiAuto(c);a.session(true);Context stop=c;
  SystemClock.duringSleep=()->WifiAuto.stop(stop);
  settle();assert c.wifi.requests==1 && c.wifi.state==1;
  a.session(true);settle();assert c.wifi.requests==1;a.close();settle();

  c=phone();a=new WifiAuto(c);a.session(true);WifiAuto reconnect=a;
  SystemClock.duringSleep=()->{reconnect.session(false);reconnect.session(true);};
  settle();assert c.wifi.requests==2 && c.wifi.state==3:"new session after old rollback";a.close();settle();

  c=phone();c.wifi.target.networkId=43;a=new WifiAuto(c);a.session(true);settle();
  assert c.wifi.requests==0 && WifiAuto.message().contains("Выберите");a.close();settle();

  c=phone();a=new WifiAuto(c);DeviceShell.supported=false;a.session(true);settle();
  assert c.wifi.requests==0;a.session(true);settle();assert c.wifi.requests==0;a.close();settle();reset();

  c=phone();a=new WifiAuto(c);a.session(true);settle();
  WifiTrial other=new WifiTrial(c);other.stop("");other.connect(c.wifi.target);
  a.close();settle();assert c.wifi.state==3:"old controller cannot stop new owner";other.stop("");

  c=phone();a=new WifiAuto(c);a.session(true);settle();
  DeviceShell.stopFailures=1;a.close();settle();
  assert c.wifi.state==3 && c.prefs.contains("trial_owner"):"failed cleanup lost ownership";
  a=new WifiAuto(c);a.session(true);settle();
  assert c.wifi.requests==2 && c.wifi.state==3:"recreated controller did not recover and reconnect";
  a.close();settle();assert c.wifi.state==1 && !c.prefs.contains("trial_owner");

  c=phone();a=new WifiAuto(c);a.session(true);settle();
  WifiAuto duringCleanup=a;DeviceShell.stopFailures=1;
  DeviceShell.duringStop=()->duringCleanup.session(true);
  a.session(false);settle();assert c.wifi.requests==2 && c.wifi.state==3:"new session retry lost during failed cleanup";
  a.close();settle();assert c.wifi.state==1;

  c=phone();c.prefs.putBoolean(WifiAuto.FLAG,false).commit();a=new WifiAuto(c);
  other=new WifiTrial(c);other.connect(c.wifi.target);assert c.wifi.state==3;
  c.prefs.putBoolean(WifiTrial.FLAG,false).commit();settle();
  assert c.wifi.state==1 && !c.prefs.contains("trial_owner"):"master flag left manual connection active";
  a.close();settle();
  c=phone();a=new WifiAuto(c);a.session(true);settle();WifiAuto.stop(c);settle();
  int stoppedRequests=c.wifi.requests;
  c.prefs.putString(WifiTrial.TARGET_SSID,c.wifi.target.SSID).commit();settle();
  c.prefs.putBoolean(WifiAuto.FLAG,false).commit();settle();
  c.prefs.putBoolean(WifiAuto.FLAG,true).commit();settle();
  assert c.wifi.requests==stoppedRequests:"profile/flag edit restarted stopped session";
  a.session(false);a.session(true);settle();assert c.wifi.requests==stoppedRequests+1;
  a.close();settle();

  c=phone();c.prefs.putBoolean(WifiAuto.FLAG,false).commit();
  c.prefs.putInt("trial_boot",android.provider.Settings.Global.boot).putInt("trial_id",42).commit();
  c.wifi.state=3;c.wifi.info.id=42;c.wifi.info.ip=1;
  a=new WifiAuto(c);WifiAuto.stop(c);settle();
  assert c.wifi.state==1 && !new WifiTrial(c).owned():"same-boot upgrade legacy trial stuck";
  a.close();settle();

  c=phone();a=new WifiAuto(c);a.session(true);Context late=c;
  DeviceShell.delayEnable=true;SystemClock.duringSleep=()->WifiAuto.stop(late);
  settle();c.wifi.finishPendingEnable();
  assert c.wifi.state==1 && !new WifiTrial(c).owned():"late enable survived cancel before ENABLING";
  a.close();settle();reset();

  c=phone();a=new WifiAuto(c);a.session(true);settle();
  DeviceShell.rejectStop=true;WifiAuto.stop(c);settle();
  assert new WifiTrial(c).owned():"unaccepted stop lost ownership";
  DeviceShell.rejectStop=false;WifiAuto.stop(c);settle();assert !new WifiTrial(c).owned();
  a.close();settle();
  System.out.println("OK auto Wi-Fi: flags, exact profile, once per session, busy, cancellation, reconnect and ownership");
 }
}'''

with TemporaryDirectory() as tmp:
    files=[]
    for name,body in src.items():
        package,cls=name.rsplit('.',1)
        file=Path(tmp)/(cls+'.java')
        file.write_text('package '+package+';\n'+body)
        files.append(file)
    subprocess.run(['javac','--release','8','-d',tmp,root/'WifiTrial.java',root/'WifiAuto.java',*files],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'dev.univ.nyanplay.AutoTest'],check=True)
