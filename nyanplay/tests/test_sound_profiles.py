"""Run production preference, activation and startup decisions with no Android or vehicle I/O."""
import subprocess,tempfile
from pathlib import Path
src=Path('BluetoothEqService.java').read_text()
methods=src[src.index('    private static final String ENABLED'):src.index('    private final ProBinding binding')]
boot=src[src.index('    private void restoreProfile()'):src.index('    private void request(int delay)')]
assert 'restoreProfile();' in src[src.index('private final BroadcastReceiver wake='):src.index('private final BroadcastReceiver receiver=')]
assert 'ProfileDsp.' not in src[src.index('private void check(int token'):src.index('private void releaseNow')]
assert 'BluetoothEqService.sync(app,' in Path('BootReceiver.java').read_text()
test="""
package dev.univ.nyanplay;
import java.util.*;
class SharedPreferences {
 Map<String,Object> map=new HashMap<>();
 int writes;
 boolean contains(String k){return map.containsKey(k);}
 boolean getBoolean(String k,boolean v){return (Boolean) map.getOrDefault(k,v);}
 String getString(String k,String v){return (String) map.getOrDefault(k,v);}
 Editor edit(){return new Editor();}
 class Editor {
  Map<String,Object> edits=new HashMap<>();
  Editor putString(String k,String v){edits.put(k,v);return this;}
  Editor putBoolean(String k,boolean v){edits.put(k,v);return this;}
  void apply(){writes++;map.putAll(edits);}
 }
}
class Context {
 SharedPreferences prefs=new SharedPreferences();
 boolean wifi;
 SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
 int starts;
 void startForegroundService(Intent i){starts++;}
 void stopService(Intent i){}
}
class PlaySettings {
 static final String PREFERENCES="test",WIFI_AUDIO="wifi";
 static String audioRoute(Context c){return c.wifi?"wifi":"hybrid";}
}
class Intent {Intent(Context c,Class<?> type){}}
class ProfileDsp {
 static final String KEEP_STOCK="stock";
 static int dsp;
 static void cancel(){dsp=-1;}
 static void schedule(Context c,int mode){dsp=mode;}
}
class BluetoothEqService extends Context {
 Boolean supported;
 int requests;
 void request(int ms){requests++;}
"""+methods+boot+"""
 public static void main(String[] args){
  BluetoothEqService c=new BluetoothEqService();
  assert enabled(c) && saved(c)==ProEq.Profile.PURR.eq;
  sync(c,true);assert c.starts==1;
  instance=c;c.restoreProfile();
  assert ProfileDsp.dsp==2 && c.requests==1;
  for(int i=0;i<1000;i++)sync(c,false);
  assert c.starts==1 && c.requests==1 && c.prefs.writes==0;
  ProEq own=new ProEq(ProEq.Mode.SURGE,0,1,2,3,4,5,6,7,8,9);
  apply(c,own);assert c.prefs.writes==1 && saved(c).sameChoice(own);
  c.restoreProfile();assert ProfileDsp.dsp==4;
  apply(c,ProEq.Profile.CONCERT.eq);
  c.restoreProfile();assert ProfileDsp.dsp==3 && custom(c).sameChoice(own);
  c.wifi=true;sync(c,false);assert ProfileDsp.dsp==0;
  c.restoreProfile();assert ProfileDsp.dsp==0 && saved(c)==ProEq.Profile.CONCERT.eq;
  c.wifi=false;assert instance==null;sync(c,false);instance=c;c.restoreProfile();assert ProfileDsp.dsp==3;
  disable(c,true);assert !enabled(c) && c.prefs.getBoolean(ProfileDsp.KEEP_STOCK,false);
  int starts=c.starts;sync(c,true);c.restoreProfile();
  assert c.starts==starts && ProfileDsp.dsp==0;
  instance=c;c.prefs.map.clear();c.prefs.edit().putBoolean(ENABLED,false).apply();
  assert !enabled(c) && saved(c)==null;
  c.prefs.edit().putBoolean(ENABLED,true).putString(CURVE,own.encode()).apply();
  c.restoreProfile();assert saved(c).mode==null && ProfileDsp.dsp==0;
  apply(c,ProEq.Profile.PURR.eq);assert custom(c).same(own);
  c.prefs.edit().putString(CURVE,"invalid").apply();
  starts=c.starts;sync(c,true);assert saved(c)==null && c.starts==starts;
  System.out.println("OK profile lifecycle: default, custom slot, BT/Wi-Fi, boot, disabled, migration, corruption");
 }
}
"""
with tempfile.TemporaryDirectory() as work:
    stub=Path(work,"BluetoothEqService.java")
    stub.write_text(test)
    subprocess.run(["javac","-d",work,"ProEq.java",stub],check=True)
    subprocess.run(["java","-ea","-cp",work,"dev.univ.nyanplay.BluetoothEqService"],check=True)
