"""Run production UI transitions and Wi-Fi persistence with in-memory Android doubles."""
from pathlib import Path
import tempfile
import subprocess

def method(path, start, end):
    source = Path(path + '.java').read_text()
    i = source.index(start)
    return source[i:source.index(end, i)]

panel = 'UpdateActivity'
source = """
class Recovery {
    boolean installing,offline,loading;
    static class View {
        static int VISIBLE=0,GONE=8;
        boolean enabled; int visibility;
        void setEnabled(boolean v){enabled=v;}
        boolean isEnabled(){return enabled;}
        void setAlpha(float v){}
        void setVisibility(int v){visibility=v;}
        void removeAllViews(){}
        void setText(String s){}
    }
    static class Activity {static final int RESULT_OK=-1;}
    static class PackageInfo {String versionName="1";}
    final View sync=new View(),progress=new View(),rows=new View(),status=new View();
    final PackageInfo own=new PackageInfo();
    Object catalog; void show(Object o,boolean stale){}
    void install(String s,PackageInfo p){}
    void button(String text,Runnable r){}
    static class SharedPreferences {
        java.util.Map<String,Boolean> map=new java.util.HashMap<>();
        boolean success;
        boolean getBoolean(String k,boolean fallback){return map.getOrDefault(k,fallback);}
        SharedPreferences edit(){return this;}
        SharedPreferences putBoolean(String k,boolean v){map.put(k,v);return this;}
        boolean commit(){return success;}
        void apply(){}
    }
""" + method(panel,'private void busy(', 'private static final String API') + method(
    panel,'private void ready(', 'private void install(') + method(
    panel,'void result(int result)', '\n}') + method(
    'PlaySettings','static boolean saveMode(', 'private void applyMode(') + """
    public static void main(String[] args) {
        Recovery r=new Recovery();
        r.offline=true;r.busy(true);assert r.installing && !r.sync.enabled;
        r.ready("",r.own);
        assert !r.installing && !r.offline && r.sync.enabled && r.progress.visibility==8;
        for(int result:new int[]{0,-1}) {
            r.busy(true);r.result(result);
            assert !r.installing && r.sync.enabled;
        }
        SharedPreferences prefs=new SharedPreferences();
        assert !saveMode(prefs,2);
        assert !prefs.map.get("iphone_hotspot_test") && prefs.map.get("local_wifi");
        prefs.success=true;assert saveMode(prefs,2);
        prefs.success=false;assert !saveMode(prefs,0);
        assert prefs.map.get("iphone_hotspot_test") && !prefs.map.get("local_wifi");
        System.out.println("OK prepared APK, cancellation, retry and Wi-Fi rollback");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path=Path(tmp)/'Recovery.java'
    path.write_text(source)
    subprocess.run(['javac','-d',tmp,path],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'Recovery'],check=True)
