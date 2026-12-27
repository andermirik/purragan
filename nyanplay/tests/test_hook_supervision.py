"""Run the production supervisor decision against independently verified launcher outcomes."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
s=(root/'SuperRaceService.java').read_text()
a=s.index('    private static boolean disablingDone(');b=s.index('\n    static void carAdapter',a)
released=s[a:b]
a=s.index('    private final Runnable check =');b=s.index('\n    private File assets()',a)
check=s[a:b]
fixture='''package dev.univ.nyanplay;
import java.io.File;
class Log {static void i(String a,String b){}}
class CarServiceAdapter {static boolean connected;static boolean transportConnected(){return connected;}}
class PlaySettings {static final String PREFERENCES="nyanplay";}
class SuperRaceService {
 boolean closed,launchUi,carAdapter,enabled,suppress,stopped;String previousCode,previousMusicCode,status;
 int executions;String raceResult="DISABLED",musicResult="DISABLED";final Worker worker=new Worker();final Prefs prefs=new Prefs();
 static boolean enabled(SuperRaceService s){return s.enabled;}static boolean suppressAutoplay(SuperRaceService s){return s.suppress;}
 Prefs getSharedPreferences(String name,int flags){return prefs;}
 File assets(){return new File("/fixture");}
 String execute(File f,String desired){executions++;previousMusicCode=musicResult;return raceResult;}
 String describe(String result){return result;}void stopSelf(){stopped=true;}
 static class Worker {int posts;void postDelayed(Runnable r,int ms){assert ms==10000;posts++;}}
 static class Prefs {boolean pending=true;boolean getBoolean(String k,boolean fallback){assert k.equals("hook_requested");return pending;}Prefs edit(){return this;}Prefs putBoolean(String k,boolean v){assert k.equals("hook_requested");pending=v;return this;}void apply(){}}
 void run(){check.run();}
'''+released+check+'''}
public class SupervisorTest {
 public static void main(String[] args){
  for(String result:new String[]{"DISABLED","READY_DISABLED","WAIT_TARGET","WRONG_BUILD","UPDATE_REBOOT"}){
   SuperRaceService s=new SuperRaceService();s.musicResult=result;s.run();
   assert s.stopped&&!s.prefs.pending&&s.worker.posts==0:result;
  }
  for(String result:new String[]{"LOCKED","ROOT_REQUIRED","BAD_STATE","TIMEOUT","UNCERTAIN"}){
   SuperRaceService s=new SuperRaceService();s.musicResult=result;s.run();
   assert !s.stopped&&s.prefs.pending&&s.worker.posts==1:result;
  }
  SuperRaceService guard=new SuperRaceService();guard.suppress=true;guard.musicResult="READY_ENABLED";guard.run();
  assert !guard.stopped&&guard.worker.posts==1&&guard.prefs.pending:"guard depended on Super Race toggle";
  SuperRaceService adapter=new SuperRaceService();adapter.carAdapter=true;adapter.run();
  assert !adapter.stopped&&adapter.worker.posts==1:"adapter depended on race toggle";
  CarServiceAdapter.connected=true;adapter.prefs.pending=false;
  for(int i=0;i<100;i++)adapter.run();
  assert adapter.executions==1:"healthy adapter launched root reconciliation";
  CarServiceAdapter.connected=false;adapter.run();
  assert adapter.executions==2:"connection loss did not resume setup";
  SuperRaceService race=new SuperRaceService();race.enabled=true;race.raceResult="READY_ENABLED";race.run();
  assert !race.stopped&&race.worker.posts==1;
  System.out.println("OK production supervisor: independent toggles, disable confirmed for absent/incompatible target, uncertain cleanup retained");
 }
}'''
# The production runnable refers to Log, not an Android service API.
with TemporaryDirectory() as d:
 p=Path(d)/'SupervisorTest.java';p.write_text(fixture)
 java=Path('/opt/homebrew/opt/openjdk/bin')
 subprocess.run([java/'javac','-d',d,p],check=True)
 subprocess.run([java/'java','-ea','-cp',d,'dev.univ.nyanplay.SupervisorTest'],check=True)
