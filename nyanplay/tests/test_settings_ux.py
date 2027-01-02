"""Exercise production Android gesture, navigation and visibility methods on a host JVM."""
from pathlib import Path
import tempfile
import subprocess

settings=Path('PlaySettings.java').read_text()
cabin=Path('CabinPanel.java').read_text()
def section(src,a,b):
    return src[src.index(a):src.index(b,src.index(a))]

test="""
class Rect {int top;}
class SettingsPage {
 View other=new View();
 LinearLayout rows=new LinearLayout();
 SettingsPage scroll=this;
 void scrollTo(int x,int y){}
 int target;
 void smoothScrollTo(int x,int y){target=y;}
}
class View {
 static final int VISIBLE=0,GONE=8;
 interface OnTouchListener {boolean onTouch(View v,MotionEvent e);}
 int left,clicks,top;
 View parent;
 void getDrawingRect(Rect r){r.top=0;}
 void offsetDescendantRectToMyCoords(View child,Rect r){
  while(child!=this){r.top+=child.top;child=child.parent;}
 }
 boolean visible,enabled=true,lock,pressed;
 void setPressed(boolean state){pressed=state;}
 void setVisibility(int n){visible=n==0;}
 boolean getLocalVisibleRect(Object unused){return visible;}
 boolean performClick(){clicks++;return true;}
 boolean isEnabled(){return enabled;}
 int getLeft(){return left;}
 int getWidth(){return 100;}
 void requestDisallowInterceptTouchEvent(boolean b){lock=b;}
}
class LinearLayout extends View {
 View[] items={new View(),new View(),new View()};
 LinearLayout(){for(int i=0;i<3;i++)items[i].left=5+i*100;}
 int getPaddingLeft(){return 5;}
 int getChildCount(){return 3;}
 View getChildAt(int i){return items[i];}
}
class ViewConfiguration {
 static ViewConfiguration get(PlaySettings screen){return new ViewConfiguration();}
 int getScaledTouchSlop(){return 9;}
}
class MotionEvent {
 static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5;
 final int type,x,y;
 MotionEvent(int type,int x,int y){this.type=type;this.x=x;this.y=y;}
 int getActionMasked(){return type;}
 int getX(){return x;}
 int getY(){return y;}
}
class CabinPanel {
 View body=new View();
 boolean visible;
 Object visibleArea;
 int reads;
 void reload(){reads++;}
"""+section(cabin,'    void resumeIfVisible()', '    void pause()')+"""
}
class PlaySettings extends SettingsPage {
 LinearLayout sourceTrack=new LinearLayout();
 int px(int value){return value;}
"""+section(settings,'    void showSource()', '    void openSoundPermissions()')+"""
 final int MIC=4;
 int page=3,reads,hfpStarts,stops;
 boolean settingsActive=true;
 View btPanel=new View(),mixerPanel=new View();
 SettingsPage[] pages={null,this,null,this,this};
 void readMic(){reads++;}
 void leaveMic(){stops++;}
 void render(){if(page==MIC)enterMic();}
"""+section(settings,'    private int micOrigin=', '        HfpGainService.sync(this);')+"""
        hfpStarts++;
    }
"""+section(settings,'    private void checkMic()', '    private void microphone()')+section(settings,'    private final class OptionDrag','    private void highlight(')+"""
 void test(){
  LinearLayout sourcePanel=new LinearLayout();
  sourceTrack.parent=sourcePanel;sourceTrack.top=68;
  sourcePanel.parent=rows;sourcePanel.top=1250;
  showSource();assert target==1258;
  sourcePanel.top=1120;showSource();assert target==1128;
  LinearLayout track=new LinearLayout();
  OptionDrag drag=new OptionDrag(track);
  View a=track.items[0],b=track.items[1],c=track.items[2];
  for(int n=0;n<1000;n++){
   drag.onTouch(a,new MotionEvent(0,95,20));
   drag.onTouch(a,new MotionEvent(2,106,38));
   drag.onTouch(a,new MotionEvent(1,106,60));
  }
  assert a.clicks+b.clicks+c.clicks==0 && !track.lock && !a.pressed;
  drag.onTouch(b,new MotionEvent(0,42,20));
  drag.onTouch(b,new MotionEvent(1,42,20));
  assert b.clicks==1 && !b.pressed;
  for(int cancel:new int[]{3,5,1}){
   drag.onTouch(a,new MotionEvent(0,50,20));
   drag.onTouch(a,new MotionEvent(2,130,20));
   assert track.lock && b.clicks==1 && c.clicks==0;
   drag.onTouch(a,new MotionEvent(cancel,260,22));
   if(cancel!=1)drag.onTouch(a,new MotionEvent(1,260,22));
   assert !a.pressed && !track.lock && c.clicks==(cancel==1?1:0);
  }
  checkMic();
  assert reads==1 && hfpStarts==0 && mixerPanel.visible && !btPanel.visible;
  closeMicCheck();
  assert page==3 && stops==1 && hfpStarts==0;
  page=MIC;enterMic();checkMic();
  assert reads==2 && hfpStarts==1 && stops==2;
  closeMicCheck();
  assert page==MIC && hfpStarts==2 && btPanel.visible && !mixerPanel.visible;
  CabinPanel cabin=new CabinPanel();
  for(int i=0;i<1000;i++)cabin.resumeIfVisible();
  assert cabin.reads==0;
  cabin.body.visible=true;
  for(int i=0;i<1000;i++)cabin.resumeIfVisible();
  assert cabin.reads==1;
 }
 public static void main(String[] args){new PlaySettings().test();}
}
"""
with tempfile.TemporaryDirectory() as work:
    Path(work,'PlaySettings.java').write_text(test)
    subprocess.run(['javac','PlaySettings.java'],cwd=work,check=True)
    subprocess.run(['java','-ea','PlaySettings'],cwd=work,check=True)
print('OK settings UX: 1000 vertical gestures, tap, one commit on release, cancel, microphone origins, balance 0 hidden / 1 visible, nested source scroll')
