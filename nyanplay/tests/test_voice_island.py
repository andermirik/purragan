"""Drive real VoiceIsland with a recording WindowManager and synchronous Canvas.
Checks input ownership, child layout requests and drawing, not Android rendering.
"""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[1]
stubs = {
'android.content.Context': '''
public class Context {
 public android.view.WindowManager wm=new android.view.WindowManager();
 public <T>T getSystemService(Class<T> c){return c.cast(wm);}
 public Context getResources(){return this;}
 public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}
 public String getPackageName(){return "dev.univ.nyanplay";}
 public int getIdentifier(String name,String type,String pkg){assert name.equals("voice_handoff") && type.equals("drawable");return 71;}
}''',
'android.util.DisplayMetrics': 'public class DisplayMetrics {public int widthPixels=1920,heightPixels=720;}',
'android.util.Log': 'public class Log {public static int w(String k,String s){return 0;}}',
'android.util.TypedValue': 'public class TypedValue {public static final int COMPLEX_UNIT_PX=0;}',
'android.content.res.ColorStateList': 'public class ColorStateList {public static Object valueOf(int n){return null;}}',
'android.graphics.Color': 'public class Color {public static final int WHITE=-1;}',
'android.graphics.PixelFormat': 'public class PixelFormat {public static final int TRANSLUCENT=-3;}',
'android.graphics.Typeface': 'public class Typeface {public static final int NORMAL=0;public static Typeface create(String s,int n){return null;}}',
'android.graphics.drawable.GradientDrawable': '''
public class GradientDrawable {
 public enum Orientation {TOP_BOTTOM}
 public GradientDrawable(Orientation o,int[] colors){}
 public void setCornerRadius(float f){} public void setStroke(int n,int color){}
}''',
'android.graphics.Paint': '''
public class Paint {
 public enum Style {FILL,STROKE} public enum Cap {ROUND} public enum Join {ROUND}
 public static final int ANTI_ALIAS_FLAG=1;
 int color;
 public Paint(int n){} public void setColor(int n){color=n;} public void setAlpha(int n){}
 public void setStyle(Style s){} public void setStrokeCap(Cap c){} public void setStrokeJoin(Join j){}
 public void setStrokeWidth(float f){}
 float size;
 public void setTextSize(float f){size=f;} public void setTypeface(Typeface f){}
 public float measureText(String text){return text.length()*size*.6f;}
}''',
'android.graphics.Path': '''
public class Path {
 public void lineTo(float... args){} public void moveTo(float... args){} public void cubicTo(float... args){}
 public void quadTo(float... args){} public void close(){} public void rewind(){}
}''',
'android.graphics.Canvas': '''
public class Canvas {
 public int lines,stack,places,tone;public float pane,mid,angle;
 public void save(){stack++;} public void restore(){stack--;}
 public void translate(float... n){} public void scale(float... n){} public void rotate(float... n){if(n.length==3 && n[0]!=90)angle=n[0];}
 public void clipPath(Path path){} public void drawPath(Path p,Paint b){}
 public void drawLine(float a,float b,float c,float d,Paint p){lines++;if(a==100)mid=d-b;}
 public void drawCircle(float x,float y,float r,Paint p){tone=p.color;}
 public void drawRect(float a,float b,float c,float d,Paint p){pane=b;tone=p.color;}
 public void drawRoundRect(float a,float b,float c,float d,float r,float s,Paint p){
  if(a>=54 && (p.color>>>24)==255)places|=1<<(int)((a-(a>=82?82:54))/11+2*(b-13)/12);
 }
 public void drawArc(float a,float b,float c,float d,float x,float y,boolean z,Paint p){}
}''',
'android.view.Gravity': 'public class Gravity {public static final int BOTTOM=1,CENTER_HORIZONTAL=2,CENTER=3;}',
'android.view.WindowManager': '''
public class WindowManager {
 public static class LayoutParams {
  public static final int TYPE_ACCESSIBILITY_OVERLAY=2032,FLAG_NOT_FOCUSABLE=8,FLAG_NOT_TOUCHABLE=16,FLAG_NOT_TOUCH_MODAL=32,WRAP_CONTENT=-2;
  public int gravity,y,flags;
  public LayoutParams(int w,int h,int type,int flags,int format){
   assert w==WRAP_CONTENT && h==WRAP_CONTENT && type==TYPE_ACCESSIBILITY_OVERLAY;this.flags=flags;
  }
 }
 public View root;public int flags,changes;public boolean fail;
 public void addView(View v,LayoutParams p){assert root==null;updateViewLayout(v,p);root=v;v.parent=this;}
 public void updateViewLayout(View v,LayoutParams p){
  if(fail)throw new IllegalStateException();
  assert p.gravity==(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL) && p.y>=105;
  assert (p.flags&LayoutParams.FLAG_NOT_FOCUSABLE)!=0;flags=p.flags;changes++;
 }
 public void removeViewImmediate(View v){assert root==v;root=null;v.parent=null;}
}''',
'android.view.View': '''
import android.content.Context;
public class View {
 public static final int VISIBLE=0,INVISIBLE=4,GONE=8;
 public int visibility,width,height,invalidations,minHeight;public float alpha=1,scaleX=1,scaleY=1;
 public Object parent;final Context context;
 boolean enabled=true;
 public interface Click {void click(View v);} public Click listener;
 public View(Context c){context=c;} public Context getContext(){return context;}
 public void setOnClickListener(Click l){listener=l;} public void performClick(){listener.click(this);}
 public void setVisibility(int n){visibility=n;} public Object getParent(){return parent;}
 public void setEnabled(boolean b){enabled=b;} public boolean isEnabled(){return enabled;}
 public void setPadding(int... n){} public void setBackground(Object o){} public void setBackgroundColor(int n){}
 public void setMinimumHeight(int n){minHeight=n;} public void setAlpha(float a){alpha=a;} public void setScaleX(float v){scaleX=v;} public void setScaleY(float v){scaleY=v;} public void setTranslationY(float y){}
 public int getHeight(){return height;} public int getWidth(){return width;}
 public void invalidate(){invalidations++;}
 protected void onDraw(android.graphics.Canvas c){}
 public android.graphics.Canvas draw(){android.graphics.Canvas c=new android.graphics.Canvas();onDraw(c);assert c.stack==0;return c;}
}''',
'android.widget.LinearLayout': '''
import android.view.View;
public class LinearLayout extends View {
 public static final int VERTICAL=1;
 public final java.util.List<View> children=new java.util.ArrayList<>();
 public LinearLayout(android.content.Context c){super(c);}
 public void setOrientation(int n){} public void setGravity(int n){}
 public void addView(View v){children.add(v);v.parent=this;}
 public void addView(View v,int w,int h){v.width=w;v.height=h;addView(v);}
 public void addView(View v,LayoutParams p){addView(v,p.w,p.h);}
 public void removeAllViews(){for(View v:children)v.parent=null;children.clear();}
 public int getChildCount(){return children.size();}
 public static class LayoutParams {
  public int leftMargin,rightMargin,topMargin,w,h;
  public LayoutParams(int w,int h){this.w=w;this.h=h;}
 }
}''',
'android.widget.ImageView': '''
public class ImageView extends android.view.View {
 public enum ScaleType{FIT_CENTER} public int resource;
 public ImageView(android.content.Context c){super(c);}
 public void setImageResource(int id){resource=id;} public void setScaleType(ScaleType t){}
}''',
'android.widget.TextView': '''
public class TextView extends android.view.View {
 public String text;public TextView(android.content.Context c){super(c);}
 public void setText(String s){text=s;} public void setGravity(int n){} public void setTextColor(int n){}
 public void setTextSize(int n,float size){} public void setTypeface(Object t){}
 public void setIncludeFontPadding(boolean b){} public void setMaxWidth(int n){}
}''',
'android.view.animation.LinearInterpolator': 'public class LinearInterpolator {}',
'android.animation.ValueAnimator': '''
public class ValueAnimator {
 public static final int INFINITE=-1;
 public void setInterpolator(Object value){}
 public void setRepeatCount(int n){assert n==INFINITE;}
 public static ValueAnimator latest,rotor;public boolean cancelled;public static boolean enabled=true;
 public static ValueAnimator ofFloat(float... n){return latest=new ValueAnimator();}
 public static boolean areAnimatorsEnabled(){return enabled;}
 long duration;float fraction;java.util.function.Consumer<ValueAnimator> update;
 public void setDuration(long n){duration=n;if(n==5000)rotor=this;}public long getDuration(){return duration;}
 public void addUpdateListener(java.util.function.Consumer<ValueAnimator> c){update=c;}
 public float getAnimatedFraction(){return fraction;}
 public void tick(float f){fraction=f;update.accept(this);}
 public void cancel(){cancelled=true;} public void start(){tick(0);}
}''',
'dev.univ.nyanplay.IslandTest': '''
import android.animation.ValueAnimator;
import android.content.Context;
import android.view.*;
import android.widget.*;
import static android.view.WindowManager.LayoutParams.*;
import java.util.*;

class Glass {static Object buttonBackground(float f,boolean b){return null;}}

public class IslandTest {
 static List<TextView> answers=new ArrayList<>();
 static List<String> labels=new ArrayList<>();
 static View meter;
 static void visit(View v){
  if(v instanceof LinearLayout)for(View child:((LinearLayout)v).children)visit(child);
  else if(v instanceof TextView){
   if(v.listener!=null){assert v.width>=200 && v.height>=64;answers.add((TextView)v);}
   else labels.add(((TextView)v).text);
  } else meter=v;
 }
 static void inspect(WindowManager wm){answers.clear();labels.clear();meter=null;visit(wm.root);}
 public static void main(String[] args){
  Context c=new Context();WindowManager wm=c.wm;
  VoiceIsland island=new VoiceIsland(c);
  island.listening();inspect(wm);
  assert meter.height==93 && meter.width==300;
  assert labels.isEmpty() && answers.isEmpty() && (wm.flags&FLAG_NOT_TOUCHABLE)!=0;
  island.level(.7f);assert meter.invalidations==1 && meter.draw().lines>20;
  island.processing();assert wm.changes==1;inspect(wm);assert meter.draw().lines==2;
  String[] four={"Водитель","Пассажир","Сзади слева","Сзади справа"};
  List<Integer> selected=new ArrayList<>();
  assert island.question("Какое окно открыть?",false,four,selected::add);
  inspect(wm);
  assert (wm.flags&FLAG_NOT_TOUCHABLE)==0 && (wm.flags&FLAG_NOT_TOUCH_MODAL)!=0;
  assert answers.size()==4 && labels.size()==1 && meter.visibility==View.VISIBLE;
  assert meter.draw().lines<3 && ValueAnimator.latest==null;
  for(int i=0;i<four.length;i++)assert four[i].equals(answers.get(i).text);
  assert answers.get(0).parent==answers.get(1).parent && answers.get(1).parent!=answers.get(2).parent;
  View old=answers.get(0),original=meter;
  island.listening();island.level(.8f);inspect(wm);
  assert answers.get(0)==old && meter==original && meter.visibility==View.VISIBLE &&  meter.draw().lines>20;
  assert wm.changes==2;
  assert island.question("Левое или правое?",true,new String[]{"Левое","Правое"},selected::add);
  inspect(wm);assert answers.size()==2 && labels.size()==2;
  old.performClick();assert selected.isEmpty();
  answers.get(1).performClick();answers.get(0).performClick();assert selected.equals(Arrays.asList(1));
  island.processing();inspect(wm);assert labels.isEmpty();
  assert island.message("Готово") && (wm.flags&FLAG_NOT_TOUCHABLE)!=0;
  assert island.question("Какое окно открыть?",false,four,selected::add);
  inspect(wm);answers.get(3).performClick();
  assert selected.equals(Arrays.asList(1,3));
  island.processing();assert (wm.flags&FLAG_NOT_TOUCHABLE)!=0;
  island.result("wheel:off seat:driver:3 ventilation:off","hidden");inspect(wm);
  LinearLayout row=(LinearLayout)wm.root;
  assert !labels.contains("hidden") && labels.contains("Подогрев 3") && labels.contains("Водитель");
  assert labels.contains("Обогрев руля") && labels.contains("Вентиляция") && labels.contains("Выкл.");
  ValueAnimator a=ValueAnimator.latest;
  assert a.getDuration()==240 && row.children.get(0).height==87;
  for(View child:row.children)assert child.alpha>=.7f;
  a.tick(.2f);assert row.children.get(0).alpha==row.children.get(3).alpha;
  a.tick(1);for(View v:row.children){assert v.alpha==1;v.draw();}
  island.result("wheel:on","ok",true);inspect(wm);
  assert labels.contains("Частично") && labels.contains("Обогрев руля");
  island.result("ventilation:3","Включено");
  assert a.cancelled;
  ValueAnimator fan=ValueAnimator.rotor;
  fan.tick(.1f);
  assert row.children.get(0).draw().angle==144;
  island.result("ventilation:1","Включено");
  assert fan.cancelled;
  fan=ValueAnimator.rotor;fan.tick(.1f);
  assert row.children.get(0).draw().angle==72;
  island.result("ventilation:off","Выключено");
  assert fan.cancelled && row.children.get(0).draw().angle==0;
  for(int speed=1;speed<=8;speed++){
   island.result("fan:"+speed,"ok");
   ValueAnimator.rotor.tick(.1f);
   assert row.children.get(0).draw().angle==36*(speed+1);
  }
  Map<String,Number> samples=new HashMap<>();
  samples.put("engine",120);samples.put("climate",18f);samples.put("driver",75);
  island.result("status:engine climate:32 window:driver:25","120 °C",false,samples);
  assert row.children.get(0).draw().tone==0xffff4545;
  assert row.children.get(2).draw().tone==VoiceArt.COOL;
  assert row.children.get(5).draw().pane==30;
  ValueAnimator change=ValueAnimator.latest;
  assert change.getDuration()==480;
  change.tick(.5f);
  assert row.children.get(2).draw().tone==0xfff5f6f7;
  assert row.children.get(5).draw().pane==22;
  change.tick(1);
  assert row.children.get(2).draw().tone==VoiceArt.WARM;
  assert row.children.get(5).draw().pane==14;
  samples.put("passenger",0);
  island.result("window:front:25","ok",false,samples);
  assert row.children.get(0).draw().pane==14;
  island.result("window:driver:0","ok");
  assert row.children.get(0).draw().tone==VoiceArt.COOL && row.children.get(0).draw().pane==6;
  for(int t=-48;t<=143;t++){
   assert VoiceArt.level(true,t)>=0 && VoiceArt.level(true,t)<=1;
   assert (VoiceArt.temperature(true,t)==0xffff4545)==(t>=120);
  }
  island.result("window:driver:25 status:range","Запас хода · 240 км");inspect(wm);
  assert row.children.get(0).draw().pane==14 && labels.equals(Arrays.asList("Запас хода · 240 км"));
  island.result("window:all:25","Выполнено действий · 4");inspect(wm);
  assert row.children.get(0).draw().places==15 && labels.equals(Arrays.asList("Открыто на 25%"));
  island.result("window:front:0","Выполнено действий · 2");inspect(wm);
  assert row.children.get(0).draw().places==3 && labels.equals(Arrays.asList("Окна закрыты"));
  island.result("window:driver:33 window:rear_left:33","Выполнено действий · 2");inspect(wm);
  assert row.children.get(0).draw().places==5 && labels.equals(Arrays.asList("Открыто на 33%"));
  island.result("window:front:100 window:rear:0","hidden");inspect(wm);
  assert row.children.get(2).draw().places==12 && labels.isEmpty();
  island.result("window:all:25 status:range","Запас хода · 340 км");inspect(wm);
  assert labels.equals(Arrays.asList("Запас хода · 340 км"));
  island.result("window:driver:25","Окно водителя · 25%");inspect(wm);
  assert labels.equals(Arrays.asList("Окно водителя · 25%"));
  island.result("seat:driver:3 seat:passenger:3 seat:rear_left:2 seat:rear_right:2 wheel:on","hidden");inspect(wm);
  assert labels.containsAll(Arrays.asList("Спереди","Подогрев 3","Сзади","Подогрев 2","Обогрев руля"));
  assert row.children.get(0).draw().places==3 && row.children.get(3).draw().places==12;
  island.result("climate:23.5 fan:4 seat:rear_left:1","hidden");inspect(wm);
  assert labels.containsAll(Arrays.asList("23,5 °C","Скорость 4","Сзади слева","Подогрев 1"));
  island.result("windshield:on defog:off rear_glass:on","hidden");inspect(wm);
  assert labels.containsAll(Arrays.asList("Лобовое стекло","Обдув лобового","Заднее стекло","Выкл."));
  island.result("status:range wheel:on","Запас хода · 240 км");inspect(wm);
  assert labels.contains("Обогрев руля") && labels.contains("Запас хода · 240 км");
  island.result("recall:2 seat:driver:1","hidden");inspect(wm);
  assert labels.containsAll(Arrays.asList("Профиль кресла 2","Команда принята","Подогрев 1"));
  row.children.get(0).draw();
  assert (wm.flags&FLAG_NOT_TOUCHABLE)!=0;
  assert island.question("Повторите, пожалуйста?",false,new String[0],selected::add);
  island.listening();inspect(wm);
  assert (wm.flags&FLAG_NOT_TOUCHABLE)!=0 && labels.equals(Arrays.asList("Повторите, пожалуйста?"));
  assert answers.isEmpty() && meter.visibility==View.VISIBLE;
  for(String kind:new String[]{"auto:on","recirc:on","recirc:off","hvac:off","direction:feet_glass",
     "direction:feet_face","direction:face","direction:feet","fan:4","ac:on","shade:open","shade:close",
     "spoiler:up","spoiler:down","camera","carplay","status:range","windshield:off","rear_glass:on",
     "trunk:open","trunk:close","roof:open","roof:close","close","check","audio","info","defog:on"}){
   island.result(kind,"ok");row.children.get(0).draw();
  }
  ValueAnimator interrupted=ValueAnimator.latest;
  interrupted.tick(.5f);
  assert row.children.get(0).alpha>.8f && row.children.get(0).alpha<1;
  island.processing();assert interrupted.cancelled && row.children.get(0).alpha==1;
  assert island.question("Выбор",false,new String[]{"А","Б","В"},selected::add);
  inspect(wm);assert answers.size()==3;
  answers.get(2).performClick();assert selected.equals(Arrays.asList(1,3,2));
  View stale=answers.get(2);
  island.handoff();inspect(wm);assert labels.isEmpty() && answers.isEmpty():"handoff must be icon only";
  assert (wm.flags&FLAG_NOT_TOUCHABLE)!=0 && meter instanceof ImageView;
  assert ((ImageView)meter).resource==71 && meter.width==59 && meter.height==59;
  assert row.minHeight==89 && row.alpha==0 && row.scaleX<1 && row.scaleY==row.scaleX;
  ValueAnimator lastPrompt=ValueAnimator.latest;assert lastPrompt.getDuration()==1330;
  lastPrompt.tick(.1f);assert row.alpha>0 && row.alpha<1 && row.scaleX>.91f;
  lastPrompt.tick(.3f);assert row.alpha==1 && row.scaleX==1;
  lastPrompt.tick(.9f);assert row.alpha>0 && row.alpha<1 && row.scaleX<1;
  lastPrompt.tick(1);assert row.alpha==0;
  island.hide();assert lastPrompt.cancelled;stale.performClick();assert selected.size()==3 && wm.root==null;
  assert row.alpha==1 && row.scaleX==1 && row.minHeight==129;
  ValueAnimator.enabled=false;
  island.processing();inspect(wm);assert meter.draw().lines==2;
  assert island.question("Без анимации",false,four,selected::add);
  inspect(wm);assert meter.draw().lines<3;
  island.listening();assert meter.draw().lines>20;
  island.result("window:all:100","Выполнено действий · 4");inspect(wm);
  assert ValueAnimator.latest==lastPrompt && labels.equals(Arrays.asList("Открыто на 100%"));
  assert row.children.get(0).alpha==1 && row.children.get(0).draw().pane==38;
  island.processing();wm.fail=true;
  assert !island.question("Какое окно открыть?",false,four,selected::add) && wm.root==null;
  assert !island.message("Повторите") && wm.root==null;
  System.out.println("VoiceIsland touch, dismissal, meter and result drawing OK");
 }
}
'''
}

with TemporaryDirectory() as work:
    files = []
    for name, body in stubs.items():
        path = Path(work, *name.split('.')).with_suffix('.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f'package {name.rsplit(".", 1)[0]};\n{body}\n', encoding='utf-8')
        files.append(path)
    subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8', '-d', work,
                    root / 'VoiceIsland.java', root / 'VoiceArt.java', root / 'VoiceNluQuestion.java',
                    root / 'VoiceNluWords.java', root / 'VoiceNluData.java', *files], check=True)
    subprocess.run(['java', '-ea', '-cp', work, 'dev.univ.nyanplay.IslandTest'], check=True)
