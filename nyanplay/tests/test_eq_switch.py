"""Run both inline controllers and the real PlaySettings switching methods without a car."""
import subprocess
import tempfile
from pathlib import Path

root=Path(__file__).resolve().parents[1]
src=(root/'PlaySettings.java').read_text()
methods=src[src.index('    private boolean proChoice;'):src.index('    private void sound()')]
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
 public void setVisibility(int n){visibility=n;}
 public void setEnabled(boolean v){enabled=v;}
 public void postDelayed(Runnable job,int ms){}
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
 interface Change {void step(int i,int n);}
 int[] levels;
 void levels(int[] a,boolean ready){levels=a==null?null:a.clone();}
}
class ProfileDsp {
 static int revision;
 static boolean backup;
 static boolean hasBackup(PlaySettings host){return backup;}
 static int finished(){return revision;}
 static void cancel(){}
 static String label(){return "DSP подтверждён";}
 static boolean confirmed(){return true;}
}
class EqPage {
 final PlaySettings host;
 TextView apply=new TextView(),undo=new TextView(),reload=new TextView(),status=new TextView(),active=new TextView();
 LinearLayout body=new LinearLayout();
 Curve curve=new Curve();
 java.util.function.IntConsumer preset;
 Curve.Change change;
 java.util.function.Consumer<ProEq.Mode> choose;
 ProEq.Mode selected;
 void modeSelector(java.util.function.Consumer<ProEq.Mode> action){choose=action;}
 void selectMode(ProEq.Mode mode){selected=mode;}
 EqPage(PlaySettings host,NyanHome screen){this.host=host;}
 void editor(boolean pro,String[] names,java.util.function.IntConsumer pick,Curve.Change edit,Runnable save,Runnable back,Runnable reset){
  preset=pick;change=edit;apply.action=save;undo.action=back;reload.action=reset;
 }
 void select(int i,boolean selected,boolean ready){}
 void enable(View v,boolean b){v.setEnabled(b);}
}
class BluetoothEqService {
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
 static void apply(PlaySettings c,ProEq eq){writes++;profile=eq;on=true;if(eq.preset()==null)manual=eq;}
 static void disable(PlaySettings c,boolean keepStock){assert keepStock;ProfileDsp.backup=false;disable(c);}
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
   public int getEqMode(){return mode;}
   public void setEqMode(int n){if(failWrite)throw new IllegalStateException();mode=n;writes++;}
   public float getEqBandFreq(int band){return raw[5-band];}
   public void setEqBandFreq(int band,float n){raw[5-band]=(int)n;writes++;}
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
'''+methods+'''
 void test()throws Exception{
  eqTrack=new LinearLayout();speakers=new TextView();
  eqTrack.first.action=()->{proChoice=false;showEq();};
  stockEq=new StockEqEditor(this,new NyanHome());
  BluetoothEqService.profile=ProEq.decode("0,4,2,-2,-1,0,1,1,2,0");
  bluetoothEq=new BluetoothEqEditor(this,new NyanHome());
  assert java.util.Arrays.equals(bluetoothEq.curve.levels,BluetoothEqService.profile.steps());
  bluetoothEq.preset.accept(0);
  assert bluetoothEq.curve.levels[1]==5 && BluetoothEqService.profile.steps()[1]==4;
  bluetoothEq.reload.performClick();
  assert bluetoothEq.curve.levels[1]==4 && BluetoothEqService.writes==0;
  BluetoothEqService.profile=null;
  bluetoothEq=new BluetoothEqEditor(this,new NyanHome());
  assert java.util.Arrays.equals(bluetoothEq.curve.levels,ProEq.Profile.PURR.eq.steps());
  proChoice=true;
  for(int n=0;n<1000;n++)showEq();
  assert CarServiceAdapter.opens==0 && BluetoothEqService.writes==0;
  BluetoothEqService.bt=false;bluetoothEq.refresh();assert bluetoothEq.apply.text.equals("Сохранить");
  showStockEq();drain();drain();BluetoothEqService.bt=true;
  proChoice=true;showEq();assert bluetoothEq.apply.text.equals("Включить");
  bluetoothEq.preset.accept(1);assert bluetoothEq.selected==ProEq.Mode.SURGE;
  bluetoothEq.preset.accept(2);assert bluetoothEq.selected==ProEq.Mode.SURROUND;
  bluetoothEq.preset.accept(3);assert bluetoothEq.selected==ProEq.Mode.STEREO;
  assert bluetoothEq.curve.levels[1]==3;
  bluetoothEq.apply.performClick();
  assert BluetoothEqService.on && BluetoothEqService.profile==ProEq.Profile.EVENING.eq;
  bluetoothEq.change.step(1,8);
  bluetoothEq.choose.accept(ProEq.Mode.SURROUND);
  bluetoothEq.preset.accept(0);
  bluetoothEq.preset.accept(4);assert bluetoothEq.selected==ProEq.Mode.SURROUND;
  assert BluetoothEqService.writes==1 && bluetoothEq.curve.levels[1]==8;
  showStockEq();drain();drain();
  assert BluetoothEqService.on && CarServiceAdapter.writes==0;
  assert stockEq.body.visibility==0 && bluetoothEq.body.visibility==8;
  stockEq.apply.performClick();
  assert !BluetoothEqService.on && CarServiceAdapter.writes==0;
  ProfileDsp.revision++;stockEq.refreshDsp();drain();
  stockEq.refreshDsp();assert main.isEmpty();
  stockEq.preset.accept(1);assert stockEq.apply.enabled;
  stockEq.change.step(0,2);
  proChoice=true;showEq();
  assert bluetoothEq.curve.levels[1]==8;
  bluetoothEq.reload.performClick();assert bluetoothEq.curve.levels[1]==3;
  bluetoothEq.apply.performClick();
  showStockEq();drain();drain();assert stockEq.curve.levels[0]==2;
  stockEq.apply.performClick();assert !eqTrack.enabled && BluetoothEqService.on;
  drain();assert !BluetoothEqService.on && eqTrack.enabled;
  assert CarServiceAdapter.raw[0]==9 && CarServiceAdapter.mode==7;
  ProfileDsp.backup=true;
  stockEq.undo.performClick();drain();assert CarServiceAdapter.mode==1 && !ProfileDsp.backup;
  proChoice=true;showEq();bluetoothEq.apply.performClick();
  showStockEq();drain();drain();stockEq.preset.accept(2);
  stockEq.apply.performClick();
  Runnable stale=main.poll(3,TimeUnit.SECONDS);assert stale!=null;
  stockEq.pause();stale.run();assert BluetoothEqService.on;
  showStockEq();drain();drain();
  CarServiceAdapter.failWrite=true;
  stockEq.undo.performClick();drain();
  assert !stockEq.apply.enabled && BluetoothEqService.on;
  stockEq.apply.action.run();assert BluetoothEqService.on;
  CarServiceAdapter.failWrite=false;
  stockEq.reload.performClick();drain();assert stockEq.apply.enabled;
  stockEq.pause();CarServiceAdapter.denied=true;showStockEq();drain();
  assert stockEq.apply.enabled;stockEq.apply.performClick();assert !BluetoothEqService.on;
  proChoice=true;showEq();BluetoothEqService.bt=false;bluetoothEq.refresh();
  assert bluetoothEq.apply.text.equals("Сохранить");
  bluetoothEq.apply.performClick();assert BluetoothEqService.on;
  BluetoothEqService.bt=true;bluetoothEq.refresh();assert bluetoothEq.active.text.startsWith("Ищем");
  bluetoothEq.undo.performClick();assert !BluetoothEqService.on && !proChoice;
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
print('OK inline EQ: 1000 renders, no hidden reads or writes, two drafts, apply/restore, delayed callback, denial, BT/Wi-Fi/BT')
