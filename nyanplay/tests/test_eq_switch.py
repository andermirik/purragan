"""Run both inline controllers and the real PlaySettings switching methods without a car."""
import subprocess
import tempfile
from pathlib import Path

root=Path(__file__).resolve().parents[1]
src=(root/'PlaySettings.java').read_text()
methods=src[src.index('    private boolean proChoice;'):src.index('    private LinearLayout panel(')]
sound=src[src.index('    private void sound()'):src.index('    private void vehicle()')]
assert 'add(list,stockEq.body' in sound and 'add(list,bluetoothEq.body' in sound
assert 'Activity.class' not in sound
assert 'stockEq.pause()' in src and 'stockEq.destroy()' in src
assert 'EqActivity' not in (root/'AndroidManifest.xml').read_text()

files={
'android/view/View.java':'''package android.view;
public class View {
 public static final int VISIBLE=0,GONE=8;
 public boolean enabled=true;
 public int visibility;
 public float alpha=1;
 public void setAlpha(float v){alpha=v;}
 public void setVisibility(int n){visibility=n;}
 public void setEnabled(boolean v){enabled=v;}
 public Runnable timeout;
 public void postDelayed(Runnable job,int ms){timeout=job;}
}''',
'android/provider/Settings.java':'''package android.provider;
public class Settings {public static class Global {
 public static int getInt(Object c,String n,int d){return 1;}
}}''',
'dev/univ/nyanui/NyanHome.java':'''package dev.univ.nyanui;
public class NyanHome {public static final int MINT=1,WHITE=2;}''',
'PlaySettings.java':'''package dev.univ.nyanplay;
import dev.univ.nyanui.NyanHome;
import android.view.View;
import java.util.concurrent.*;
class TextView extends View {
 Runnable action;
 String text="";
 void setText(String s){text=s;}
 void setTextColor(int color){}
 void setContentDescription(String s){}
 void performClick(){assert enabled;action.run();}
}
class LinearLayout extends View {
 TextView first=new TextView();
 TextView getChildAt(int i){return first;}
}
class Curve {
 Runnable onCompare;
 boolean comparing(){return false;}
 void context(boolean delayed,boolean replacing,boolean boosted){}
 boolean hasSpectrum(){return false;}
 interface Change {void step(int i,int n);}
 int[] levels;
 void levels(int[] a,boolean ready){levels=a==null?null:a.clone();}
}
class CabinPanel {void allow(boolean enabled){} void resume(){}}
class ProfileDsp {
 static int revision,edits;
 static void stockEdited(PlaySettings host){edits++;}
 static boolean busy;
 static boolean busy(){return busy;}
 static int finished(){return revision;}
 static String label(){return "DSP подтверждён";}
}
class EqPage {
 final PlaySettings host;
 TextView undo=new TextView(),reload=new TextView(),status=new TextView(),active=new TextView();
 LinearLayout body=new LinearLayout();
 Curve curve=new Curve();
 java.util.function.IntConsumer preset;
 Curve.Change change;
 java.util.function.IntConsumer factory;
 void factoryPresets(java.util.function.IntConsumer pick){factory=pick;}
 void selectFactory(int index,boolean ready){}
 void legend(boolean visible,boolean compare,boolean showProfile){}
 EqPage(PlaySettings host,NyanHome screen){this.host=host;}
 void editor(boolean pro,String[] names,java.util.function.IntConsumer pick,Curve.Change edit,Runnable back,Runnable reset){
  preset=pick;change=edit;undo.action=back;reload.action=reset;
 }
 void select(int i,boolean selected,boolean ready){}
 void enable(View v,boolean b){v.setEnabled(b);}
}
class BluetoothEqService {
 static boolean delayedByRace(){return false;}
 static String override(){return "";}
 static boolean on,bt=true;
 static ProEq profile,manual;
 static int writes;
 static boolean bluetooth(PlaySettings c){return bt;}
 static boolean enabled(PlaySettings c){return on;}
 static boolean confirmed(PlaySettings c){return false;}
 static String label(PlaySettings c){return !on?"Обработка выключена":bt?"Ищем музыку Bluetooth…":"Ожидаем звук по Bluetooth";}
 static ProEq saved(PlaySettings c){return profile;}
 static ProEq custom(PlaySettings c){return manual;}
 static void apply(PlaySettings c,ProEq eq,ProEq custom){if(custom!=null)manual=custom;apply(c,eq);}
 static void apply(PlaySettings c,ProEq eq){writes++;profile=eq;on=true;if(eq.preset()==null)manual=eq;}
 static void sync(PlaySettings c,boolean refresh,String label){}
 static void disable(PlaySettings c){writes++;on=false;}
}
class CarServiceAdapter {
 static int opens,closes,writes;
 static CarServiceAdapter last;
 static boolean denied,failWrite;
 boolean live;
 enum Status {CONNECTING,DENIED}
 Status status(){return Status.DENIED;}
 static CarServiceAdapter open(PlaySettings host,Runnable cb){
  opens++;last=new CarServiceAdapter();last.live=!denied;host.runOnUiThread(cb);return last;
 }
 void close(){live=false;closes++;}
 long generation(){return 1;}
 boolean isConnected(){return live;}
 static int mode=1;
 static int[] raw={7,7,7};
 android.car.media.CarAudioManager manager(String key,Class<?> type){
  return new android.car.media.CarAudioManager(){
   public int getVolumeGroupIdForUsage(int usage){throw new AssertionError();}
   public int[] getUsagesForVolumeGroupId(int group){throw new AssertionError();}
   public int getGroupMinVolume(int group){throw new AssertionError();}
   public int getGroupMaxVolume(int group){throw new AssertionError();}
   public int getGroupVolume(int group){throw new AssertionError();}
   public void setGroupVolume(int group,int index,int flags){throw new AssertionError();}
   public int getEqMode(){return mode;}
   public void setEqMode(int n){if(failWrite)throw new IllegalStateException();mode=n;writes++;}
   public float getEqBandFreq(int band){return raw[5-band];}
   public void setEqBandFreq(int band,float n){if(failWrite)throw new IllegalStateException();raw[5-band]=(int)n;writes++;}
  };
 }
}
class PlaySettings {
 final BlockingQueue<Runnable> main=new LinkedBlockingQueue<>();
 void runOnUiThread(Runnable cb){main.add(cb);}
 void drain() throws Exception {Runnable job=main.poll(3,TimeUnit.SECONDS);assert job!=null;job.run();}
 Object getContentResolver(){return this;}
 void setControlsEnabled(View v,boolean b){v.setEnabled(b);}
 boolean settingsActive=true;
 void refreshSony(){}
 void eqVisibilityAfterLayout(){}
 void allowRaceCustom(boolean enabled){}
'''+methods+'''
 void test()throws Exception{
  eqTrack=new LinearLayout();
  stockEq=new StockEqEditor(this,new NyanHome());
  BluetoothEqService.profile=ProEq.Profile.PURR.eq;
  BluetoothEqService.on=true;
  bluetoothEq=new BluetoothEqEditor(this,new NyanHome());
  proChoice=true;
  for(int n=0;n<1000;n++){showEq();chooseEq(1);bluetoothEq.preset.accept(0);}
  assert CarServiceAdapter.opens==0 && BluetoothEqService.writes==0;
  bluetoothEq.preset.accept(2);
  assert BluetoothEqService.profile==ProEq.Profile.CONCERT.eq && BluetoothEqService.writes==1;
  bluetoothEq.change.step(1,8);
  assert BluetoothEqService.profile.steps()[1]==8 && BluetoothEqService.writes==2;
  bluetoothEq.undo.performClick();
  assert BluetoothEqService.profile==ProEq.Profile.CONCERT.eq;
  bluetoothEq.preset.accept(5);
  assert BluetoothEqService.profile.steps()[1]==8;
  ProfileDsp.busy=true;
  chooseEq(0);
  assert !BluetoothEqService.on && CarServiceAdapter.opens==0 && !stockEq.undo.enabled;
  ProfileDsp.busy=false;ProfileDsp.revision++;stockEq.refreshDsp();drain();drain();
  assert stockEq.body.visibility==0 && bluetoothEq.body.visibility==8;
  assert CarServiceAdapter.writes==0 && ProfileDsp.edits==0;
  for(int n=0;n<1000;n++){showEq();stockEq.refreshDsp();}
  assert main.isEmpty() && CarServiceAdapter.opens==1;
  stockEq.preset.accept(2);
  assert !eqTrack.enabled && eqTrack.alpha<1;
  drain();stockEq.body.timeout.run();assert stockEq.undo.enabled;assert eqTrack.enabled && eqTrack.alpha==1 && CarServiceAdapter.mode==7 && CarServiceAdapter.raw[0]==10;
  assert stockEq.active.text.endsWith("Бас");
  int written=CarServiceAdapter.writes;
  stockEq.preset.accept(2);
  assert main.isEmpty() && CarServiceAdapter.writes==written && ProfileDsp.edits==1;
  stockEq.change.step(1,1);drain();
  assert stockEq.active.text.endsWith("Вручную");
  assert CarServiceAdapter.writes==written+1 && CarServiceAdapter.raw[1]==8;
  stockEq.undo.performClick();drain();assert CarServiceAdapter.raw[1]==7;
  stockEq.factory.accept(2);drain();assert CarServiceAdapter.mode==2;
  assert stockEq.active.text.contains("Заводской") && stockEq.active.text.endsWith("Рок");
  chooseEq(1);assert BluetoothEqService.on && BluetoothEqService.profile.steps()[1]==8;
  chooseEq(0);drain();drain();
  assert !stockEq.undo.enabled;
  stockEq.preset.accept(0);
  Runnable stale=main.poll(3,TimeUnit.SECONDS);assert stale!=null;
  stockEq.body.timeout.run();
  assert eqTrack.enabled && stockEq.active.text.contains("не подтвердило");
  stale.run();assert !stockEq.undo.enabled;
  stockEq.pause();assert !BluetoothEqService.on;
  showEq();drain();drain();
  CarServiceAdapter.failWrite=true;
  stockEq.preset.accept(1);drain();
  assert !stockEq.undo.enabled && stockEq.active.text.contains("не подтвердило");
  CarServiceAdapter.failWrite=false;
  stockEq.reload.performClick();drain();
  stockEq.pause();CarServiceAdapter.denied=true;showEq();drain();
  assert !stockEq.undo.enabled && stockEq.active.text.contains("Нет данных");
  BluetoothEqService.bt=false;chooseEq(1);
  assert BluetoothEqService.on && bluetoothEq.active.text.contains("сохранены");
  BluetoothEqService.bt=true;bluetoothEq.refresh();assert bluetoothEq.active.text.startsWith("Ищем");
 }
 public static void main(String[] args)throws Exception{
  PlaySettings s=new PlaySettings();
  try{s.test();}finally{s.stockEq.destroy();}
  assert CarServiceAdapter.opens==CarServiceAdapter.closes;
 }
}'''
}
with tempfile.TemporaryDirectory() as work:
    for name,value in files.items():
        dest=Path(work,name)
        dest.parent.mkdir(parents=True,exist_ok=True)
        dest.write_text(value)
    subprocess.run(['javac','-d',work,*files,root/'compile-only/car/CarAudioManager.java',
        *[root/name for name in ('StockEqEditor.java','BluetoothEqEditor.java','SoundEq.java','ProEq.java')]],cwd=work,check=True)
    subprocess.run(['java','-ea','-cp',work,'dev.univ.nyanplay.PlaySettings'],cwd=work,check=True)
print('OK inline EQ: 1000 renders, no hidden writes, tap to switch, one edit, factory preset, undo, delayed callback, denial, BT/Wi-Fi/BT')
