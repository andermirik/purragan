"""The production drag handler inside a scrolling settings page."""
from pathlib import Path
import tempfile,subprocess
src=Path('EqCurve.java').read_text()
method=src[src.index('    @Override public boolean onTouchEvent'):src.index('    @Override protected void onDraw')]
test="""
interface Touch {boolean onTouchEvent(MotionEvent event);}
class MotionEvent {
 static final int ACTION_DOWN=0,ACTION_MOVE=1,ACTION_UP=2,ACTION_CANCEL=3;
 int type;float x,y;
 MotionEvent(int t,float a,float b){type=t;x=a;y=b;}
 int getActionMasked(){return type;}
 float getX(){return x;}float getY(){return y;}
}
class Drag implements Touch {
 boolean known=true,locked,pro;
 int selected=-1;
 int getHeight(){return 272;}
 void focusBand(int index){selected=index;}
 int drag=-1,count=3,limit=7,changes;
 float unit=10,middle=100,offset;
 float[] x={100,300,500};
 int[] levels={0,0,0};
 Drag change=this;
 void step(int i,int n){levels[i]=n;changes++;}
 void invalidate(){}
 boolean isEnabled(){return true;}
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
  onTouchEvent(new MotionEvent(2,102,100));assert !locked && changes==2;
  assert selected==-1;
  pro=true;count=10;limit=24;levels=new int[count];x=new float[count];
  for(int i=0;i<count;i++)x[i]=102+i*77;
  for(int i=0;i<count;i++){
   assert onTouchEvent(new MotionEvent(0,x[i],214));
   assert selected==i && drag==-1 && !locked;
   assert onTouchEvent(new MotionEvent(1,x[i],180));
   assert onTouchEvent(new MotionEvent(2,x[i],180));
   assert changes==2 && levels[i]==0 && selected==i;
  }
  assert !onTouchEvent(new MotionEvent(0,x[2],255));
  assert onTouchEvent(new MotionEvent(0,x[2],100));
  assert locked && selected==2;
  onTouchEvent(new MotionEvent(1,x[3],80));
  onTouchEvent(new MotionEvent(2,x[3],80));
  assert levels[2]==2 && levels[3]==0 && selected==2 && !locked;
  known=false;assert !onTouchEvent(new MotionEvent(0,100,100));
 }
 public static void main(String[] args){new Drag().run();}
}
"""
with tempfile.TemporaryDirectory() as work:
    Path(work,'Drag.java').write_text(test)
    subprocess.run(['javac','Drag.java'],cwd=work,check=True)
    subprocess.run(['java','-ea','Drag'],cwd=work,check=True)
print('OK EQ gestures: scroll vs handle, ten listening hints without edits, no jump on tap, bounds, release, cancellation')
