"""Run PlaySettings.onBackPressed against stand-ins for the Android activity stack."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess, os

root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
jar=root.parents[1]/'carplay-test/build/android-9/android.jar'
files={
'dev/univ/nyanplay/InternetSession':'class InternetSession {static boolean held;static boolean active(android.content.Context c){return held;}}',
'android/content/Intent':'''
public class Intent {
 public static final int FLAG_ACTIVITY_CLEAR_TOP=1;
 public String target;
 java.util.Map<String,Object> extras=new java.util.HashMap<>();
 public Intent(){}
 public Intent(Context c,Class<?> k){target=k.getName();}
 public Intent setClassName(String pkg,String name){target=name;return this;}
 public Intent addFlags(int flags){return this;}
 public Intent putExtra(String k,int v){extras.put(k,v);return this;}
 public int getIntExtra(String k,int v){return (Integer)extras.getOrDefault(k,v);}
 public Intent putExtra(String k,boolean v){extras.put(k,v);return this;}
 public Intent putExtra(String k,String v){extras.put(k,v);return this;}
 public boolean getBooleanExtra(String k,boolean v){return (Boolean)extras.getOrDefault(k,v);}
 public String getStringExtra(String k){return (String)extras.get(k);}
}''',
'android/content/Context':'''
public class Context {
 public static final int MODE_PRIVATE=0;
 public java.util.Map<String,Boolean> bools=new java.util.HashMap<>();
 public java.util.Map<String,Integer> ints=new java.util.HashMap<>();
 public SharedPreferences getSharedPreferences(String name,int mode){return new SharedPreferences(){
   public boolean getBoolean(String k,boolean v){return bools.getOrDefault(k,v);}
   public int getInt(String k,int v){return ints.getOrDefault(k,v);}
 };}
}''',
'android/content/SharedPreferences':'''
public interface SharedPreferences {int getInt(String k,int v);boolean getBoolean(String k,boolean v);}''',
'android/app/Activity':'''
import android.content.*;
public class Activity extends Context {
 public Intent incoming=new Intent(), launched;
 public boolean finished;
 public Intent getIntent(){return incoming;}
 public void startActivity(Intent i){assert launched==null;launched=i;}
 public void finish(){finished=true;}
}''',
'dev/univ/nyanplay/ReturnTest':'''
public class ReturnTest {
 public static void main(String[] args) {
    for(int bits=0;bits<256;bits++) {
        PlaySettings screen=new PlaySettings();
        boolean phone=(bits&1)!=0, network=(bits&2)!=0, audio=(bits&4)!=0, join=(bits&8)!=0;
        screen.incoming.putExtra("from_carplay",true).putExtra("iphone_hotspot_test",phone)
            .putExtra("auto_wifi",true).putExtra("audio_route","carplay");
        screen.bools.put("bt_on_open",(bits&128)!=0);
        screen.bools.put("boot",(bits&16)!=0);
        screen.bools.put("iphone_hotspot_test",phone^network);
        screen.bools.put("wifi_audio",!audio);
        screen.bools.put("carplay_voice",false);
        screen.bools.put("auto_wifi",!join);
        int dock=(bits&32)==0?2:3, fps=(bits&64)==0?60:30;
        screen.incoming.putExtra("dock",2).putExtra("fps",60);
        screen.ints.put("dock",dock);
        screen.ints.put("fps",fps);
        screen.onBackPressed();
        assert screen.finished;
        if(network) assert screen.launched.target.equals("dev.univ.nyanplay.MainActivity");
        else if(audio||join||dock!=2||fps!=60||(bits&128)!=0) {
            assert screen.launched.getBooleanExtra("bt_on_open",false)==((bits&128)!=0);
            assert screen.launched.getIntExtra("dock",-1)==dock;
            assert screen.launched.getIntExtra("fps",-1)==fps;
            assert screen.launched.target.equals("dev.fio.livi.LiviActivity");
            assert screen.launched.getStringExtra("audio_route").equals(audio?"bluetooth":"carplay");
            assert screen.launched.getBooleanExtra("auto_wifi",false)==!join;
        } else assert screen.launched==null;
    }
    for(String old:new String[]{"bluetooth","hybrid","carplay"}) {
        for(String route:new String[]{"bluetooth","hybrid","carplay"}) {
            PlaySettings test=new PlaySettings();
            test.incoming.putExtra("from_carplay",true).putExtra("audio_route",old);
            test.bools.put("wifi_audio",route.equals("carplay"));
            test.bools.put("carplay_voice",route.equals("hybrid"));
            test.onBackPressed();
            if(old.equals(route)) assert test.launched==null;
            else assert test.launched.getStringExtra("audio_route").equals(route);
        }
    }
    InternetSession.held=true;
    for(String source:new String[]{"from_carplay","from_home"}) {
        PlaySettings held=new PlaySettings();held.incoming.putExtra(source,true).putExtra("audio_route","different");
        held.onBackPressed();assert held.finished && held.launched==null;
    }
    InternetSession.held=false;
    PlaySettings fresh=new PlaySettings();
    assert PlaySettings.audioRoute(fresh).equals("bluetooth"):"default iPhone audio";
    assert "bluetooth".equals(PlaySettings.receiverOptions(fresh,new android.content.Intent()).getStringExtra("audio_route"));
    fresh.bools.put("carplay_voice",true);
    assert "hybrid".equals(PlaySettings.receiverOptions(fresh,new android.content.Intent()).getStringExtra("audio_route"));
    fresh.bools.put("wifi_audio",true);
    assert "carplay".equals(PlaySettings.receiverOptions(fresh,new android.content.Intent()).getStringExtra("audio_route"));
    fresh.bools.clear();
    assert PlaySettings.boot(fresh) && PlaySettings.localWifi(fresh);
    assert !PlaySettings.receiverOptions(fresh,new android.content.Intent()).getBooleanExtra("bt_on_open",true);
    assert fresh.bools.isEmpty() && fresh.ints.isEmpty();
    for(int dock:new int[]{0,1,2,3,7})for(int fps:new int[]{0,30,60,45}){
        if(dock!=0)fresh.ints.put("dock",dock);else fresh.ints.remove("dock");
        if(fps!=0)fresh.ints.put("fps",fps);else fresh.ints.remove("fps");
        android.content.Intent out=PlaySettings.receiverOptions(fresh,new android.content.Intent());
        assert out.getIntExtra("dock",-1)==(dock==1||dock==3?dock:2):"side panel";
        assert out.getIntExtra("fps",-1)==(fps==30?30:60):"frame rate";
    }
    fresh.ints.put("dock",0);fresh.ints.put("fps",0);
    android.content.Intent old=PlaySettings.receiverOptions(fresh,new android.content.Intent());
    assert old.getIntExtra("dock",0)==2 && old.getIntExtra("fps",0)==60;
    android.content.Intent service=PlaySettings.receiverOptions(fresh,new android.content.Intent().putExtra("original_ui",true));
    assert service.getIntExtra("dock",-1)==0 && service.getIntExtra("fps",-1)==0;
    fresh.incoming=old.putExtra("from_carplay",true);fresh.onBackPressed();assert fresh.launched==null;
    PlaySettings legacy=new PlaySettings();
    legacy.incoming=service.putExtra("from_carplay",true).putExtra("original_ui",false);
    legacy.onBackPressed();
    assert legacy.launched.getIntExtra("dock",0)==2 && legacy.launched.getIntExtra("fps",0)==60;
    fresh.bools.put("boot",false);fresh.bools.put("local_wifi",false);
    fresh.bools.put("wifi_audio",false);fresh.bools.put("carplay_voice",false);
    assert !PlaySettings.boot(fresh) && !PlaySettings.localWifi(fresh);
    assert PlaySettings.audioRoute(fresh).equals("bluetooth");
    fresh.bools.put("wifi_audio",true);
    assert PlaySettings.audioRoute(fresh).equals("carplay");
    PlaySettings home=new PlaySettings();
    home.incoming.putExtra("from_home",true);
    home.onBackPressed();
    assert home.finished && home.launched.target.equals("dev.univ.nyanplay.MainActivity");
    System.out.println("OK 256 CarPlay return combinations + 9 audio transitions + first-run defaults + saved choices + home");
 }
}'''
}
with TemporaryDirectory() as tmp:
    folder=Path(tmp)
    for name,body in files.items():
        path=folder/(name+'.java')
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    cp=os.pathsep.join(map(str,[folder,root/'build/classes',jar]))
    subprocess.run([tools/'javac','-cp',cp,'-d',folder,*folder.rglob('*.java')],check=True)
    subprocess.run([tools/'java','-ea','-cp',cp,'dev.univ.nyanplay.ReturnTest'],check=True)
