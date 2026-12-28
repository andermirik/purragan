"""The production drag handler inside a scrolling settings page."""
from pathlib import Path
import tempfile,subprocess
src=Path('EqCurve.java').read_text()
method=src[src.index('    void levels(int[] steps'):src.index('    @Override protected void onDraw')]
access=src[src.index('    private int accessibleBand;'):src.index('    private int px(')]
access+=src[src.index('    void context('):src.index('    private boolean known;')]
test="""
package dev.univ.nyanplay;
class Plot {boolean signal,joined;}
interface Touch {boolean onTouchEvent(MotionEvent event);}
class MotionEvent {
 static final int ACTION_DOWN=0,ACTION_MOVE=1,ACTION_UP=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5;
 int type;float x,y;
 MotionEvent(int t,float a,float b){type=t;x=a;y=b;}
 int getActionMasked(){return type;}
 float getX(){return x;}float getY(){return y;}
}
class AccessibilityNodeInfo {
 static final int ACTION_CLICK=16,ACTION_SCROLL_FORWARD=4096,ACTION_SCROLL_BACKWARD=8192;
 static final String ACTION_ARGUMENT_PROGRESS_VALUE="level";
 final java.util.Set<Integer> actions=new java.util.HashSet<>();
 String description;
 RangeInfo range;
 void setClassName(String name){}
 void setClickable(boolean value){}
 void setContentDescription(String message){description=message;}
 void setRangeInfo(RangeInfo info){range=info;}
 void addAction(AccessibilityAction action){actions.add(action.id);}
}
class RangeInfo {
 static final int RANGE_TYPE_FLOAT=1,RANGE_TYPE_INT=0;
 float min,max,current;
 static RangeInfo obtain(int type,float min,float max,float current){
  RangeInfo r=new RangeInfo();r.min=min;r.max=max;r.current=current;return r;
 }
}
class AccessibilityAction {
 static final AccessibilityAction ACTION_SET_PROGRESS=new AccessibilityAction(16908349,null);
 static final AccessibilityAction ACTION_SCROLL_FORWARD=new AccessibilityAction(4096,null);
 static final AccessibilityAction ACTION_SCROLL_BACKWARD=new AccessibilityAction(8192,null);
 int id;
 AccessibilityAction(int code,String label){id=code;}
 int getId(){return id;}
}
class Bundle {
 float value;
 float getFloat(String key,float fallback){return value;}
}
class Parent { public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo n){} public boolean performAccessibilityAction(int action,Bundle args){return false;}}
class Drag extends Parent implements Touch {
 static final String[] NAMES={"Бас","Середина","Верх"};
 boolean enabled=true;
 void announceForAccessibility(String message){accessibility=message;}
 boolean known=true,locked,pro;
 int selected=-1,start,changed=-1,previous,events;
 boolean deferred,replacing,boosted;
 Plot plot=new Plot();
 static final String GUIDE="hint";
 static final ProEq.Band[] BANDS=ProEq.Band.values();
 Runnable onCompare=()->events++;
 boolean comparing(){return drag>=0 && levels[drag]!=start && !deferred;}
 String accessibility;
 void setContentDescription(String message){accessibility=message;}
 String[] values=new String[10];
 int getHeight(){return 272;}
 int drag=-1,count=3,limit=7,changes;
 float unit=10,middle=100,offset;
 float[] x={100,300,500};
 int[] levels={0,0,0};
 Drag change=this;
 void setEnabled(boolean ready){enabled=ready;}
 void setAlpha(float alpha){}
 void clearSpectrum(){}
 void step(int i,int n){levels[i]=n;changes++;if(pro)levels(levels.clone(),true);}
 void invalidate(){}
 boolean isEnabled(){return enabled;}
 boolean focused;
 boolean isAccessibilityFocused(){return focused;}
 AccessibilityNodeInfo node(){
  AccessibilityNodeInfo n=new AccessibilityNodeInfo();
  onInitializeAccessibilityNodeInfo(n);
  return n;
 }
"""+access+"""
 int px(int v){return v;}
 Drag getParent(){return this;}
 void requestDisallowInterceptTouchEvent(boolean lock){locked=lock;}
"""+method+"""
 void run(){
  assert !onTouchEvent(new MotionEvent(0,200,100));
  assert !onTouchEvent(new MotionEvent(0,300,30));
  assert changes==0&&!locked;
  assert onTouchEvent(new MotionEvent(0,305,115));assert locked && changes==0;
  onTouchEvent(new MotionEvent(1,305,95));assert levels[1]==2;
  onTouchEvent(new MotionEvent(1,505,-60));assert levels[1]==7&&levels[2]==0;
  onTouchEvent(new MotionEvent(3,305,100));assert !locked && drag==-1;
  assert onTouchEvent(new MotionEvent(0,102,100));
  onTouchEvent(new MotionEvent(2,102,100));assert !locked && changes==0 && levels[1]==0;
  onTouchEvent(new MotionEvent(0,100,100));
  for(int n=0;n<1000;n++)onTouchEvent(new MotionEvent(1,100,40+n%50));
  assert changes==0;
  onTouchEvent(new MotionEvent(2,100,60));assert changes==1 && levels[0]==4;
  assert selected==-1;
  pro=true;count=10;limit=24;levels=new int[count];x=new float[count];
  for(int i=0;i<count;i++)x[i]=102+i*77;
  for(int i=0;i<count;i++){
   assert onTouchEvent(new MotionEvent(0,x[i],214));
   assert selected==i && drag==-1 && !locked;
   assert onTouchEvent(new MotionEvent(1,x[i],180));
   assert onTouchEvent(new MotionEvent(2,x[i],180));
   assert changes==1 && levels[i]==0 && selected==i;
  }
  onTouchEvent(new MotionEvent(0,x[2],100));
  onTouchEvent(new MotionEvent(1,x[2],20));
  onTouchEvent(new MotionEvent(5,x[5],100));
  onTouchEvent(new MotionEvent(2,x[5],20));
  assert changes==1 && levels[2]==0 && !locked;
  assert !onTouchEvent(new MotionEvent(0,x[2],255));
  assert onTouchEvent(new MotionEvent(0,x[2],100));
  assert locked && selected==2;
  onTouchEvent(new MotionEvent(1,x[3],80));
  onTouchEvent(new MotionEvent(2,x[3],80));
  assert levels[2]==2 && levels[3]==0 && selected==2 && !locked;
  assert changed==2 && previous==0;
  int written=changes;
  onTouchEvent(new MotionEvent(0,x[2],80));
  onTouchEvent(new MotionEvent(2,x[2],80));
  assert changes==written && levels[2]==2 && changed==-1;
  int before=events;
  onTouchEvent(new MotionEvent(0,x[2],80));
  onTouchEvent(new MotionEvent(1,x[2],70));
  onTouchEvent(new MotionEvent(3,x[2],70));
  assert events==before+2 && changed==-1 && changes==written && levels[2]==2;
  replacing=true;
  onTouchEvent(new MotionEvent(0,x[2],80));
  onTouchEvent(new MotionEvent(1,x[2],-10));
  assert levels[2]==11 && !new ProEq(levels).highBoost();
  onTouchEvent(new MotionEvent(1,x[2],-20));
  assert description().contains("заменишь");
  boosted=new ProEq(levels).highBoost();
  onTouchEvent(new MotionEvent(2,x[2],-20));
  assert levels[2]==12 && description().contains("искажения") && accessibility.equals(description());
  levels(levels.clone(),true);
  assert description().contains("искажения") && !description().contains("→");
  boosted=replacing=false;
  plot.joined=true;
  for(int i=0;i<2;i++){
   plot.signal=true;
   onTouchEvent(new MotionEvent(0,x[i],242));
   assert caption.contains("Общий замер") && caption.contains(BANDS[i].hint) && accessibility.equals(caption);
   hintSize=19;
   redraw();assert hintSize==19;
   plot.signal=false;
   redraw();assert hintSize==0 && !caption.contains("Общий замер") && caption.contains(BANDS[i].hint);
  }
  known=false;assert !onTouchEvent(new MotionEvent(0,100,100));
 }
 void talkback(){
  int next=AccessibilityNodeInfo.ACTION_CLICK,up=AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
  int down=AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,set=AccessibilityAction.ACTION_SET_PROGRESS.getId();
  focused=true;
  levels(levels,true);
  assert node().description.startsWith("Бас") && node().range.max==7;
  assert performAccessibilityAction(next,null) && performAccessibilityAction(next,null);
  assert changes==0 && accessibility.startsWith("Верх") && node().description.equals(accessibility);
  for(int n=0;n<2;n++){
   assert performAccessibilityAction(up,null);
   levels(levels,false);assert !performAccessibilityAction(up,null) && node().actions.isEmpty();
   levels(levels.clone(),true);
  }
  assert levels[2]==2 && levels[0]==0 && changes==2;
  assert node().description.equals("Верх, +2") && accessibility.equals(node().description);
  assert performAccessibilityAction(next,null) && accessibleBand==0;
  pro=true;count=10;limit=24;levels=new int[count];levels(levels,true);
  context(false,true,false);
  assert node().description.contains("заменит профиль") && accessibility.equals(node().description);
  context(true,false,false);
  assert node().description.contains("после Super Race") && !accessibility.contains("заменит");
  assert performAccessibilityAction(next,null) && node().description.equals(accessibility);
  for(int n=1;n<count;n++)assert performAccessibilityAction(next,null);
  assert changes==2 && accessibleBand==0;
  context(false,false,false);
  Bundle data=new Bundle();data.value=5.5f;
  context(false,true,false);
  assert performAccessibilityAction(set,data) && levels[0]==11;
  assert node().description.contains("заменит профиль") && !node().description.contains("искажения");
  assert performAccessibilityAction(up,null) && levels[0]==12;
  context(false,true,new ProEq(levels).highBoost());
  assert node().description.contains("заменит профиль") && node().description.contains("искажения");
  context(true,false,new ProEq(levels).highBoost());
  assert node().description.contains("после Super Race") && node().description.contains("искажения");
  data.value=11.5f;
  assert performAccessibilityAction(set,data) && levels[0]==23;
  assert performAccessibilityAction(up,null) && levels[0]==24;
  context(false,false,new ProEq(levels).highBoost());
  assert node().description.contains("искажения") && node().description.equals(accessibility);
  assert !node().actions.contains(up) && node().actions.contains(down) && node().range.current==12;
  assert !performAccessibilityAction(up,null) && performAccessibilityAction(down,null);
  data.value=-12;assert performAccessibilityAction(set,data);
  context(false,false,new ProEq(levels).highBoost());
  assert !node().actions.contains(down) && node().actions.contains(up) && node().range.current==-12;
  assert !node().description.contains("искажения");
  data.value=Float.NaN;assert !performAccessibilityAction(set,data);
  drag=0;assert !performAccessibilityAction(up,null);
  drag=-1;known=false;assert !performAccessibilityAction(down,null);
  assert changes==8;
 }
 public static void main(String[] args){new Drag().run();new Drag().talkback();}
}
"""
with tempfile.TemporaryDirectory() as work:
    seek=Path(work,'SeekBar.java')
    seek.write_text('package android.widget; public class SeekBar {}')
    Path(work,'Drag.java').write_text(test)
    subprocess.run(['javac','-d',work,'ProEq.java',seek,Path(work,'Drag.java')],check=True)
    subprocess.run(['java','-ea','dev.univ.nyanplay.Drag'],cwd=work,check=True)
print('OK EQ gestures: scroll vs handle, ten listening hints without edits, no jump on tap, bounds, release, cancellation, accessible changes and refresh')
