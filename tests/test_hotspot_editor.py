"""Run the receiver's Android settings round trip with fake platform callbacks."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

src = Path(__file__).resolve().parents[1] / 'LIVI-main/android/app/src/main/java/dev/fio/livi'
hotspot = (src / 'CarHotspot.java').read_text()
guard = hotspot[hotspot.index('    private static CompletableFuture<String[]> asking;'):
                hotspot.index('    static String[] askNetwork(')]
stubs = {
'android/net/wifi/WifiConfiguration': '''public class WifiConfiguration {public String SSID,preSharedKey;}''',
'android/net/wifi/WifiManager': '''public class WifiManager {
 public static String name="current"; public static int writes; public static boolean denied;
 public WifiConfiguration getWifiApConfiguration(){
   WifiConfiguration c=new WifiConfiguration();c.SSID=name;c.preSharedKey="fixture";return c;
 }
 public boolean setWifiApConfiguration(WifiConfiguration c){
   if(denied)return false;
   assert c.preSharedKey.equals("fixture");name=c.SSID;writes++;return true;
 }
}''',
'android/widget/EditText': '''public class EditText {
 public static String text;
 public EditText(Object c){}
 public void setText(String s){text=s;}
 public String getText(){return text;}
 public void setSingleLine(boolean b){}
 public void selectAll(){}
 public void setError(String error){}
}''',
'android/content/Intent': '''public class Intent {
 public boolean rename;
 public Intent(){}
 public boolean getBooleanExtra(String key,boolean fallback){return "rename_car".equals(key) && rename;}
 public Intent(String action){assert action.equals("com.android.settings.WIFI_TETHER_SETTINGS");}
 public Intent setPackage(String p){assert p.equals("com.android.settings");return this;}
}''',
'android/content/ActivityNotFoundException': 'public class ActivityNotFoundException extends RuntimeException {}',
'android/os/Bundle': '''public class Bundle {
 java.util.Map<String,Boolean> flags=new java.util.HashMap<>();
 public boolean getBoolean(String k){return flags.getOrDefault(k,false);}
 public void putBoolean(String k,boolean v){flags.put(k,v);}
}''',
'android/app/Activity': '''import android.content.Intent;
import android.os.Bundle;
public class Activity {
 final Intent intent=new Intent();
 public Intent getIntent(){return intent;}
 public <T> T getSystemService(Class<T> type){return type.cast(new android.net.wifi.WifiManager());}
 public volatile boolean finished;
 public boolean missing;
 public volatile int launches;
 protected void onCreate(Bundle b){}
 protected void onDestroy(){}
 protected void onActivityResult(int request,int result,Intent i){}
 protected void onSaveInstanceState(Bundle b){}
 public void startActivityForResult(Intent i,int n){
  if(missing)throw new android.content.ActivityNotFoundException();
  assert n==1;launches++;
 }
 public void runOnUiThread(Runnable r){r.run();}
 public void setContentView(Object v){}
 public boolean isDestroyed(){return false;}
 public boolean isFinishing(){return finished;}
 public void finish(){finished=true;}
}''',
'android/widget/Toast': '''public class Toast {
 public static final int LENGTH_LONG=1;
 public static Toast makeText(Object c,String s,int n){return new Toast();}
 public void show(){}
}''',
'android/view/Gravity':'public class Gravity {public static int CENTER;}',
'android/graphics/Color':'public class Color {public static int BLACK,WHITE;}',
'android/widget/TextView':'''public class TextView {
 public TextView(Object c){}
 public void setText(String s){}
 public void setGravity(int n){}
 public void setTextSize(int n){}
 public void setBackgroundColor(int n){}
 public void setTextColor(int n){}
}''',
'dev/univ/nyanui/NyanDialog':'''public class NyanDialog {
 public static volatile NyanDialog current;
 public void field(android.widget.EditText f){}
 public void cancel(){dismiss();}
 public String message;
 java.util.Map<String,Runnable> buttons=new java.util.HashMap<>();
 public NyanDialog(Object a,String title,String m){message=m;assert !m.contains("fixture");}
 public void setOnCancelListener(java.util.function.Consumer<Object> cancel){}
 public void action(String name,boolean primary,Runnable task){buttons.put(name,task);}
 public void show(){current=this;}
 public void dismiss(){if(current==this)current=null;}
 public void press(String key){buttons.get(key).run();}
}''',
'dev/fio/livi/EditorTest':'''import android.app.Activity;
import android.os.Bundle;
import java.util.concurrent.CompletableFuture;
class CarHotspot {
''' + guard + '''
 static String[] network,answer;
 static int prompts;
 static volatile CompletableFuture<String[]> blocked;
 static volatile boolean reading;
 static String[] systemNetwork(Activity a){
  assert editor==a;
  CompletableFuture<String[]> pending=blocked;
  if(a.getIntent().rename)return new String[]{android.net.wifi.WifiManager.name,"fixture"};
  if(pending==null)return network;
  reading=true;return pending.join();
 }
 static void prompt(Activity a,CompletableFuture<String[]> f,boolean edit){
  assert edit;prompts++;f.complete(answer);
 }
 static CompletableFuture<String[]> pending(){return asking=new CompletableFuture<>();}
}
class CarName {
 enum State { SEPARATE, MATCH, OFF, FAILED }
 static boolean linked;static String bluetooth;
 static State apply(Activity a,String fallback){
  if(!linked)return State.SEPARATE;bluetooth=LiviHotspot.saved[0];return State.MATCH;
 }
 static boolean link(Activity a,String name,boolean on){assert name.equals(LiviHotspot.saved[0]);linked=on;return true;}
}
class CarNetwork {
 static final CarNetwork CAR=new CarNetwork();
 String[] read(Activity a){return LiviHotspot.saved;}
}
class LiviHotspot {
 static boolean fail;
 static String[] saved;
 static boolean updateCarProfile(Activity a,String[] pair){if(fail)return false;saved=pair;return true;}
}
public class EditorTest {
 static void waitFor(java.util.function.BooleanSupplier ready)throws Exception {
  for(int n=0;n<200 && !ready.getAsBoolean();n++)Thread.sleep(10);
  assert ready.getAsBoolean();
 }
 static dev.univ.nyanui.NyanDialog dialog()throws Exception {
  waitFor(()->dev.univ.nyanui.NyanDialog.current!=null);
  return dev.univ.nyanui.NyanDialog.current;
 }
 public static void main(String[] args) throws Exception {
  CompletableFuture<String[]> pending=CarHotspot.pending();
  CarHotspotEditor a=new CarHotspotEditor();a.onCreate(null);
  waitFor(()->a.launches==1);assert pending.isDone() && pending.join()==null;
  Bundle state=new Bundle();a.onSaveInstanceState(state);
  CarHotspotEditor b=new CarHotspotEditor();b.onCreate(state);a.onDestroy();
  assert b.launches==0;
  CarHotspot.network=new String[]{"network","fixture"};
  b.onActivityResult(1,0,null);
  assert dialog().message.contains("network") && LiviHotspot.saved==CarHotspot.network && !CarName.linked;
  dialog().press("Связать");assert dialog().message.contains("совпадает") && CarName.linked;
  dialog().press("Изменить Wi-Fi");assert b.launches==1;
  CarHotspot.network=new String[]{"Машина","fixture"};
  b.onActivityResult(1,0,null);
  assert dialog().message.contains("Машина") && "Машина".equals(CarName.bluetooth);
  dialog().press("Отвязать");waitFor(()->b.finished);assert !CarName.linked;b.onDestroy();
  CarHotspot.network=null;
  CarHotspotEditor c=new CarHotspotEditor();c.onCreate(null);
  assert dialog().message.contains("Сохранённая") && c.launches==0;
  dialog().press("Изменить Wi-Fi");c.onActivityResult(1,0,null);
  waitFor(()->c.finished);assert CarHotspot.prompts==1 && "Машина".equals(LiviHotspot.saved[0]);c.onDestroy();
  CarHotspot.answer=new String[]{"updated","fixture"};
  CarHotspotEditor d=new CarHotspotEditor();d.onCreate(null);
  dialog().press("Изменить Wi-Fi");d.onActivityResult(1,0,null);
  assert dialog().message.contains("updated") && CarHotspot.prompts==2 && LiviHotspot.saved==CarHotspot.answer;
  dialog().press("Закрыть");assert d.finished;d.onDestroy();
  CarHotspotEditor e=new CarHotspotEditor();e.missing=true;e.onCreate(null);
  dialog().press("Изменить Wi-Fi");assert e.finished && LiviHotspot.saved==CarHotspot.answer;e.onDestroy();
  CarHotspotEditor f=new CarHotspotEditor();LiviHotspot.fail=true;CarHotspot.network=new String[]{"unsaved","fixture"};
  f.onCreate(null);waitFor(()->f.finished);assert !CarName.linked && dev.univ.nyanui.NyanDialog.current==null;f.onDestroy();
  LiviHotspot.fail=false;CarName.linked=true;
  CompletableFuture<String[]> late=CarHotspot.blocked=new CompletableFuture<>();
  CarHotspotEditor old=new CarHotspotEditor();old.onCreate(null);waitFor(()->CarHotspot.reading);
  CarHotspot.blocked=null;
  CarHotspot.network=new String[]{"current","fixture"};
  CarHotspotEditor current=new CarHotspotEditor();current.onCreate(null);
  assert dialog().message.contains("current");
  late.complete(new String[]{"obsolete","fixture"});
  for(Thread t:Thread.getAllStackTraces().keySet())if("car-wifi-read".equals(t.getName()))t.join(1000);
  assert LiviHotspot.saved==CarHotspot.network && "current".equals(CarName.bluetooth);
  assert dialog().message.contains("current");old.onDestroy();current.onDestroy();
  dev.univ.nyanui.NyanDialog.current=null;
  CarHotspotEditor named=new CarHotspotEditor();named.getIntent().rename=true;named.onCreate(null);
  dialog();android.widget.EditText.text="UNI-V";
  dialog().press("Применить");waitFor(()->named.finished);
  assert android.net.wifi.WifiManager.writes==1 && CarName.bluetooth.equals("UNI-V");
  assert LiviHotspot.saved[0].equals("UNI-V");named.onDestroy();
  CarHotspotEditor refused=new CarHotspotEditor();refused.getIntent().rename=true;refused.onCreate(null);
  dialog();android.net.wifi.WifiManager.denied=true;android.widget.EditText.text="Other";
  dialog().press("Применить");dialog().press("Закрыть");
  assert CarName.bluetooth.equals("UNI-V") && LiviHotspot.saved[0].equals("UNI-V");refused.onDestroy();
  System.out.println("OK car name UI: edit, link, rename, unlink, cached SSID, cancel, storage failure");
 }
}'''
}
with TemporaryDirectory() as d:
    folder = Path(d)
    for name, body in stubs.items():
        path = folder / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + name.rsplit('/',1)[0].replace('/','.') + ';\n' + body)
    jdk = Path('/opt/homebrew/opt/openjdk/bin')
    subprocess.run([jdk/'javac','-d',folder,src/'CarHotspotEditor.java',*folder.rglob('*.java')],check=True)
    subprocess.run([jdk/'java','-ea','-cp',folder,'dev.fio.livi.EditorTest'],check=True,timeout=10)
