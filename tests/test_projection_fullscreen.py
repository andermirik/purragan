"""Run the receiver's actual system-bar logic with Android 9 and modern API doubles."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
src = (root/'LIVI-main/android/app/src/main/java/dev/fio/livi/LiviActivity.java').read_text()
method = src[src.index('    private void applyKiosk()'):src.index('    private void exit(boolean')]
test = '''
class BarsTest {
 static class Build {
  static class VERSION {static int SDK_INT;}
  static class VERSION_CODES {static final int R=30;}
 }
 static class View {
  static final int SYSTEM_UI_FLAG_IMMERSIVE_STICKY=4096, SYSTEM_UI_FLAG_FULLSCREEN=4,
   SYSTEM_UI_FLAG_HIDE_NAVIGATION=2, SYSTEM_UI_FLAG_LAYOUT_STABLE=256,
   SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN=1024, SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION=512;
  int flags;
  void setSystemUiVisibility(int value){flags=value;}
 }
 static class WindowInsets {static class Type {static int systemBars(){return 7;}}}
 static class WindowInsetsController {
  static final int BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE=2;
  boolean hidden;
  void setSystemBarsBehavior(int value){assert value==2;}
  void hide(int mask){assert mask==7;hidden=true;}
  void show(int mask){assert mask==7;hidden=false;}
 }
 final View view=new View();
 final WindowInsetsController bars=new WindowInsetsController();
 boolean kiosk,original;
 BarsTest getWindow(){return this;}
 View getDecorView(){return view;}
 WindowInsetsController getInsetsController(){return bars;}
''' + method + '''
 public static void main(String[] args) {
  BarsTest activity=new BarsTest();
  for(int api:new int[]{28,30,36}) {
   Build.VERSION.SDK_INT=api;
   for(boolean kiosk:new boolean[]{false,true}) {
    activity.kiosk=kiosk;
    for(boolean original:new boolean[]{false,true,false}) {
     activity.original=original;
     activity.applyKiosk();
     if(api<30)assert activity.view.flags==(original?(kiosk?0x1006:0):0x1706);
     else assert activity.bars.hidden==(!original || kiosk);
     assert activity.kiosk==kiosk;
    }
   }
  }
 }
}
'''
with TemporaryDirectory() as tmp:
    path = Path(tmp)/'BarsTest.java'
    path.write_text(test)
    subprocess.run(['/opt/homebrew/opt/openjdk/bin/java','-ea',path],check=True)
