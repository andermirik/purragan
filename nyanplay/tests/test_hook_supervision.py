"""Run the production supervisor decision against independently verified launcher outcomes."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
s=(root/'SuperRaceService.java').read_text()
a=s.index('    private static boolean disablingDone(');b=s.index('\n    static void launchUi',a)
released=s[a:b]
a=s.index('    private void scheduleNow()');b=s.index('\n    private static final Object assetLock=',a)
check=s[a:b]
fixture='''package dev.univ.nyanplay;
import java.io.File;
class Log {static void i(String a,String b){} static void w(String a,String b){}}
class Context {
 final SuperRaceService.Prefs prefs=new SuperRaceService.Prefs();
 SuperRaceService.Prefs getSharedPreferences(String name,int flags){return prefs;}
 int starts;
 void startForegroundService(Intent i){starts++;}
}
class Intent {Intent(Context c,Class<?> s){}}
class CarServiceAdapter {static void transportStatus(String code){}static boolean connected;static boolean transportConnected(){return connected;}}
class PlaySettings {static final String PREFERENCES="nyanplay";}
class SuperRaceService extends Context {
 static boolean carAdapter,running; boolean closed,launchUi,enabled,stopped,closeDuringExecution;String previousCode,status;
 int executions;String raceResult="DISABLED";final Worker worker=new Worker();
 static boolean enabled(SuperRaceService s){return s.enabled;}

 static File assets(Context app){return new File("/fixture");}
 String execute(File f,String desired){executions++;if(closeDuringExecution){closeDuringExecution=false;carAdapter(this,false,true);}return raceResult;}
 String describe(String result){return result;}void stopSelf(){stopped=true;}
 static class Worker {int posts;java.util.List<Runnable> queue=new java.util.ArrayList<>();
 void post(Runnable r){queue.add(r);}
 void removeCallbacks(Runnable r){queue.remove(r);}
 void drain(){while(!queue.isEmpty())queue.remove(0).run();}
 void postDelayed(Runnable r,int ms){assert ms==10000;posts++;}}
 static class Prefs {boolean pending=true;boolean getBoolean(String k,boolean fallback){assert k.equals("hook_requested");return pending;}Prefs edit(){return this;}Prefs putBoolean(String k,boolean v){assert k.equals("hook_requested");pending=v;return this;}void apply(){}}
 void run(){check.run();} void start(){scheduleNow();}
'''+released+check+'''}
public class SupervisorTest {
 public static void main(String[] args){
  for(String result:new String[]{"DISABLED","READY_DISABLED","WAIT_TARGET","WRONG_BUILD","UPDATE_REBOOT"}){
   SuperRaceService s=new SuperRaceService();s.raceResult=result;s.run();
   assert s.stopped&&!s.prefs.pending&&s.worker.posts==0:result;
  }
  for(String result:new String[]{"LOCKED","ROOT_REQUIRED","BAD_STATE","TIMEOUT","UNCERTAIN"}){
   SuperRaceService s=new SuperRaceService();s.raceResult=result;s.run();
   assert !s.stopped&&s.prefs.pending&&s.worker.posts==1:result;
  }
  SuperRaceService adapter=new SuperRaceService();adapter.carAdapter=true;adapter.run();
  assert !adapter.stopped&&adapter.worker.posts==1:"adapter depended on race toggle";
  CarServiceAdapter.connected=true;adapter.prefs.pending=false;
  for(int i=0;i<100;i++)adapter.run();
  assert adapter.executions==1:"healthy adapter launched root reconciliation";
  CarServiceAdapter.connected=false;adapter.run();
  assert adapter.executions==2:"connection loss did not resume setup";
  for(String result:new String[]{"READY_DISABLED","DISABLED","WAIT_TARGET","COMPONENT_MISSING"}){
   SuperRaceService late=new SuperRaceService();
   late.carAdapter=true;late.prefs.pending=false;late.closeDuringExecution=true;late.raceResult=result;
   late.run();
   assert !late.stopped && late.prefs.pending && late.starts==1 && late.executions==1:result;
   late.start(); // queued Android start coalesces with the stale-result retry
   late.raceResult="DISABLED";late.worker.drain();
   assert late.stopped && !late.prefs.pending && late.executions==2 && late.worker.posts==0:result;
  }
  SuperRaceService race=new SuperRaceService();race.enabled=true;race.raceResult="READY_ENABLED";race.run();
  assert !race.stopped&&race.worker.posts==1;
  System.out.println("OK production supervisor: independent adapter, disable confirmed for absent/incompatible target, uncertain cleanup retained");
 }
}'''
# The production runnable refers to Log, not an Android service API.
with TemporaryDirectory() as d:
 p=Path(d)/'SupervisorTest.java';p.write_text(fixture)
 java=Path('/opt/homebrew/opt/openjdk/bin')
 subprocess.run([java/'javac','-d',d,p],check=True)
 subprocess.run([java/'java','-ea','-cp',d,'dev.univ.nyanplay.SupervisorTest'],check=True)
