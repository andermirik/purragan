"""Complete production Panel/Readout/Model with recorded Canvas and controlled clock.
Does not emulate Android rasterization/layout/vsync or OEM transport.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
java=Path('/opt/homebrew/opt/openjdk/bin')
files={
'android/content/Context.java':'package android.content;public class Context {}',
'android/content/SharedPreferences.java':'''package android.content;public interface SharedPreferences {float getFloat(String k,float d);int getInt(String k,int d);Editor edit();interface Editor {Editor putFloat(String k,float v);Editor putInt(String k,int v);void apply();}}''',
'android/os/SystemClock.java':'''package android.os;public class SystemClock {public static long now=1000;public static long elapsedRealtime(){return now;}public static long elapsedRealtimeNanos(){return now*1000000;}}''',
'android/graphics/Paint.java':'''package android.graphics;public class Paint {public static final int ANTI_ALIAS_FLAG=1;public enum Align {LEFT,RIGHT,CENTER}public void setStrokeWidth(float n){}public int color;public Paint(int f){}public void setColor(int n){color=n;}public void setTextAlign(Align a){}public void setTypeface(Typeface t){}public void setTextSize(float f){if(!Float.isFinite(f)||f<0)throw new AssertionError("Invalid font size");}public float measureText(String s){return s.length()*10;}}''',
'android/graphics/Typeface.java':'''package android.graphics;public class Typeface {public static final int NORMAL=0,BOLD=1,BOLD_ITALIC=3;public static Typeface create(String s,int n){return new Typeface();}}''',
'android/graphics/Path.java':'''package android.graphics;public class Path {public enum FillType {EVEN_ODD} public void setFillType(FillType t){} public void moveTo(float x,float y){}public void lineTo(float x,float y){}public void quadTo(float a,float b,float c,float d){}public void close(){}}''',
'dev/univ/nyanplay/HorizonScene.java':'''package dev.univ.nyanplay;
class HorizonScene {int spoiler;static float travel,speed;HorizonScene(android.content.Context c){}void draw(android.graphics.Canvas c,float v,float m,float d,long t){travel=m;speed=v;}}''',
'android/graphics/Canvas.java':'''package android.graphics;import java.util.*;public class Canvas {public void drawPath(Path p,Paint b){}public void drawCircle(float x,float y,float r,Paint p){}public void drawLine(float a,float b,float c,float d,Paint p){}public final List<String> texts=new ArrayList<>();public final List<Integer> colors=new ArrayList<>();public void save(){}public void restore(){}public void scale(float a,float b){}public void translate(float a,float b){}public void skew(float a,float b){}public void drawRect(float a,float b,float c,float d,Paint p){}public void drawText(String s,float x,float y,Paint p){texts.add(s);colors.add(p.color);}}''',
'android/graphics/drawable/Drawable.java':'''package android.graphics.drawable;public class Drawable {public int left;public void setBounds(int a,int b,int c,int d){left=a;}public void draw(android.graphics.Canvas c){}}''',
'android/view/Gravity.java':'package android.view;public class Gravity {public static final int BOTTOM=1,END=2;}',
'android/view/View.java':'''package android.view;import android.graphics.Canvas;import android.os.SystemClock;import java.util.*;
public class View {public static final int VISIBLE=0,GONE=8;public int visibility=VISIBLE,invalidations,draws,width=1000,height=500;boolean dirty=true;
public interface Click { void onClick(View v); }
Click click;public void setOnClickListener(Click c){click=c;}public void performClick(){click.onClick(this);}
public void setContentDescription(CharSequence s){}
public View(){}public View(android.content.Context c){}public int getWidth(){return width;}public int getHeight(){return height;}
public void setVisibility(int n){if(visibility!=n){visibility=n;dirty=true;}}public int getVisibility(){return visibility;}
public void invalidate(){invalidations++;dirty=true;}public void setBackground(Object o){}public void setPadding(int a,int b,int c,int d){}
protected void onDraw(Canvas c){}public Canvas draw(){Canvas c=new Canvas();onDraw(c);draws++;dirty=false;return c;}
public void drawDirty(){if(visibility==VISIBLE&&dirty)draw();}
static class Task {View view;Runnable r;long at;Task(View v,Runnable r,long a){view=v;this.r=r;at=a;}}
public static final List<Task> tasks=new ArrayList<>();public void postDelayed(Runnable r,long ms){tasks.add(new Task(this,r,SystemClock.now+ms));}
public void removeCallbacks(Runnable r){tasks.removeIf(t->t.view==this&&t.r==r);}
public static void advance(long ms){long end=SystemClock.now+ms;for(;;){Task next=null;for(Task t:tasks)if(t.at<=end&&(next==null||t.at<next.at))next=t;if(next==null)break;tasks.remove(next);SystemClock.now=next.at;next.r.run();}SystemClock.now=end;}}
''',
'android/widget/TextView.java':'''package android.widget;public class TextView extends android.view.View {String text="";public TextView(){}public TextView(android.content.Context c){super(c);}public CharSequence getText(){return text;}public void setText(String s){text=s;}public void setMinimumWidth(int n){width=n;}}''',
'android/widget/LinearLayout.java':'''package android.widget;public class LinearLayout extends android.view.View {public LinearLayout(android.content.Context c){super(c);}public void addView(android.view.View v,Object p){}public void addView(android.view.View v,int a,int b){}public void addView(android.view.View v,int i,LayoutParams p){}public static class LayoutParams {public int rightMargin;public LayoutParams(int a,int b){}public LayoutParams(int a,int b,float w){}}}''',
'android/widget/FrameLayout.java':'''package android.widget;public class FrameLayout extends android.view.View {public FrameLayout(android.content.Context c){super(c);}public void addView(android.view.View v,Object p){}public void addView(android.view.View v,int a,int b){}public static class LayoutParams {public LayoutParams(int a,int b,int g){}}}''',
'android/widget/Space.java':'package android.widget;public class Space extends android.view.View {public Space(android.content.Context c){super(c);}}',
'android/util/Log.java':'package android.util;public class Log {public static int w(String a,String b){return 0;}}',
'dev/univ/nyanui/NyanHome.java':'''package dev.univ.nyanui;public class NyanHome {public static final int WHITE=0xffffffff;}''',
'dev/univ/nyanplay/Glass.java':'''package dev.univ.nyanplay;
class Glass {
 static final int ACCENT=0xffdd8800, SECONDARY=0xff888888;
 static android.widget.TextView button(LaunchControl.Screen screen,String title,boolean primary,Runnable click){
  return screen.button(title,primary,click);
 }
}''',
'dev/univ/nyanplay/LaunchControl.java':'''package dev.univ.nyanplay;
import android.widget.*;import android.content.*;import android.graphics.drawable.Drawable;import java.util.*;
public class LaunchControl extends Context {void mount(android.view.View... views){}void updateLaunch(){}final LinearLayout body=new LinearLayout(this),header=new LinearLayout(this);final Screen screen=new Screen();final Prefs history=new Prefs();int px(int n){return n;}void surface(android.view.View v){}SharedPreferences getSharedPreferences(String n,int m){return history;}
static class Screen {TextView button(String s,boolean b,Runnable r){TextView v=new TextView();v.setText(s);v.setOnClickListener(o->r.run());return v;}Art artwork(String n,int w,int h){return new Art();}}static class Art {Drawable getDrawable(){return new Drawable();}}
static class Prefs implements SharedPreferences {Map<String,Number> values=new HashMap<>();int reads,writes;public float getFloat(String k,float d){reads++;return values.containsKey(k)?values.get(k).floatValue():d;}public int getInt(String k,int d){reads++;return values.containsKey(k)?values.get(k).intValue():d;}public Editor edit(){return new Editor(){Map<String,Number> next=new HashMap<>();public Editor putFloat(String k,float v){next.put(k,v);return this;}public Editor putInt(String k,int v){next.put(k,v);return this;}public void apply(){writes++;values.putAll(next);}};}}}''',
'dev/univ/nyanplay/TelemetryFeed.java':'''package dev.univ.nyanplay;class TelemetryFeed {TelemetryFeed(android.content.Context c,SprintTelemetry s){}void close(){}}''',
'dev/univ/nyanplay/SprintSpeed.java':'''package dev.univ.nyanplay;public class SprintSpeed implements AutoCloseable {static int opens,closes;boolean closed;SprintSpeed(android.content.Context c,Sprint s){opens++;s.resetFeed("Ждём скорость ГУ","Ждём подтверждения скорости");}public void close(){if(!closed){closed=true;closes++;}}}''',
'dev/univ/nyanplay/PanelTest.java':r'''package dev.univ.nyanplay;
import android.graphics.Canvas;import android.os.SystemClock;import android.view.View;import java.lang.reflect.*;
public class PanelTest {
static Object field(Object o,String n)throws Exception {Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
static void call(Object o,String n)throws Exception {Method m=o.getClass().getDeclaredMethod(n);m.setAccessible(true);m.invoke(o);}
static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
static class Fixture {LaunchControl host=new LaunchControl();SprintPanel p;Sprint r;View display,table,button;
Fixture()throws Exception {host.history.values.put("hundred",9);host.history.values.put("finish",20);host.history.values.put("exit",130);host.history.values.put("switch",2);host.history.values.put("rolling",8);p=new SprintPanel(host,new View());r=(Sprint)field(p,"run");display=(View)field(p,"display");table=(View)field(p,"comparison");button=(View)field(p,"button");p.open();}
void refresh()throws Exception {call(p,"recordSplits");call(p,"refresh");}
void valid(double speed){r.gear(3);r.validity(true);r.sample(SystemClock.elapsedRealtimeNanos(),SystemClock.elapsedRealtimeNanos(),speed);}
void finish()throws Exception {valid(120);r.phase=Sprint.Phase.FINISHED;r.attempt=1;r.hundred=5;r.elapsed=12;r.metres=400;r.exitKmh=150;r.launchSwitch=1;refresh();}}
static void labels()throws Exception {
Fixture f=new Fixture();f.finish();f.r.lateStart=f.r.estimated=true;f.r.reason="";f.refresh();Canvas left=f.display.draw(),right=f.table.draw();
check(left.texts.contains("До 100 с первого отсчёта"),"Approximate observed speed segment mislabeled as standing 0–100");
check(left.texts.contains("400 м с первого отсчёта"),"Observed distance mislabeled as standing 0–400");
check(right.texts.contains("До 100 с первого отсчёта")&&right.texts.contains("400 м с первого отсчёта"),"Comparison labels ignore estimated origin");
check(right.texts.contains("Несопоставимо"),"Incomplete observed result compared with exact standing history");
int lc=right.texts.indexOf("LC · с места");check(lc>=0&&right.texts.get(lc+1).equals("—"),"Approximate run claims standing LC provenance");
f.r.phase=Sprint.Phase.STOPPED;f.r.metres=30;f.r.reason="Машина остановилась";f.refresh();Canvas stopped=f.table.draw();
int interrupted=stopped.texts.indexOf("Прервано · 30 м");check(interrupted>=0,"Estimated interrupted row hides STOPPED state");
check(stopped.texts.get(interrupted+1).startsWith("≈ ")&&stopped.texts.get(interrupted+2).equals("Несопоставимо"),"Estimated stopped row lost quality or comparability marker");f.p.close();}
static void status()throws Exception {
Fixture f=new Fixture();f.finish();f.r.reason="Экран закрыт";f.refresh();check(f.display.draw().texts.stream().anyMatch(s->s.startsWith("Финиш")),"Retained finish hidden by old close reason");
f.r.phase=Sprint.Phase.STOPPED;f.r.reason="Машина остановилась";f.refresh();check(f.display.draw().texts.contains("Прервано · Машина остановилась"),"Partial stop reason lost");
Field start=Sprint.class.getDeclaredField("rollingStart");start.setAccessible(true);start.setDouble(f.r,SystemClock.now/1000.);f.r.rollingPeak=120;f.r.rollingAttempt++;f.refresh();check(f.display.draw().texts.contains("Замер 100–200 км/ч"),"Old standing stop hides active rolling");
f.r.gear(-1);f.refresh();Canvas c=f.display.draw();check(c.texts.stream().anyMatch(s->s.contains("Нет данных о передаче")),"Known prerequisite fault hidden during warning delay");check(f.button.getVisibility()==View.GONE,"Retry appeared before delay");int fault=c.texts.indexOf("Нет данных о передаче");check(fault>=0&&c.colors.get(fault)==0xffffffff,"Known fault should initially be neutral, not delayed or orange");
for(int i=0;i<6;i++){View.advance(100);f.r.sample(SystemClock.elapsedRealtimeNanos(),SystemClock.elapsedRealtimeNanos(),120);f.refresh();}
View.advance(99);f.r.sample(SystemClock.elapsedRealtimeNanos(),SystemClock.elapsedRealtimeNanos(),120);f.refresh();check(f.button.getVisibility()==View.GONE,"Retry before700ms");
View.advance(1);f.refresh();check(f.button.getVisibility()==View.VISIBLE,"Retry missing after700ms");Canvas orange=f.display.draw();fault=orange.texts.indexOf("Нет данных о передаче");check(fault>=0&&orange.colors.get(fault)==0xffff906c,"Sustained fault not orange after existing delay");check(!Double.isNaN(f.r.kmh),"Ancillary fault hid fresh HUD");f.p.close();}
static void lifecycle()throws Exception {
Fixture f=new Fixture();check(SprintSpeed.opens>SprintSpeed.closes,"Feed not opened");f.finish();f.p.close();int closed=SprintSpeed.closes;
check(View.tasks.isEmpty(),"Close left display callbacks");View.advance(2000);check(SprintSpeed.closes==closed,"Close repeated work");
f.p.open();f.valid(120);f.refresh();check(f.display.draw().texts.stream().anyMatch(s->s.startsWith("Финиш")),"Reopen lost retained finish presentation");f.p.close();check(View.tasks.isEmpty(),"Reopen leaked callbacks");
Fixture idle=new Fixture();idle.valid(0);View.advance(1000);idle.refresh();idle.display.drawDirty();idle.table.drawDirty();int writes=idle.host.history.writes,reads=idle.host.history.reads,renders=idle.display.draws+idle.table.draws;
for(int i=0;i<100;i++){View.advance(100);idle.display.drawDirty();idle.table.drawDirty();}
check(idle.host.history.writes==writes&&idle.host.history.reads==reads,"No-change idle touched history");check(idle.display.draws+idle.table.draws==renders,"No-change idle repainted Canvas");idle.p.close();}
static void history()throws Exception {
Fixture f=new Fixture();f.valid(50);f.r.attempt=1;f.r.phase=Sprint.Phase.RUNNING;f.refresh();
f.r.hundred=7;f.refresh();int writes=f.host.history.writes;check(writes==1,"Standing split not persisted exactly once");
f.r.rollingAttempt=1;f.refresh();f.r.twoHundred=6;f.refresh();check(f.host.history.writes==writes+1,"Rolling completion must be one write");
Canvas table=f.table.draw();int row=table.texts.indexOf("0–100 км/ч");check(table.texts.get(row+2).equals("9,0 с"),"Rolling start replaced standing comparison baseline");
int reads=f.host.history.reads;writes=f.host.history.writes;for(int i=0;i<100;i++)f.refresh();check(f.host.history.reads==reads&&f.host.history.writes==writes,"No-change finished splits repeated storage work");
f.r.attempt++;f.r.lateStart=f.r.estimated=true;f.r.phase=Sprint.Phase.FINISHED;f.r.hundred=3;f.r.elapsed=10;f.refresh();check(f.host.history.writes==writes,"Observed segment overwrote exact history");f.p.close();}
static void consecutiveOpen()throws Exception {
Fixture f=new Fixture();f.valid(50);f.r.attempt=1;f.r.phase=Sprint.Phase.RUNNING;f.r.metres=30;f.r.elapsed=2;f.refresh();
int opens=SprintSpeed.opens,closes=SprintSpeed.closes;double distance=f.r.metres,time=f.r.elapsed;
f.p.open();check(SprintSpeed.opens==opens&&SprintSpeed.closes==closes,"Consecutive open recreated active feed");
check(f.r.phase==Sprint.Phase.RUNNING&&f.r.metres==distance&&f.r.elapsed==time,"Consecutive open reset active measurement");
check(View.tasks.size()==1,"Consecutive open duplicated tick chain");View.advance(100);check(View.tasks.size()==1,"Consecutive open retained multiple tick chains");
f.p.close();check(SprintSpeed.closes==closes+1&&View.tasks.isEmpty(),"Close did not release single feed/tick chain");}
static void scene()throws Exception {
Fixture f=new Fixture();f.valid(72);f.refresh();f.display.draw();float initial=HorizonScene.travel;
View.advance(100);f.display.drawDirty();check(HorizonScene.travel>initial,"Road frozen at constant speed");
View.advance(700);f.display.drawDirty();check(HorizonScene.speed==0,"Road continued on stale speed");f.p.close();
Fixture finish=new Fixture();finish.finish();Field start=Sprint.class.getDeclaredField("rollingStart");
start.setAccessible(true);start.setDouble(finish.r,SystemClock.now/1000.);finish.r.rollingPeak=120;finish.refresh();
Canvas live=finish.display.draw();check(live.texts.contains("−8,0 с") && live.texts.contains("Идёт замер"),"400m delta masked by independent rolling timer");
finish.p.close();}
static void geometry()throws Exception {Fixture f=new Fixture();f.display.height=0;check(f.display.draw().texts.isEmpty(),"Zero-height canvas not skipped");f.display.height=500;f.display.width=0;check(f.display.draw().texts.isEmpty(),"Zero-width canvas not skipped");f.display.width=1;f.display.draw();f.p.close();}
static void sparse()throws Exception {
Fixture f=new Fixture();f.valid(50);View.advance(100);f.valid(0);f.refresh();
for(int i=0;i<3;i++){
 View.advance(800);f.refresh();
 Canvas c=f.display.draw();check(c.texts.contains("Автозамер") && c.texts.contains("Старт по движению"),"quiet zero blocked start");
 check(c.texts.contains("Последняя скорость · км/ч"),"cached zero shown as fresh");
 check(f.button.getVisibility()==View.GONE,"quiet zero demanded reconnect");
 View.advance(200);f.valid(0);f.refresh();Canvas d=f.display.draw();
 check(c.texts.equals(d.texts),"sparse zeros caused a flickering status");
}
SprintTelemetry g=(SprintTelemetry)field(f.p,"gauges");long t=SystemClock.elapsedRealtimeNanos();
g.accept(SprintTelemetry.RPM,0,4100f,t,t);g.accept(SprintTelemetry.TEMP,0,176,t,t);
g.accept(SprintTelemetry.WING,3,101,t,t);g.accept(SprintTelemetry.ACCEL,0,new byte[]{127,2,(byte)160},t,t);
View.advance(100);Canvas c=f.display.draw();
check(c.texts.containsAll(java.util.Arrays.asList("4100 об/мин","ОЖ  84 °C","Спойлер  100 %","0,00 g","+0,51 g")),"actual instrument values missing");
View.advance(1100);c=f.display.draw();
check(c.texts.containsAll(java.util.Arrays.asList("посл. 4100 об/мин","ОЖ  84 °C","Спойлер  100 %","посл. 0,00 g","посл. +0,51 g")),"staleness or parked values incorrect");
f.valid(4);f.refresh();check(f.r.measuring() && f.r.estimated,"repeated sparse zero lost");
check(!f.display.draw().texts.contains("Последняя скорость · км/ч"),"cached zero after movement");f.p.close();}
static void chatter()throws Exception {
 Fixture f=new Fixture();int reads=f.host.history.reads;
 for(int i=0;i<60;i++){
  f.valid(i<20?99+(i&1):i%5==0?99:100);f.refresh();Canvas c=f.display.draw();
  check(!c.texts.contains("Идёт замер")&&!c.texts.contains("С хода")&&!c.texts.contains("Замер 100–200 км/ч"),"chatter announced");
  check(((View)field(f.p,"toggle")).getVisibility()==View.GONE,"chatter opened results");
  View.advance(100);
 }
 check(f.host.history.reads==reads && f.host.history.writes==0,"chatter touched history");
 f.valid(106);f.refresh();check(f.display.draw().texts.contains("Идёт замер"),"real acceleration hidden");
 f.p.close();
}
static void missed()throws Exception {
 Fixture f=new Fixture();View toggle=(View)field(f.p,"toggle");
 f.valid(78);View.advance(100);f.valid(0);View.advance(501);f.valid(78);f.refresh();
 check(f.r.missedStart && f.r.attempt==0 && toggle.getVisibility()==View.GONE,"false start or intrusive results");
 View.advance(100);f.valid(0);f.refresh();check(toggle.getVisibility()==View.VISIBLE,"missing start explanation");
 toggle.performClick();Canvas c=f.table.draw();check(c.texts.contains("Старт пропущен") && c.texts.contains(f.r.missedReason),"wrong missed reason");
 f.table.performClick();check(f.table.getVisibility()==View.GONE && f.host.history.writes==0,"unwanted history");f.p.close();
}
static void stableReport()throws Exception {
 Fixture f=new Fixture();View toggle=(View)field(f.p,"toggle");f.valid(0);
 for(int i=1;i<=200;i++){View.advance(i==71?600:100);f.valid(i);}
 for(int i=199;i>=99;i--){View.advance(100);f.valid(i);}
 f.refresh();toggle.performClick();java.util.List<String> before=f.table.draw().texts;
 f.table.performClick();java.util.List<String> data=f.table.draw().texts;
 check(data.contains("600 мс") && data.contains("Восстановлен короткий разрыв"),"bad initial gap");
 int paints=f.table.invalidations;
 for(int i=0;i<60;i++){
  View.advance(100);f.valid(i%6==0?100:99);f.refresh();
  check(f.table.getVisibility()==View.VISIBLE && f.table.draw().texts.equals(data),"chatter overwrote details");
 }
 check(f.table.invalidations==paints,"chatter repainted results");
 f.table.performClick();check(f.table.draw().texts.equals(before),"chatter overwrote split");
 View.advance(100);f.valid(101);f.refresh();
 check(f.table.getVisibility()==View.VISIBLE && f.table.draw().texts.equals(before),"unconfirmed split toggled results");
 View.advance(600);f.valid(103);f.refresh();check(f.table.getVisibility()==View.GONE,"new rolling not shown");
 for(int i=104;i<=200;i++){View.advance(100);f.valid(i);}
 View.advance(400);f.refresh();toggle.performClick();f.table.performClick();
 data=f.table.draw().texts;
 check(data.contains("Финиш 100–200 км/ч") && data.contains("600 мс") && f.r.rollingEstimated,"standalone rolling has standing stats");
 f.p.close();
}
static void details()throws Exception {
 Fixture f=new Fixture();View toggle=(View)field(f.p,"toggle");
 f.valid(0);for(int i=1;i<=27;i++){View.advance(100);f.valid(i*4);}
 SprintTelemetry g=(SprintTelemetry)field(f.p,"gauges");long t=SystemClock.elapsedRealtimeNanos();
 g.accept(SprintTelemetry.RPM,0,4100f,t,t);
 View.advance(610);f.refresh();check(f.r.recovering()&&!f.display.draw().texts.contains("Ждём скорость ГУ"),"single dropped packet flashed");
 f.valid(109);f.refresh();check(f.r.estimated && !f.r.hundredEstimated() && f.r.rollingEstimated,"different splits need separate quality");
 for(int i=0;i<120;i++){View.advance(100);f.valid(109);}
 View.advance(100);f.valid(95);View.advance(400);f.refresh();
 check(f.r.phase==Sprint.Phase.FINISHED && f.host.history.writes==1,"recovered finish persisted");
 check(toggle.getVisibility()==View.VISIBLE && f.table.getVisibility()==View.GONE,"diagnostics intrude on finish");
 toggle.performClick();check(f.table.getVisibility()==View.VISIBLE,"missing results");
 check(f.display.draw().texts.isEmpty(),"partial labels behind results");
 Canvas c=f.table.draw();int i=c.texts.indexOf("0–100 км/ч");
 check(i>=0 && !c.texts.get(i+1).contains("≈") && c.texts.get(i+2).equals("9,0 с"),"clean split lost");
 i=c.texts.indexOf("0–400 м");check(i>=0 && c.texts.get(i+1).contains("≈"),"repaired finish displayed as exact");
 f.table.performClick();c=f.table.draw();
 check(c.texts.containsAll(java.util.Arrays.asList("Подробности замера","Восстановлен короткий разрыв","610 мс","1","✓  Обороты")),"missing diagnostics "+c.texts);
 check(f.p.dismissComparison() && f.table.draw().texts.contains("Результаты"),"back from details");
 check(f.p.dismissComparison() && f.table.getVisibility()==View.GONE,"back from results");
 check(f.display.draw().texts.contains("Скорость · км/ч"),"HUD not restored");
 check(f.host.history.writes==1,"details should not write");f.p.close();
}
public static void main(String[] args)throws Exception {stableReport();details();chatter();missed();sparse();consecutiveOpen();labels();status();lifecycle();history();scene();geometry();System.out.println("OK complete production SprintPanel: actual Canvas labels/status, clock, lifecycle, history and idle rendering");}}
'''}
with TemporaryDirectory() as directory:
 folder=Path(directory);sources=[]
 for name,body in files.items():
  path=folder/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(body);sources.append(path)
 subprocess.run([java/'javac','-d',folder,*sources,*[root/n for n in ('Sprint.java','SprintReadout.java','SprintPanel.java','SprintTelemetry.java','HorizonHud.java')]],check=True)
 subprocess.run([java/'java','-ea','-cp',folder,'dev.univ.nyanplay.PanelTest'],check=True,timeout=30)
