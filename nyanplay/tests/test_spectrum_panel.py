"""Exercise the Android spectrum panel and the Bluetooth editor with a manual UI queue."""
from pathlib import Path
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
page=(root/'EqPage.java').read_text()
legend=page[page.index('    final void legend('):page.index('    final void editor(')]
files={
'android/Manifest.java':'''package android;
public class Manifest {public static class permission {public static final String RECORD_AUDIO="audio";}}''',
'android/content/pm/PackageManager.java':'''package android.content.pm;
public class PackageManager {public static final int PERMISSION_GRANTED=0;}''',
'android/content/SharedPreferences.java':'''package android.content;
public class SharedPreferences {
 public boolean enabled=true;
 public boolean getBoolean(String key,boolean fallback){return enabled;}
 public SharedPreferences edit(){return this;}
 public SharedPreferences putBoolean(String key,boolean b){assert key.equals("bt_eq_spectrum");enabled=b;return this;}
 public void apply(){}
}''',
'android/animation/ValueAnimator.java':'''package android.animation;
public class ValueAnimator {public static boolean areAnimatorsEnabled(){return true;}}''',
'android/graphics/Rect.java':'''package android.graphics;
public class Rect {public int top;}''',
'android/view/View.java':'''package android.view;
public class View {
 public static final int VISIBLE=0,INVISIBLE=4,GONE=8;
 public int visibility;
 public boolean selected,enabled=true;
 public boolean isSelected(){return selected;}
 public void setSelected(boolean b){selected=b;}
 public void setVisibility(int n){visibility=n;}
}''',
'android/widget/TextView.java':'''package android.widget;
public class TextView extends android.view.View {
 public Runnable action;
 public String text="";
 public String getText(){return text;}
 public void setText(String s){text=s;}
 public void setTextColor(int n){}
 public void click(){assert enabled && visibility==VISIBLE;action.run();}
}''',
'dev/univ/nyanui/NyanHome.java':'''package dev.univ.nyanui;
public class NyanHome {public static final int MINT=1,WHITE=2;}''',
'PanelTest.java':'''package dev.univ.nyanplay;
import android.content.SharedPreferences;
import android.widget.TextView;
import dev.univ.nyanui.NyanHome;
import java.util.ArrayDeque;
import java.util.function.*;
import android.view.View;
import static android.view.View.*;
import static dev.univ.nyanplay.SpectrumTap.Result.*;

class Glass {static final int ACCENT=1;}
class PlaySettings {
 boolean granted,rationale;
 int requests,settings,sources,permissions;
 int checkSelfPermission(String permission){permissions++;return granted?0:-1;}
 boolean shouldShowRequestPermissionRationale(String permission){return rationale;}
 void requestPermissions(String[] names,int code){
  assert names.length==1 && "audio".equals(names[0]) && code==SpectrumPanel.PERMISSION;
  requests++;
 }
 void openSoundPermissions(){settings++;}
 void showSource(){sources++;}
}
class Curve {
 interface Change {void step(int i,int n);}
 Runnable onCompare;
 boolean compare,data,focused=true;
 int top;
 final ArrayDeque<Runnable> jobs=new ArrayDeque<>();
 void post(Runnable r){jobs.add(r);}
 void postDelayed(Runnable r,int ms){assert ms>0;jobs.add(r);}
 void removeCallbacks(Runnable r){jobs.removeIf(j->j==r);}
 void drain(){
  int queued=jobs.size();
  while(!jobs.isEmpty()){assert queued-- > 0 : "unexpected follow-up frame";jobs.remove().run();}
 }
 boolean hasWindowFocus(){return focused;}
 boolean isShown(){return true;}
 boolean getLocalVisibleRect(android.graphics.Rect r){r.top=top;return true;}
 int plotBottom(){return 200;}
 void clearSpectrum(){data=false;}
 void spectrum(SpectrumTap.Frame frame){assert !frame.cancelled;data=true;}
 boolean hasSpectrum(){return data;}
 boolean comparing(){return compare;}
 boolean replace,high;
 void context(boolean b,boolean r,boolean h){replace=r;high=h;}
 void levels(int[] a,boolean ready){}
}
class EqPage {
 final PlaySettings host;
 final TextView active=new TextView(),status=new TextView(),reload=new TextView(),undo=new TextView();
 final Curve curve=new Curve();
 final TextView input=new TextView(),forecast=new TextView();
 final View key=new View();
 '''+legend+'''
 Curve.Change change;
 EqPage(PlaySettings host,NyanHome screen){this.host=host;}
 void editor(boolean pro,String[] names,IntConsumer select,Curve.Change edit,Runnable back,Runnable reset){
  change=edit;undo.action=back;reload.action=reset;
 }
 void select(int i,boolean selected,boolean ready){}
 void enable(TextView v,boolean b){v.enabled=b;}
}
class SpectrumTap {
 enum Result {DATA,WAIT,FAILED}
 static class Frame {boolean cancelled;}
}
class BluetoothEqService {
 static int generation=1;int spectrumGeneration(){return generation;}
 static void updateSpectrum(){}
 static final BluetoothEqService instance=new BluetoothEqService();
 static boolean bt=true,idle,pending=true,ready,paused;
 static int requests,retries,closed,writes;
 static Runnable observer;
 static ProEq saved=ProEq.Profile.PURR.eq,manual;
 static boolean bluetooth(PlaySettings host){return bt;}
 static boolean enabled(PlaySettings host){return true;}
 static boolean confirmed(PlaySettings host){return ready && bt && !pending;}
 static boolean pending(){return pending;}
 static boolean idle(){return idle;}
 static String label(PlaySettings host){return pending?"Применяем профиль…":"Нет музыки";}
 static String race="";
 static String override(){return race;}
 static boolean delayedByRace(){return !race.isEmpty() && !race.equals("Свой");}
 static ProEq saved(PlaySettings host){return saved;}
 static ProEq custom(PlaySettings host){return manual;}
 static void apply(PlaySettings host,ProEq eq,ProEq old){
  if(old!=null)manual=old;
  apply(host,eq);
 }
 static void apply(PlaySettings host,ProEq eq){
  writes++;saved=eq;if(eq.preset()==null)manual=eq;pending=true;observer.run();
 }
 static void sync(PlaySettings host,boolean retry,String reason){assert retry;retries++;}
 static void observe(Runnable listener,boolean on){
  if(on){assert observer==null;observer=listener;}
  else{assert observer==listener;observer=null;}
 }
 static boolean busy,monitor;
 static boolean spectrumBusy(){return busy;}
 static BluetoothEqService spectrumSource(){return monitor?instance:activeMusic();}
 static BluetoothEqService activeMusic(){return confirmed(null) && !paused?instance:null;}
 static Consumer<SpectrumTap.Result> callback;
 static void deliver(SpectrumTap.Result result){
  Consumer<SpectrumTap.Result> cb=callback;callback=null;cb.accept(result);
 }
 boolean spectrumFrame(SpectrumTap.Frame frame,Consumer<SpectrumTap.Result> done){
  assert callback==null : "second request in flight";
  requests++;
  callback=result->{if(!frame.cancelled)done.accept(result);};
  return true;
 }
 void stopSpectrum(SpectrumTap.Frame frame){assert !frame.cancelled;closed++;frame.cancelled=true;}
}
class PanelTest extends BluetoothEqService {
 public static void main(String[] args) {
  PlaySettings host=new PlaySettings();
  SharedPreferences prefs=new SharedPreferences();
  BluetoothEqEditor editor=new BluetoothEqEditor(host,new NyanHome());
  Curve c=editor.curve;
  TextView button=editor.reload,undo=editor.undo;
  Runnable restore=undo.action;
  SpectrumPanel panel=new SpectrumPanel(host,editor,prefs);
  panel.refresh(true);
  assert button.visibility==INVISIBLE && !undo.enabled;
  pending=false;idle=true;
  observer.run();observer.run();
  assert c.jobs.size()==1;
  c.jobs.remove().run();
  assert button.text.equals("Найти музыку");
  idle=false;panel.refresh(true);
  assert button.text.equals("Повторить");button.click();
  assert retries==1 && requests==0 && host.requests==0;
  bt=false;observer.run();c.jobs.remove().run();
  assert editor.active.text.contains("сохранены") && editor.status.text.contains("Wi-Fi");
  button.click();assert host.sources==1 && retries==1;

  bt=true;ready=true;observer.run();c.jobs.remove().run();
  assert host.requests==0 && button.text.contains("Доступ");
  button.click();host.rationale=true;panel.permissionResult();
  assert host.requests==1 && requests==0;
  button.click();host.rationale=false;panel.permissionResult();
  button.click();assert host.settings==1 && host.requests==2;
  panel.refresh(false);host.granted=true;c.top=c.plotBottom();panel.refresh(true);
  int checks=host.permissions;
  assert requests==0;
  c.top=0;
  for(int n=0;n<1000;n++)panel.refresh(true);
  assert requests==1 && !button.selected && host.permissions==checks;
  deliver(DATA);
  assert c.data && button.selected && editor.key.visibility==VISIBLE;
  assert editor.active.visibility==GONE && editor.status.visibility==GONE;
  assert editor.input.text.equals("До обработки") && editor.forecast.text.equals("Прогноз после обработки");
  c.compare=true;c.onCompare.run();
  assert editor.input.text.equals("Было") && editor.forecast.text.equals("Станет");
  c.compare=false;c.onCompare.run();
  for(int n=0;n<1000;n++)panel.refresh(true);
  assert requests==1 && c.jobs.size()==1;
  c.jobs.remove().run();deliver(WAIT);
  assert !button.selected && !c.data && editor.key.visibility==GONE;
  assert editor.active.visibility==VISIBLE && editor.status.visibility==VISIBLE;
  c.jobs.remove().run();deliver(DATA);
  c.jobs.remove().run();paused=true;deliver(DATA);
  assert !button.selected : "spectrum still selected after playback paused";
  assert !c.data && c.jobs.isEmpty() && closed==1;
  paused=false;panel.refresh(true);deliver(FAILED);
  assert c.jobs.size()==1;c.jobs.remove().run();deliver(DATA);
  assert c.data;c.jobs.remove().run();deliver(FAILED);c.jobs.remove().run();deliver(FAILED);
  assert button.text.equals("Повторить") && !button.selected && !c.data;
  assert editor.status.text.contains("Спектр недоступен");
  int before=requests;
  for(int n=0;n<1000;n++)panel.refresh(true);
  assert requests==before && c.jobs.isEmpty();
  generation++;observer.run();c.jobs.remove().run();
  assert requests==before+1;deliver(FAILED);c.jobs.remove().run();deliver(FAILED);
  before=requests;
  button.click();assert retries==1 && requests==before+1;deliver(FAILED);
  ready=false;idle=true;panel.refresh(true);
  ready=true;idle=false;panel.refresh(true);
  assert requests==before+2;deliver(DATA);
  button.click();assert !prefs.enabled && !button.selected && !c.data && c.jobs.isEmpty();
  button.click();assert prefs.enabled;deliver(DATA);

  editor.change.step(3,2);
  assert writes==1 && undo.enabled && undo.action==restore;
  c.drain();
  assert button.visibility==INVISIBLE && !c.data && editor.active.text.contains("Применяем");
  pending=false;observer.run();c.jobs.remove().run();deliver(DATA);
  assert c.data && undo.enabled && undo.visibility==VISIBLE && undo.action==restore;
  undo.click();assert writes==2 && saved==ProEq.Profile.PURR.eq;
  panel.refresh(false);
  assert observer==null && !c.data && c.jobs.isEmpty();
  pending=false;c.focused=false;panel.refresh(true);
  assert callback==null;
  c.focused=true;panel.refresh(true);deliver(DATA);
  c.top=c.plotBottom();c.jobs.remove().run();
  assert !button.selected && !c.data && c.jobs.isEmpty();
  c.top=0;panel.refresh(true);
  Runnable stale=observer;
  panel.refresh(false);deliver(DATA);stale.run();
  c.drain();
  assert observer==null && callback==null && !c.data && retries==1;
  race="Драйв";editor.refresh();
  assert editor.active.text.contains("После Super Race") && !c.replace;
  editor.spectrumHint("Спектр недоступен");
  assert editor.status.text.contains("Спектр недоступен");
  race="Свой";editor.refresh();
  assert c.replace && editor.active.text.contains("Свой");
  ProEq old=manual;
  panel.refresh(true);deliver(DATA);
  assert editor.active.visibility==VISIBLE && editor.key.visibility==VISIBLE;
  editor.change.step(3,12);assert c.high && manual!=old;
  undo.click();assert manual==old && saved==ProEq.Profile.PURR.eq && !c.high;
  undo.click();assert manual!=old && c.high;
  panel.refresh(false);
  ready=false;pending=false;monitor=true;generation++;busy=true;
  panel.refresh(true);assert callback==null && button.text.equals("Повторить");
  assert editor.status.text.contains("занят");
  busy=false;generation++;panel.refresh(true);deliver(DATA);
  assert c.data && editor.status.text.contains("без обработки");
  button.click();assert !c.data && !prefs.enabled;
  button.click();assert prefs.enabled;deliver(DATA);
  panel.refresh(false);
 }
}'''
}
with tempfile.TemporaryDirectory() as work:
    for name,value in files.items():
        dest=Path(work,name)
        dest.parent.mkdir(parents=True,exist_ok=True)
        dest.write_text(value)
    subprocess.run(['javac','-d',work,*files,
        *[root/name for name in ('SpectrumPanel.java','BluetoothEqEditor.java','ProEq.java')]],cwd=work,check=True)
    subprocess.run(['java','-ea','-cp',work,'dev.univ.nyanplay.PanelTest'],cwd=work,check=True)
print('OK spectrum panel: permissions, retry, pause, edit, undo, single pending frame, hide, stale callback')
