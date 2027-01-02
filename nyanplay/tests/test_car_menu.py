"""Exercise real menu navigation and receiver host-UI dispatch without a vehicle."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
jar = root.parents[1] / 'carplay-test/build/android-9/android.jar'
java = Path('/opt/homebrew/opt/openjdk/bin')
source = (root.parent/'LIVI-main/android/app/src/main/java/dev/fio/livi/LiviActivity.java').read_text()
start = source.index('    private void openCarPlaySettings(String failure) {')
end = source.index('\n    private void updateHome()', start)
method = source[start:end].replace('private void openCarPlaySettings', 'public void openCarPlaySettings')
menu = (root/'CarMenu.java').read_text()
tiles = menu[menu.index('    private void buildTiles('):menu.index('    private void tile(')]
assert tiles.count('tile(tiles,')==2 and 'LaunchSession.AUTO' not in tiles and 'Switch' not in tiles
settings = (root/'PlaySettings.java').read_text()
vehicle = settings[settings.index('    private void vehicle()'):settings.index('    private static final int MIC_PERMISSION')]
toggles = settings[settings.index('    LinearLayout toggle('):settings.index('    interface Choice')]
files = {
'android/content/SharedPreferences.java': '''package android.content;
public interface SharedPreferences {
 boolean getBoolean(String key,boolean fallback);
 Editor edit();
 interface Editor {Editor putBoolean(String key,boolean value);void apply();}
}''',
'android/content/Context.java': '''package android.content;
public class Context {
 public static final int MODE_PRIVATE=0;
 public static class Store implements SharedPreferences,SharedPreferences.Editor {
  public java.util.Map<String,Boolean> values=new java.util.HashMap<>();
  public boolean getBoolean(String k,boolean fallback){return values.getOrDefault(k,fallback);}
  public Editor edit(){return this;}
  public Editor putBoolean(String k,boolean value){values.put(k,value);return this;}
  public void apply(){}
 }
 public static final Store sprint=new Store();
 public SharedPreferences getSharedPreferences(String name,int mode){assert name.equals("sprint") && mode==0;return sprint;}
}''',
'android/content/Intent.java': '''package android.content;
public class Intent {
 public static final int FLAG_ACTIVITY_SINGLE_TOP=0x20000000;
 public String target,action; public int flags; public java.util.Map<String,Object> values=new java.util.HashMap<>();
 public Intent(){} public Intent(Context c,Class<?> p){target=p.getName();}
 public Intent setAction(String s){action=s;return this;}
 public Intent setClassName(String p,String c){target=c;return this;}
 public Intent putExtras(Intent i){values.putAll(i.values);return this;}
 public Intent putExtra(String k,boolean v){values.put(k,v);return this;}
 public Intent putExtra(String k,int v){values.put(k,v);return this;}
 public Intent putExtra(String k,String v){values.put(k,v);return this;}
 public boolean getBooleanExtra(String k,boolean v){return (Boolean)values.getOrDefault(k,v);}
 public int getIntExtra(String k,int v){return (Integer)values.getOrDefault(k,v);}
 public String getStringExtra(String k){return (String)values.get(k);}
 public Intent addFlags(int f){flags|=f;return this;}
}''',
'android/content/ActivityNotFoundException.java': '''package android.content;
public class ActivityNotFoundException extends RuntimeException {}''',
'android/util/Log.java': 'package android.util; public class Log { public static int w(String t,String s){return 0;} }',
'android/app/Activity.java': '''package android.app;
public class Activity extends android.content.Context {
 public static int clients;
 public android.content.ServiceConnection connection;
 public boolean reject;
 protected void onStart(){}
 protected void onStop(){}
 public boolean bindService(android.content.Intent i,android.content.ServiceConnection c,int flags){
  assert i.target.equals("dev.univ.nyanplay.PhoneWindowService");
  assert "dev.univ.nyanplay.PHONE_WINDOWS".equals(i.action) && flags==1;
  assert connection==null;
  if(security)throw new SecurityException();
  if(reject)return false;
  connection=c;clients++;return true;
 }
 public void unbindService(android.content.ServiceConnection c){
  assert connection!=null && connection==c;connection=null;clients--;
 }
 public android.content.Intent incoming=new android.content.Intent();
 public java.util.List<android.content.Intent> attempts=new java.util.ArrayList<>();
 public boolean finished,destroyed,missingMenu,security,missingAll;
 public android.content.Intent getIntent(){return incoming;}
 public void startActivity(android.content.Intent i){attempts.add(i);
  if(security)throw new SecurityException();
  if(missingAll || (missingMenu && i.target.endsWith("CarMenu")))throw new android.content.ActivityNotFoundException();
 }
 public void finish(){finished=true;} public boolean isFinishing(){return finished;}
 public boolean isDestroyed(){return destroyed;} public void runOnUiThread(Runnable r){r.run();}
}''',
'android/widget/Toast.java': '''package android.widget;
public class Toast {public static int shown; public static final int LENGTH_SHORT=0;
 public static Toast makeText(android.content.Context c,CharSequence s,int n){return new Toast();}
 public void show(){shown++;}}
''',
'dev/fio/livi/HostUiTest.java': '''package dev.fio.livi;
import android.content.*;
public class HostUiTest extends android.app.Activity {
 public boolean resumed=true;
 String activeAudioRoute(){return "hybrid";}
''' + method + '''
 public static void verify(){
  for(String failure:new String[]{null,"wifi","bluetooth"}){
   HostUiTest host=new HostUiTest();
   host.incoming.putExtra("auto_wifi",false).putExtra("dock",3).putExtra("fps",60).putExtra("bt_on_open",true);
   host.openCarPlaySettings(failure);
   assert host.attempts.size()==1;
   Intent out=host.attempts.get(0);
   assert out.target.endsWith(failure==null?"CarMenu":"PlaySettings");
   assert out.getBooleanExtra("from_carplay",false);
   assert !out.getBooleanExtra("auto_wifi",true);
   assert out.getBooleanExtra("bt_on_open",false);
   assert out.getIntExtra("dock",0)==3 && out.getIntExtra("fps",0)==60;
   assert out.getStringExtra("audio_route").equals("hybrid");
   assert java.util.Objects.equals(out.getStringExtra("connection_failure"),failure);
  }
  HostUiTest old=new HostUiTest();old.missingMenu=true;old.openCarPlaySettings(null);
  assert old.attempts.size()==2;
  assert old.attempts.get(1).target.endsWith("PlaySettings");
  assert old.attempts.get(0).values.equals(old.attempts.get(1).values);
  assert old.attempts.get(0).flags==old.attempts.get(1).flags;
  HostUiTest denied=new HostUiTest();denied.security=true;denied.openCarPlaySettings(null);
  assert denied.attempts.size()==1; // No bypass of denied access.
  HostUiTest gone=new HostUiTest();gone.resumed=false;gone.openCarPlaySettings(null);
  assert gone.attempts.isEmpty();
  HostUiTest missing=new HostUiTest();missing.missingAll=true;missing.openCarPlaySettings("wifi");
  assert missing.attempts.size()==1; // Connection error never falls back into the menu.
 }
}''',
'dev/univ/nyanplay/VehicleUi.java': '''package dev.univ.nyanplay;
import android.content.*;
class VehicleUi extends Context {
 static class View {static final int IMPORTANT_FOR_ACCESSIBILITY_NO=2;}
 static class Switch {
  boolean checked;
  Switch(Context host){}
  void setChecked(boolean value){checked=value;}
  void toggle(){checked=!checked;}
  boolean isChecked(){return checked;}
  void setFocusable(boolean b){} void setClickable(boolean b){} void setImportantForAccessibility(int v){}
 }
 static class LinearLayout {
  java.util.function.Consumer<View> click;
  String label;
  void setContentDescription(String s){label=s;}
  void setOnClickListener(java.util.function.Consumer<View> c){click=c;}
  void addView(Switch s){}
 }
 static class Glass {static void toggle(Object screen,Switch s){}}
 static class VoiceService {
  static final String KEEP="voice_keep_models";
  static void memoryChanged(){throw new AssertionError();}
 }
 static class SuperRaceService {
  static final String KEY="race";
  static String label(){return "";}
  static void sync(Context c){throw new AssertionError();}
 }
 static class IsgMemory {static String controls(Context c){return "";}}
 static class LocalWifiService {static void watch(Context c){throw new AssertionError();}}
 void refreshInternet(){throw new AssertionError("Unexpected Wi-Fi refresh from vehicle settings");}
 static class BluetoothEqService {
  static final String TONE="tone";
  static void toneChanged(){throw new AssertionError();}
  static String toneStatus(Context c){return "";}
 }
 static class HfpGainService {
  static final String KEY="gain";
  static void sync(Context c){throw new AssertionError();}
  static String label(Context c){return "";}
 }
 static class Hint {void setText(String s){}}
 Store prefs=new Store();
 Object screen,list,toneStatus;
 String raceStatus,isgStatus,section;
 LinearLayout launch;
 Hint gainNote;
 boolean warning;
 VehicleUi(){vehicle();}
 void raceHeading(){section("Super Race");}
 void section(String title){section=title;}
 String note(String s){if(s.contains("закрытой трассе") && s.contains("выключен"))warning=true;return s;}
 LinearLayout setting(String title){
  LinearLayout row=new LinearLayout();
  if(title.contains("Launch Control")){assert section.equals("Super Purr") && launch==null;launch=row;}
  return row;
 }
 void putText(Object v,String s){}
 void add(Object list,LinearLayout row,int height,int gap){}
''' + toggles + vehicle + '''
}''',
'dev/univ/nyanplay/MenuTest.java': '''package dev.univ.nyanplay;
public class MenuTest {
 public static void main(String[] args){
  for(Class<?> page:new Class<?>[]{PlaySettings.class,SuperPurr.class}){
   CarMenu menu=new CarMenu();
   menu.incoming.putExtra("audio_route","hybrid").putExtra("dock",3).putExtra("fps",60).putExtra("from_carplay",true);
   menu.openPage(page);
   assert menu.finished && menu.attempts.size()==1;
   assert menu.attempts.get(0).values.equals(menu.incoming.values);
   assert menu.attempts.get(0).target.equals(page.getName());
   menu.openPage(page);assert menu.attempts.size()==1; // Double tap is ignored.
  }
  CarMenu opted=new CarMenu();
  VehicleUi vehicle=new VehicleUi();
  assert vehicle.warning && vehicle.launch.label.endsWith("выключено") && vehicle.sprint.values.isEmpty();
  vehicle.launch.click.accept(null);
  assert vehicle.launch.label.endsWith("включено") && vehicle.prefs.values.isEmpty();
  assert vehicle.sprint.values.get("launch_while_open");
  VehicleUi reopened=new VehicleUi();
  assert reopened.launch.label.endsWith("включено");
  CarMenu settings=new CarMenu();settings.openPage(PlaySettings.class);
  assert settings.attempts.get(0).getStringExtra(LaunchSession.ENTRY)==null;
  opted.openPage(SuperPurr.class);
  String ticket=opted.attempts.get(0).getStringExtra(LaunchSession.ENTRY);
  assert ticket!=null && LaunchSession.consume(ticket) && !LaunchSession.consume(ticket);
  reopened.launch.click.accept(null);
  CarMenu off=new CarMenu();off.openPage(SuperPurr.class);
  assert off.attempts.get(0).getStringExtra(LaunchSession.ENTRY)==null;
  System.out.println("OK Vehicle settings → saved opt-in → Super Purr one-shot entry → saved opt-out");
  CarMenu denied=new CarMenu();denied.security=true;denied.openPage(SuperPurr.class);
  assert !denied.finished && denied.attempts.size()==1;
  CarMenu missing=new CarMenu();missing.missingAll=true;missing.openPage(PlaySettings.class);
  assert !missing.finished;
  CarMenu back=new CarMenu();back.onBackPressed();assert back.finished && back.attempts.isEmpty();
  for(LaunchControl page:new LaunchControl[]{new SuperPurr(),new LaunchControl()}){
   assert page.title().equals("Super Purr");
   page.onBackPressed();
   assert page.finished && page.attempts.isEmpty();
  }
  for(Class<?> type:new Class<?>[]{PlaySettings.class,SuperPurr.class,LaunchControl.class}){
   assert PhoneWindowActivity.class.isAssignableFrom(type);
  }
  CarMenu home=new CarMenu();
  SuperPurr race=new SuperPurr();
  home.onStart();race.onStart();assert CarMenu.clients==2;
  home.onStop();assert CarMenu.clients==1;
  android.content.ServiceConnection c=race.connection;
  c.onBindingDied(null);assert CarMenu.clients==1;
  race.onStop();c.onBindingDied(null);assert CarMenu.clients==0;
  home.reject=true;home.onStart();home.onStop();
  home.security=true;home.onStart();home.onStop();assert CarMenu.clients==0;
  System.out.println("OK phone window bindings: settings with inline EQ, Super Purr, overlap, reconnect, late callback and denial");
  dev.fio.livi.HostUiTest.verify();
  System.out.println("OK menu: extras, Back, double tap, rejection, both Super Purr entries return directly; host UI, errors, old wrapper and permission boundary");
 }
}'''
}
with tempfile.TemporaryDirectory() as temporary:
    directory=Path(temporary)
    paths=[]
    for name,text in files.items():
        path=directory/name
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text(text)
        paths.append(path)
    cp=':'.join(map(str,[directory,root/'build/classes',jar]))
    subprocess.run([java/'javac','-cp',cp,'-d',directory,*paths],check=True)
    subprocess.run([java/'java','-ea','-cp',cp,'dev.univ.nyanplay.MenuTest'],check=True)
