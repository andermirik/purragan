"""Run production ADB settings code with in-memory Android properties only."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
files={
'android/os/SystemProperties':'''
public class SystemProperties {
 public static String service="stopped", saved="", active="", secure="1";
 public static boolean blocked, ignore, unreadable;
 public static int writes;
 public static String get(String key){
   if(unreadable) throw new SecurityException();
   switch(key){
     case "init.svc.adbd":return service;
     case "ro.adb.secure":return secure;
     case "persist.adb.tcp.port":return saved;
     case "service.adb.tcp.port":return active;
     default: throw new AssertionError();
   }
 }
 public static void set(String key,String value){
   assert key.equals("persist.adb.tcp.port");
   writes++;
   if(blocked) throw new SecurityException("private-detail");
   if(!ignore) saved=value;
 }
}''',
'android/content/SharedPreferences':'''
public class SharedPreferences {
 public String old;
 public boolean fail;
 public String getString(String key,String fallback){return old==null?fallback:old;}
 public boolean contains(String key){return old!=null;}
 public Editor edit(){return new Editor();}
 public class Editor {
   String next;
   public Editor putString(String key,String value){next=value;return this;}
   public Editor remove(String key){next=null;return this;}
   public void apply(){old=next;}
   public boolean commit(){if(fail)return false;apply();return true;}
 }
}''',
'android/content/pm/PackageManager':'''
public class PackageManager {
 public static final int GET_PERMISSIONS=4096,PERMISSION_GRANTED=0;
 public static class NameNotFoundException extends Exception {}
 public PackageInfo getPackageInfo(String name,int flags) throws NameNotFoundException {
   assert name.equals("dev.univ.nyanplay") && flags==GET_PERMISSIONS;
   return new PackageInfo();
 }
}''',
'android/content/pm/PackageInfo':'''
public class PackageInfo {
 public String versionName="fixture";
 public String[] requestedPermissions={"android.permission.WRITE_SETTINGS","android.permission.DIAGNOSTIC","custom.other"};
}''',
'android/content/Context':'''
public class Context {
 public String getPackageName(){return "dev.univ.nyanplay";}
 public android.content.pm.PackageManager getPackageManager(){return new android.content.pm.PackageManager();}
 public int checkSelfPermission(String name){return name.endsWith("DIAGNOSTIC")?-1:0;}
 public Object getContentResolver(){return this;}
}''',
'android/provider/Settings':'''
public class Settings {
 public static class Global {
  public static final String ADB_ENABLED="adb_enabled";
  public static int boot=42;
  public static int getInt(Object resolver,String name,int fallback){return name.equals("boot_count")?boot:1;}
 }
 public static class System {public static boolean canWrite(android.content.Context c){return false;}}
}''',
'dev/univ/nyanplay/AdbProbe':'''
class AdbProbe {
 static final String TCP_FAILED="TCP failed";
 static String result=TCP_FAILED;
 static int port;
 static String run(boolean enroll,int p){assert !enroll; port=p; return result;}
}
class LocalWifiService {
 static String last(android.content.Context c){return "wifi status";}
}''',
'dev/univ/nyanplay/StartupTest':'''
import android.content.SharedPreferences;
import static android.os.SystemProperties.*;
public class StartupTest {
 public static void main(String[] args) {
    SharedPreferences prefs=new SharedPreferences();
    for(String previous:new String[]{"","-1","0"}) {
        saved=previous;
        int n=writes;
        AdbStartup start=new AdbStartup(prefs);
        assert start.problem==null && !start.managed;
        assert start.change(prefs).contains("сохранён");
        assert saved.equals("5555") && prefs.old.equals(previous) && writes==n+1;
        start.change(prefs);
        assert writes==n+1;
        secure="0";
        AdbStartup undo=new AdbStartup(prefs);
        assert undo.managed && undo.change(prefs).contains("восстановлена");
        assert saved.equals(previous) && prefs.old==null && writes==n+2;
        secure="1";
    }
    int n=writes;
    for(String external:new String[]{"5555","5589"}) {
        saved=external;
        new AdbStartup(prefs).change(prefs);
        assert writes==n && prefs.old==null && AdbStartup.currentPort()==Integer.parseInt(external);
    }
    active="5566";
    assert AdbStartup.currentPort()==5566;
    active=""; saved="";
    for(String auth:new String[]{"0","","1"}) {
      secure=auth;
      AdbStartup start=new AdbStartup(prefs);
      assert start.problem==null && start.change(prefs).contains("сохранён");
      assert saved.equals("5555");
      assert new AdbStartup(prefs).change(prefs).contains("восстановлена");
      assert saved.isEmpty();
    }
    n=writes;
    AdbStartup stale=new AdbStartup(prefs);
    saved="5589";
    stale.change(prefs);
    assert writes==n;
    saved="";
    secure="1"; unreadable=true;
    assert new AdbStartup(prefs).problem!=null && AdbStartup.currentPort()==5555;
    unreadable=false; prefs.fail=true;
    new AdbStartup(prefs).change(prefs);
    assert writes==n;
    prefs.fail=false; blocked=true;
    String refused=new AdbStartup(prefs).change(prefs);
    assert refused.contains("SecurityException") && !refused.contains("private-detail");
    android.content.Context context=new android.content.Context();
    SharedPreferences history=new SharedPreferences();
    AdbReport.remember(context,history,false,refused);
    android.provider.Settings.Global.boot=43;
    int before=writes;
    String report=AdbReport.collect(context,history);
    assert report.contains("загрузка 42") && report.contains("загрузка 43") && report.contains("SecurityException");
    assert report.contains("Служба ADB остановлена") && report.contains("Да   WRITE_SETTINGS");
    assert report.contains("Нет   DIAGNOSTIC") && report.contains("Да   custom.other");
    assert report.contains("настроек — нет доступа") && report.contains("wifi status");
    service="running"; saved="5589"; active="5566";
    assert AdbReport.collect(context,history).contains("но TCP недоступен") && AdbProbe.port==5566;
    saved=""; active="";
    assert AdbReport.collect(context,history).contains("Порт не виден");
    unreadable=true;
    AdbProbe.result="key accepted";
    report=AdbReport.collect(context,history);
    assert report.contains("key accepted") && report.contains("Нет   DIAGNOSTIC") && AdbProbe.port==5555;
    assert !report.contains("Служба ADB остановлена") && writes==before;
    unreadable=false;
    System.out.println("OK read-only report: denied writes, boot history, permissions, service, ports, restricted reads");
    assert prefs.old==null && saved.isEmpty();
    blocked=false; ignore=true;
    assert new AdbStartup(prefs).change(prefs).contains("не приняло");
    assert prefs.old==null && saved.isEmpty();
    System.out.println("OK ADB port: save, restore, ownership, changed settings, auth, refusal, readback, precedence");
 }
}'''
}
with TemporaryDirectory() as tmp:
    for name,body in files.items():
        path=Path(tmp,name+'.java')
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    subprocess.run([tools/'javac','-d',tmp,*Path(tmp).rglob('*.java'),root/'AdbStartup.java',root/'AdbReport.java'],check=True)
    subprocess.run([tools/'java','-ea','-cp',tmp,'dev.univ.nyanplay.StartupTest'],check=True)
