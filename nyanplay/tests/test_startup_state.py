"""Exercise the production persisted IPO state across process and display lifetimes."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
source = (root / 'LocalWifiService.java').read_text()
methods = source[source.index('    private static final String PENDING='):source.index('    static boolean interactive(')]
stub = '''
import java.util.*;
class SystemClock {static long now;static long elapsedRealtime(){return now;}}
class Settings {static class Global {static int boot=1;static int getInt(Object c,String k,int d){return boot;}}}
class SharedPreferences {
 Map<String,Object> values=new HashMap<>();
 long getLong(String k,long d){return (Long)values.getOrDefault(k,d);}
 int getInt(String k,int d){return (Integer)values.getOrDefault(k,d);}
 Editor edit(){return new Editor();}
 class Editor {
  Editor putLong(String k,long v){values.put(k,v);return this;}
  Editor putInt(String k,int v){values.put(k,v);return this;}
  Editor remove(String k){values.remove(k);return this;}
  void apply(){}
 }
}
class Context {
 final SharedPreferences prefs=new SharedPreferences();
 SharedPreferences getSharedPreferences(String k,int m){return prefs;}
 Object getContentResolver(){return this;}
}
class StartupState {
 static String STORE="test";
'''+methods+'''
 public static void main(String[] args){
  Context disk=new Context();SystemClock.now=100;
  pending(disk,100);SystemClock.now+=120000;
  assert pending(disk)==100 : "Dark display must not expire startup";
  assert !pairedBoot(disk,true,false);
  assert pairedBoot(disk,false,true);
  assert pairedBoot(disk,false,true) : "A restarted process must retain completion";
  pending(disk,-1);assert pending(disk)==-1;
  assert pairedBoot(disk,false,true) : "Manual exit must preserve pair";
  clearBootPair(disk);assert !pairedBoot(disk,false,true);
  pairedBoot(disk,true,false);pending(disk,SystemClock.now);
  Settings.Global.boot++;
  assert pending(disk)==-1 && !pairedBoot(disk,false,true);
  pending(disk,100);SystemClock.now=99;assert pending(disk)==-1;
  System.out.println("OK persisted startup: dark display, process replacement, explicit cancel, shutdown and real boot");
 }
}
'''
with tempfile.TemporaryDirectory() as work:
    file = Path(work) / 'StartupState.java'
    file.write_text(stub)
    subprocess.run(['javac', '-d', work, str(file)], check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'StartupState'], check=True)
