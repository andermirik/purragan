"""Exercise the actual driver-seat menu on a host JVM, without Android or a car."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
settings = (root / 'PlaySettings.java').read_text()
vehicle = settings.split('case VEHICLE:', 1)[1].split('break;', 1)[0]
assert 'new SeatPanel(' in vehicle and 'Voice' not in vehicle
assert 'page!=VEHICLE && seats!=null' in settings
resume = settings.split('void onResume()', 1)[1].split('if(page==VEHICLE)', 1)[1].split('}', 1)[0]
assert 'seats.resume()' in resume and 'readCarName()' in resume
assert 'seats.pause()' in settings.split('void onPause()', 1)[1].split('super.onPause()', 1)[0]
refresh = settings.split('private final Runnable refresh=', 1)[1].split('};', 1)[0]
assert 'seats.refresh()' in refresh and 'seats.resume()' not in refresh
for icon in ('seat_profile', 'seat_edit', 'seat_cancel'):
    assert (root / 'res' / 'drawable' / (icon + '.xml')).is_file()

stubs = {
'android.os.Build': 'public class Build {public static final String DISPLAY="test.281";}',
'android.content.Context': '''public class Context {
 public java.io.File getFilesDir(){return new java.io.File(".");}
 public Context getResources(){return this;}
 public String getPackageName(){return "test";}
 public int getIdentifier(String name,String type,String pkg){
  assert type.equals("drawable");
  switch(name){
   case "seat_profile":return 10;
   case "seat_edit":return 11;
   case "seat_cancel":return 12;
   default:throw new AssertionError(name);
  }
 }
}''',
'android.view.View': '''public class View {
 public interface OnClickListener {void onClick(View view);}
 public OnClickListener click;
 public String desc;
 public Object background;
 public boolean enabled=true,focusable,selected;
 public void setOnClickListener(OnClickListener listener){click=listener;}
 public void setFocusable(boolean b){focusable=b;}
 public void setSelected(boolean b){selected=b;}
 public boolean isSelected(){return selected;}
 public void setContentDescription(String s){desc=s;}
 public void setBackground(Object o){background=o;}
 public void setPadding(int a,int b,int c,int d){}
 public void tap(){assert enabled && focusable;click.onClick(this);}
}''',
'android.widget.ImageView': '''public class ImageView extends android.view.View {
 public int icon,color;
 public ImageView(Object context){}
 public void setImageResource(int id){icon=id;}
 public void setColorFilter(int value){color=value;}
}''',
'android.util.Log': '''
public class Log {
 public static void w(String tag,String message){
  assert !message.contains("private payload") && message.endsWith("Exception");
 }
}''',
'android.view.Gravity': 'public class Gravity {public static final int CENTER_VERTICAL=1, START=2, CENTER=3;}',
'android.widget.TextView': '''
public class TextView extends android.view.View {
 public String text;
 public void setTextColor(int value){}
 public void setText(String s){text=s;}
 public void setGravity(int v){}
}''',
'android.widget.LinearLayout': '''
import android.view.View;
import java.util.*;
public class LinearLayout extends View {
 public final List<View> children=new ArrayList<>();
 public static final int VERTICAL=1;
 public LinearLayout(Object context){}
 public void setOrientation(int n){}
 public void setGravity(int n){}
 public void addView(View v,LayoutParams lp){children.add(v);}
 public void addView(View v,int width,int height){children.add(v);}
 public static class LayoutParams {
  public int leftMargin,topMargin;
  public LayoutParams(int w,int h){}
  public LayoutParams(int w,int h,float weight){}
 }
}''',
'dev.univ.nyanui.NyanHome': '''
import android.widget.TextView;
public class NyanHome {
 public static final int WHITE=1;
 public int px(int n){return n;}
 public TextView label(String name,int size,int color){
  TextView v=new TextView();v.setText(name);return v;
 }
}''',
'dev.univ.nyanui.NyanDialog': '''
public class NyanDialog {
 public static NyanDialog last;
 public Runnable yes,no;
 public String title;
 boolean shown;
 public NyanDialog(Object host,String title,String message){last=this;this.title=title;}
 public void action(String name,boolean primary,Runnable task){
  if(primary){assert title.startsWith(name+" ");yes=task;}
  else{assert name.equals("Отмена");no=task;}
 }
 public boolean isShowing(){return shown;}
 public void show(){shown=true;}
 public void dismiss(){shown=false;}
}''',
'dev.univ.nyanplay.SeatProbe': '''
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import android.content.Context;
import android.view.View;
import android.widget.*;
import dev.univ.nyanui.*;

class PlaySettings extends Context {
 final BlockingQueue<Runnable> main=new LinkedBlockingQueue<>();
 final Thread owner=Thread.currentThread();
 int reads;
 @Override public File getFilesDir(){
  assert Thread.currentThread()!=owner;
  reads++;
  return super.getFilesDir();
 }
 void runOnUiThread(Runnable task){main.add(task);}
 Runnable next()throws Exception{
  Runnable task=main.poll(3,TimeUnit.SECONDS);
  assert task!=null;
  return task;
 }
 void drain()throws Exception{next().run();}
}
class Glass {
 static final int SECONDARY=2,ACCENT=3;
 enum Style {BUTTON,ACTION}
 static Object tap(NyanHome screen,Style style){return style;}
}
class EqPage {static void enable(View v,boolean ready){v.enabled=ready;}}
class CarServiceAdapter implements AutoCloseable {
 static int opened,closed;
 static CarServiceAdapter open(Context context,Object listener){
  assert Thread.currentThread()!=((PlaySettings)context).owner;
  opened++;return new CarServiceAdapter();
 }
 public void close(){closed++;}
}
class VoiceActions {
 static final Context files=new Context();
 static int writes,calls,actual=530;
 static volatile int measurements;
 static boolean fail,inUse;
 static final class SeatMove {
  final int target;
  volatile boolean moving;
  SeatMove(int target){this.target=target;}
  boolean pending(){return moving;}
  void observed(int position){if(position==target)moving=false;}
 }
 static volatile SeatMove lastSeatMove;
 static boolean seatInUse(){return inUse;}
 static int measureSeat(Context host,SeatMove move,BooleanSupplier valid){
  assert Thread.currentThread()!=((PlaySettings)host).owner;
  assert !inUse && move==lastSeatMove;
  measurements++;
  if(!valid.getAsBoolean())return 0;
  if(move!=null && move.pending()){
   if(move.target!=actual)return actual;
   move.observed(actual);
  }
  return actual;
 }
 static CountDownLatch started,release;
 static String saveSeat(Context host,CarServiceAdapter car,int slot,int expected,BooleanSupplier valid)throws IOException{
  if(expected!=SeatProfiles.read(files,slot))return "!Профиль изменён";
  assert valid.getAsBoolean();
  SeatProfiles.store(files,slot,actual);writes++;return "Сохранён "+slot;
 }
 static class Result {String outcome;}
 static Result run(Context host,CarServiceAdapter car,String packet,BooleanSupplier valid)throws Exception{
  Result r=new Result();
  if(started!=null){started.countDown();release.await(3,TimeUnit.SECONDS);}
  if(!valid.getAsBoolean()){r.outcome="!Отменено";return r;}
  if(fail)throw new IOException("private payload");
  lastSeatMove=new SeatMove(SeatProfiles.read(files,Integer.parseInt(packet.substring(7))));
  calls++;r.outcome=packet;return r;
 }
}
public class SeatProbe {
 static final Context files=VoiceActions.files;
 static final List<View> keys=new ArrayList<>();
 static final List<TextView> labels=new ArrayList<>();
 static void inspect(LinearLayout layout){
  for(View view:layout.children){
   if(view.click!=null)keys.add(view);
   if(view instanceof TextView)labels.add((TextView)view);
   if(view instanceof LinearLayout)inspect((LinearLayout)view);
  }
 }
 static boolean shown(String text){return labels.stream().anyMatch(v->text.equals(v.text));}
 static void active(int expected)throws IOException{
  for(int n=1;n<=3;n++){
   LinearLayout slot=(LinearLayout)keys.get(n-1);
   TextView caption=(TextView)slot.children.get(1);
   assert slot.isSelected()==(n==expected):slot.desc;
   assert slot.desc.contains("активен")==(n==expected):slot.desc;
   assert slot.background==(n==expected?Glass.Style.ACTION:Glass.Style.BUTTON):slot.desc;
   assert "Выбран".equals(caption.text)==(n==expected):slot.desc;
  }
 }
 static void idle(SeatPanel panel,PlaySettings host){
  int reads=host.reads,opens=CarServiceAdapter.opened,checks=VoiceActions.measurements;
  for(int i=0;i<100;i++)panel.refresh();
  assert host.main.isEmpty() && host.reads==reads && CarServiceAdapter.opened==opens;
  assert VoiceActions.measurements==checks;
 }
 static void mode(ImageView edit,boolean active){
  assert edit.isSelected()==active && edit.icon==(active?12:11);
  assert edit.desc.startsWith(active?"Отменить":"Записать");
  assert shown(active?"Запись положения":"Память кресла водителя");
 }
 static NyanDialog confirm(ImageView edit,View slot,String title){
  int opens=CarServiceAdapter.opened;
  edit.tap();mode(edit,true);
  slot.tap();mode(edit,false);
  NyanDialog d=NyanDialog.last;
  assert d.isShowing() && d.title.equals(title) && CarServiceAdapter.opened==opens;
  return d;
 }
 public static void main(String[] args)throws Exception{
  SeatProfiles.store(files,1,530);
  assert new File("driver-seat-3").createNewFile(); // truncated record
  PlaySettings host=new PlaySettings();
  LinearLayout list=new LinearLayout(host);
  SeatPanel panel=new SeatPanel(host,new NyanHome(),list);
  inspect(list);keys.add(keys.remove(0));
  assert host.reads==0 && keys.size()==4;
  panel.resume();panel.resume();host.drain();
  assert host.reads==3 && CarServiceAdapter.opened==0;
  View one=keys.get(0),empty=keys.get(1),bad=keys.get(2);
  ImageView edit=(ImageView)keys.get(3);
  for(int i=0;i<3;i++){
   LinearLayout slot=(LinearLayout)keys.get(i);
   String number=Integer.toString(i+1);
   assert slot.focusable && slot.desc.contains(number);
   assert slot.children.size()==2 && slot.children.get(1) instanceof TextView;
   assert slot.children.stream().anyMatch(v->v instanceof TextView && number.equals(((TextView)v).text));
  }
  mode(edit,false);active(0);
  host.drain();active(1);
  assert VoiceActions.measurements==1;
  idle(panel,host);
  assert one.enabled && !empty.enabled && !bad.enabled;
  assert one.desc.startsWith("Вызвать") && empty.desc.startsWith("Свободный") && bad.desc.startsWith("Повреждённый");
  empty.click.onClick(empty);bad.click.onClick(bad);
  assert CarServiceAdapter.opened==0 && NyanDialog.last==null;
  VoiceActions.actual=0;
  one.tap();one.click.onClick(one);
  assert !edit.enabled && !one.enabled;active(0);
  host.drain();active(0);panel.refresh();host.drain();active(0);
  assert VoiceActions.calls==1 && shown("recall:1") && host.reads==3;
  assert VoiceActions.measurements==2;
  idle(panel,host);

  edit.tap();mode(edit,true);
  assert one.enabled && empty.enabled && bad.enabled;
  assert one.desc.startsWith("Заменить") && empty.desc.startsWith("Сохранить") && bad.desc.startsWith("Заменить");
  edit.tap();mode(edit,false);
  assert !empty.enabled && !bad.enabled && host.reads==3;
  NyanDialog cancelled=confirm(edit,one,"Заменить профиль 1?");
  edit.click.onClick(edit);one.click.onClick(one);mode(edit,false);
  assert NyanDialog.last==cancelled && cancelled.isShowing();
  cancelled.no.run();cancelled.yes.run();
  assert !cancelled.isShowing() && VoiceActions.writes==0 && CarServiceAdapter.opened==1;
  NyanDialog dismissed=confirm(edit,empty,"Сохранить профиль 2?");
  dismissed.dismiss();dismissed.yes.run();
  assert !empty.enabled && CarServiceAdapter.opened==1;
  NyanDialog save=confirm(edit,empty,"Сохранить профиль 2?");
  cancelled.yes.run();assert save.isShowing();
  VoiceActions.actual=802;
  save.yes.run();save.yes.run();host.drain();save.yes.run();
  assert VoiceActions.writes==1 && empty.enabled && host.reads==4;
  assert SeatProfiles.read(files,2)==802 && CarServiceAdapter.opened==2;
  active(2);
  VoiceActions.actual=803;
  confirm(edit,bad,"Заменить профиль 3?").yes.run();host.drain();
  assert VoiceActions.writes==2 && bad.enabled && SeatProfiles.read(files,3)==803;
  active(3);idle(panel,host);
  assert VoiceActions.measurements==2;
  VoiceActions.SeatMove drift=new VoiceActions.SeatMove(530);
  drift.moving=true;VoiceActions.lastSeatMove=drift;
  VoiceActions.actual=802;
  panel.refresh();host.drain();active(0);
  assert shown("Код высоты 3 · В профиле 1 — 2");
  drift.moving=false;VoiceActions.actual=803;
  NyanDialog replace=confirm(edit,one,"Заменить профиль 1?");
  SeatProfiles.store(files,1,900);replace.yes.run();host.drain();
  assert VoiceActions.writes==2 && SeatProfiles.read(files,1)==900 && shown("Профиль изменён");
  replace=confirm(edit,one,"Заменить профиль 1?");
  panel.pause();assert !replace.isShowing();replace.yes.run();
  assert VoiceActions.writes==2 && CarServiceAdapter.opened==4;

  File second=new File("driver-seat-2");
  assert second.delete() && second.mkdir(); // unreadable as a file
  panel.resume();host.drain();
  assert empty.enabled && empty.desc.contains("Повтор");
  int reads=host.reads;
  assert second.delete();SeatProfiles.store(files,2,802);
  empty.tap();host.drain();host.drain();active(3);
  assert empty.enabled && host.reads==reads+1 && CarServiceAdapter.opened==4;

  panel.pause();assert second.delete() && second.mkdir();
  panel.resume();host.drain();
  edit.tap();mode(edit,true);
  reads=host.reads;
  assert second.delete();SeatProfiles.store(files,2,802);
  empty.tap();host.drain();host.drain();mode(edit,true);
  assert host.reads==reads+1 && CarServiceAdapter.opened==4;
  assert shown("Выберите номер для сохранения") && empty.desc.startsWith("Заменить");
  assert !bad.isSelected() && !bad.desc.contains("активен");
  assert "Заменить".equals(((TextView)((LinearLayout)bad).children.get(1)).text);
  edit.tap();active(3);
  edit.tap();panel.pause();panel.resume();host.drain();host.drain();mode(edit,false);
  assert VoiceActions.writes==2 && CarServiceAdapter.opened==4;
  VoiceActions.fail=true;one.tap();host.drain();
  assert one.enabled && labels.stream().noneMatch(v->v.text.contains("private payload"));
  VoiceActions.fail=false;
  VoiceActions.started=new CountDownLatch(1);VoiceActions.release=new CountDownLatch(1);
  one.tap();assert VoiceActions.started.await(3,TimeUnit.SECONDS);
  panel.pause();VoiceActions.release.countDown();host.drain();
  assert VoiceActions.calls==1 && CarServiceAdapter.opened==CarServiceAdapter.closed;
  panel.resume();host.drain();host.drain();assert one.enabled && !shown("Отменено");
  voice(panel,host);
  panel.pause();
  firstUse();
  System.out.println("SeatPanel OK: slots, recall, edit, confirmed positions, voice, stale callbacks and cleanup");
 }

 static void voice(SeatPanel panel,PlaySettings host)throws Exception{
  active(3);
  int reads=host.reads,checks=VoiceActions.measurements;
  VoiceActions.inUse=true;
  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(802);
  panel.refresh();active(0);idle(panel,host);
  assert VoiceActions.measurements==checks;
  VoiceActions.inUse=false;VoiceActions.actual=802;
  panel.refresh();host.drain();active(2);idle(panel,host);
  assert VoiceActions.measurements==checks+1 && host.reads==reads;

  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(900);
  // A requested target alone cannot confirm the position.
  panel.refresh();host.drain();active(2);
  assert VoiceActions.measurements==checks+2;

  // Two commands for the same coordinates are still different operations.
  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(802);
  panel.refresh();active(0);
  Runnable stale=host.next();
  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(900);
  VoiceActions.actual=900;
  stale.run();active(0);
  panel.refresh();host.drain();active(1);
  assert host.reads==reads;

  // A queued response may arrive after leaving and reopening the page.
  VoiceActions.actual=803;
  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(803);
  panel.refresh();stale=host.next();
  panel.pause();idle(panel,host);
  VoiceActions.actual=901;
  panel.resume();host.drain();host.drain();active(0);
  stale.run();active(0);idle(panel,host);

  // Saving an intermediate position must not stop tracking the original target.
  VoiceActions.SeatMove moving=new VoiceActions.SeatMove(900);
  moving.moving=true;
  VoiceActions.lastSeatMove=moving;
  panel.refresh();stale=host.next();
  checks=VoiceActions.measurements;
  VoiceActions.actual=807;
  confirm((ImageView)keys.get(3),keys.get(2),"Заменить профиль 3?").yes.run();
  Runnable saved=host.next();
  assert SeatProfiles.read(files,3)==807 && moving.pending();
  VoiceActions.actual=900;
  saved.run();active(0);
  stale.run();active(0);
  panel.refresh();host.drain();active(1);idle(panel,host);
  assert VoiceActions.measurements==checks+1 && !moving.pending();

  // The verification window can expire while the UI callback is queued.
  VoiceActions.lastSeatMove=moving=new VoiceActions.SeatMove(900);
  moving.moving=true;
  VoiceActions.actual=809;
  confirm((ImageView)keys.get(3),keys.get(2),"Заменить профиль 3?").yes.run();
  saved=host.next();
  moving.moving=false;
  VoiceActions.actual=900;
  saved.run();active(0);
  host.drain();active(1);

  // A completed move needs no extra measurement after saving.
  VoiceActions.actual=900;
  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(900);
  panel.refresh();stale=host.next();
  checks=VoiceActions.measurements;
  VoiceActions.actual=802;
  confirm((ImageView)keys.get(3),keys.get(2),"Заменить профиль 3?").yes.run();
  host.drain();active(0); // slots two and three now coincide
  stale.run();active(0);idle(panel,host);
  assert VoiceActions.measurements==checks;

  // The target cannot identify a slot, even though a different slot is unique.
  VoiceActions.SeatMove duplicate=new VoiceActions.SeatMove(802);
  duplicate.moving=true;
  VoiceActions.lastSeatMove=duplicate;
  panel.refresh();active(0);idle(panel,host);
  assert VoiceActions.measurements==checks && duplicate.pending();
  duplicate.observed(802);
  panel.pause();SeatProfiles.store(files,1,802);
  panel.resume();host.drain();active(0);idle(panel,host);
  assert VoiceActions.measurements==checks;
 }

 static void firstUse()throws Exception{
  keys.clear();labels.clear();
  for(int i=1;i<=3;i++)assert new File("driver-seat-"+i).delete();
  int opens=CarServiceAdapter.opened,checks=VoiceActions.measurements;
  PlaySettings host=new PlaySettings();
  LinearLayout list=new LinearLayout(host);
  SeatPanel panel=new SeatPanel(host,new NyanHome(),list);
  inspect(list);keys.add(keys.remove(0));panel.resume();host.drain();
  ImageView edit=(ImageView)keys.get(3);
  assert keys.subList(0,3).stream().noneMatch(v->v.enabled);
  edit.tap();mode(edit,true);
  assert keys.subList(0,3).stream().allMatch(v->v.enabled && v.desc.startsWith("Сохранить"));
  keys.get(0).tap();mode(edit,false);
  assert NyanDialog.last.isShowing() && NyanDialog.last.title.equals("Сохранить профиль 1?");
  NyanDialog.last.no.run();
  assert keys.subList(0,3).stream().noneMatch(v->v.enabled);
  for(int i=1;i<=3;i++)assert SeatProfiles.read(files,i)==0;
  idle(panel,host);
  assert CarServiceAdapter.opened==opens && VoiceActions.measurements==checks;
  panel.pause();
 }
}'''}

with tempfile.TemporaryDirectory() as work:
    directory = Path(work)
    for name, body in stubs.items():
        path = directory / (name.replace('.', '/') + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + name.rsplit('.', 1)[0] + ';\n' + body)
    subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8', '-d', work,
                    root / 'SeatPanel.java', root / 'SeatProfiles.java', *directory.rglob('*.java')], cwd=work, check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'dev.univ.nyanplay.SeatProbe'], cwd=work, check=True)
