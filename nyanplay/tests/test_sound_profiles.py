"""Run production preference, activation and startup decisions with no Android or vehicle I/O."""
import subprocess,tempfile
from pathlib import Path
src=Path('BluetoothEqService.java').read_text()
methods=src[src.index('    private static final String ENABLED'):src.index('    // The playback debouncer')]
boot=src[src.index('    private boolean inRace()'):src.index('    static ProEq effective(')].replace('android.provider.Settings.System.getString(getContentResolver(),MODE)','track')
assert 'restoreProfile(WAKE);' in src[src.index('private final BroadcastReceiver wake='):src.index('private final BroadcastReceiver receiver=')]
assert 'ProfileDsp.' not in src[src.index('private void check(int token'):src.index('private void releaseNow')]
assert 'BluetoothEqService.sync(app,' in Path('BootReceiver.java').read_text()
test="""
package dev.univ.nyanplay;
import java.util.*;
import dev.univ.nyanplay.BtSession.Status;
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
class Intent {Intent(Context c,Class<?> type){} Intent setAction(String reason){return this;}}
class AudioHistory {
 static AudioHistory begin(Context c,String reason,boolean startup,String name){
   assert startup==("Загрузка ГУ".equals(reason)||"Пробуждение ГУ".equals(reason));
   return new AudioHistory();
 }
 static AudioHistory stock(Context c,String r,boolean start,String n){return begin(c,r,start,n);}
 boolean bound;
 boolean needsCheck(){return !bound;}
 void dsp(String result){}
}
class ProfileDsp {
 static AudioHistory journal;
 static void schedule(Context c,int mode,AudioHistory entry){journal=entry;schedule(c,mode);}
 static boolean backup;
 static int dsp,calls;
 static boolean busy(){return false;}
 static void follow(AudioHistory entry){}
 static boolean confirmed(){return true;}
 static boolean hasBackup(Context c){return backup;}
 static int manual(Context c){return 0;}
 static void cancel(){dsp=-1;}
 static void schedule(Context c,int mode){dsp=mode;calls++;}
}
class BluetoothEqService extends Context {
 static class Binding {
  volatile boolean quiet;
  int edits;
  boolean duck(int percent){boolean enabled=percent>0;if(quiet!=enabled){quiet=enabled;edits++;}return true;}
 }
 static BluetoothEqService activeMusic(){return instance!=null && instance.boundToken==instance.generation?instance:null;}
 boolean current(int t){return instance==this && generation==t;}
 final Handler main=new Handler(),worker=new Handler();
 int liveUpdates;
 void check(int t,boolean retry){assert current(t);liveUpdates++;requests++;}
 static class Handler {void postDelayed(Runnable r,int delay){r.run();} void post(Runnable action){action.run();} }
 final Handler results=new Handler();
 final Binding binding=new Binding();
 Boolean supported; String track="no";
 int requests,boundToken,generation,monitorToken;
 void request(int ms){requests++;}
"""+methods+boot+"""
 public static void main(String[] args){
  BluetoothEqService c=new BluetoothEqService();
  assert enabled(c) && saved(c)==ProEq.Profile.PURR.eq;
  sync(c,true);assert c.starts==1;
  instance=c;c.restoreProfile(BOOT);
  synchronized(c.binding){
   voiceDuck(75);voiceDuck(0);
   assert !c.binding.quiet;
  }
  java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(3,java.util.concurrent.TimeUnit.SECONDS);
  assert !c.binding.quiet && c.binding.edits==0;
  voiceDuck(75);
  java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(3,java.util.concurrent.TimeUnit.SECONDS);
  assert c.binding.quiet;
  voiceDuck(0);
  java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(3,java.util.concurrent.TimeUnit.SECONDS);
  assert !c.binding.quiet && c.binding.edits==2 && c.prefs.writes==0;
  assert ProfileDsp.calls==0 && c.requests==1;
  AudioHistory boot=c.attempt;
  c.coordinate(boot,true);
  assert managesBands() && ProfileDsp.dsp==2 && ProfileDsp.journal==boot;
  boot.bound=true;
  c.coordinate(boot,false);
  assert !managesBands() && ProfileDsp.dsp==0 && ProfileDsp.journal==null;
  c.coordinate(boot,true);assert ProfileDsp.dsp==2 && ProfileDsp.journal==null;
  for(int i=0;i<1000;i++)sync(c,false);
  assert c.starts==1 && c.requests==1 && c.prefs.writes==0;
  ProEq own=new ProEq(ProEq.Mode.SURGE,0,1,2,3,4,5,6,7,8,9);
  int[] events={0};
  Runnable listener=()->events[0]++;
  observe(listener,true);
  apply(c,own);assert c.prefs.writes==1 && saved(c).sameChoice(own);
  BluetoothEqService restarted=new BluetoothEqService();
  restarted.prefs.map.putAll(c.prefs.map);
  assert pending() && label(c).startsWith("Применяем") && events[0]==1;
  publish("ok",Status.READY);
  publish("ok",Status.READY);
  assert confirmed(c) && events[0]==2;
  c.boundToken++;
  for(int n=0;n<1000;n++)publish("ok",Status.READY);
  assert events[0]==3;
  c.boundToken--;
  observe(listener,false);
  publish("idle",Status.IDLE);
  assert idle() && !confirmed(c) && events[0]==3;
  ProfileDsp.backup=true;
  int beforeWake=ProfileDsp.calls;
  c.restoreProfile(WAKE);assert ProfileDsp.calls==beforeWake;
  c.coordinate(c.attempt,true);assert ProfileDsp.dsp==4 && ProfileDsp.calls==beforeWake+1;
  c.restoreProfile(WAKE);c.coordinate(c.attempt,false);assert ProfileDsp.dsp==0;
  ProfileDsp.backup=false;
  apply(c,ProEq.Profile.CONCERT.eq);
  c.restoreProfile(WAKE);c.coordinate(c.attempt,true);assert ProfileDsp.dsp==3 && custom(c).sameChoice(own);
  assert ProEq.Profile.GALLOP.label.equals("Драйв");
  c.prefs.edit().putString(RACE,"CUSTOM").apply();
  c.modeRegistered=true;chooseRace(c,"GALLOP",null);
  assert raceCustom(c).sameChoice(own);
  c.prefs.map.remove(RACE_CUSTOM); // Recreate the legacy state for the normal-edit path below.
  int writes=c.prefs.writes,requests=c.requests;
  int updates=c.liveUpdates;
  c.track="yes";c.raceChanged();assert c.liveUpdates==updates+1;
  c.coordinate(boot,true);assert ProfileDsp.dsp==3;
  c.coordinate(c.attempt,true);
  assert c.target==ProEq.Profile.GALLOP.eq && c.racing && delayedByRace() && ProfileDsp.dsp==4;
  for(int i=0;i<1000;i++)c.raceChanged();
  assert c.requests==requests+1 && c.prefs.writes==writes;
  assert saved(c)==ProEq.Profile.CONCERT.eq && custom(c).sameChoice(own);
  c.restoreProfile(WAKE);c.coordinate(c.attempt,true);assert c.target==ProEq.Profile.GALLOP.eq;
  publish("active",Status.READY);
  int startsBefore=c.starts;
  apply(c,ProEq.Profile.EVENING.eq);
  apply(c,ProEq.Profile.CONCERT.eq);
  assert c.starts==startsBefore && confirmed(c);
  c.generation++;
  apply(c,ProEq.Profile.CONCERT.eq);
  assert c.starts==startsBefore+1;
  c.boundToken=c.generation;
  // Old installations shared CUSTOM. Freeze the old curve on the first normal edit.
  c.prefs.edit().putString(RACE,"CUSTOM").apply();
  c.raceChanged();
  assert c.target.sameChoice(own) && delayedByRace();
  publish("active",Status.READY);
  ProEq replacement=new ProEq(ProEq.Mode.STEREO,0,2,2,2,2,2,2,2,2,2);
  apply(c,replacement);
  assert c.target.sameChoice(own) && custom(c).sameChoice(replacement);
  assert raceCustom(c).sameChoice(own);
  c.restoreProfile(WAKE);
  assert c.target.sameChoice(own);
  chooseRace(c,"CUSTOM",replacement);
  assert c.target.sameChoice(replacement) && delayedByRace();
  int stable=c.prefs.writes;
  for(int n=0;n<1000;n++)chooseRace(c,"CUSTOM",replacement);
  assert stable==c.prefs.writes;
  apply(c,ProEq.Profile.CONCERT.eq,own);
  c.restoreProfile(WAKE);
  assert c.target.sameChoice(replacement) && custom(c).sameChoice(own);
  c.track="no";c.raceChanged();c.coordinate(c.attempt,true);
  assert !c.racing && c.target==ProEq.Profile.CONCERT.eq && ProfileDsp.dsp==3;
  c.track="yes";c.raceChanged();chooseRace(c,"",null);
  assert c.target==ProEq.Profile.CONCERT.eq && !c.racing;
  chooseRace(c,"unknown",null);assert !c.racing;
  c.wifi=true;sync(c,false);assert ProfileDsp.dsp==0;
  c.restoreProfile(WAKE);c.coordinate(c.attempt,true);assert ProfileDsp.dsp==0 && saved(c)==ProEq.Profile.CONCERT.eq;
  int dspCalls=ProfileDsp.calls;
  apply(c,own);apply(c,ProEq.Profile.CONCERT.eq);
  assert ProfileDsp.calls==dspCalls;
  c.wifi=false;assert instance==null;sync(c,false);instance=c;c.restoreProfile(WAKE);c.coordinate(c.attempt,true);assert ProfileDsp.dsp==3;
  disable(c);assert !enabled(c);
  int starts=c.starts;sync(c,true);c.restoreProfile(WAKE);
  assert c.starts==starts && ProfileDsp.dsp==0;
  instance=c;c.prefs.map.clear();c.prefs.edit().putBoolean(ENABLED,false).apply();
  assert !enabled(c) && saved(c)==null;
  c.prefs.edit().putBoolean(ENABLED,true).putString(CURVE,own.encode()).apply();
  c.restoreProfile(WAKE);c.coordinate(c.attempt,true);assert saved(c).mode==null && ProfileDsp.dsp==0;
  chooseRace(c,"GALLOP",null);c.coordinate(c.attempt,true);assert c.racing && ProfileDsp.dsp==4;
  c.track="no";c.raceChanged();c.coordinate(c.attempt,true);assert c.target.mode==null && ProfileDsp.dsp==0;
  apply(c,ProEq.Profile.PURR.eq);assert custom(c).same(own);
  c.prefs.edit().putString(CURVE,"invalid").apply();
  starts=c.starts;sync(c,true);assert saved(c)==null && c.starts==starts;
  instance=restarted;restarted.restoreProfile(BOOT);
  assert restarted.target.sameChoice(own) && custom(restarted).sameChoice(own);
  assert restarted.requests==1 && restarted.prefs.writes==0;
  instance=c;
  System.out.println("OK profile lifecycle: default, custom slot, BT/Wi-Fi, boot, disabled, migration, corruption");
 }
}
"""
with tempfile.TemporaryDirectory() as work:
    stub=Path(work,"BluetoothEqService.java")
    stub.write_text(test)
    subprocess.run(["javac","-d",work,"ProEq.java","BtSession.java",stub],check=True)
    subprocess.run(["java","-ea","-cp",work,"dev.univ.nyanplay.BluetoothEqService"],check=True)
