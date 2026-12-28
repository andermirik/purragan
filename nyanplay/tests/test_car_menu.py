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
files = {
'android/content/Context.java': 'package android.content; public class Context {}',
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
  try{
   java.lang.reflect.Field field=CarMenu.class.getDeclaredField("launchOnEntry");
   field.setAccessible(true);field.setBoolean(opted,true);
  }catch(ReflectiveOperationException e){throw new AssertionError(e);}
  opted.openPage(SuperPurr.class);
  String ticket=opted.attempts.get(0).getStringExtra(LaunchSession.ENTRY);
  assert ticket!=null && LaunchSession.consume(ticket) && !LaunchSession.consume(ticket);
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
