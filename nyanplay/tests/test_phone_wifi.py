"""Execute PhoneWifi and BootReceiver with deterministic API 28 doubles."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
src = root.parent/'LIVI-main/android/app/src/main/java/dev/fio/livi'
java = Path('/opt/homebrew/opt/openjdk/bin')
files = {
'android/content/SharedPreferences': '''
public class SharedPreferences {
    public int id=-1; public boolean changed;
    public int getInt(String key,int fallback){return id;}
    public boolean getBoolean(String key,boolean fallback){return changed;}
    public SharedPreferences edit(){return this;}
    public SharedPreferences putInt(String k,int x){id=x;return this;}
    public SharedPreferences putBoolean(String k,boolean x){changed=x;return this;}
    public void apply(){}
}''',
'android/net/wifi/WifiConfiguration': '''
public class WifiConfiguration {
    public int networkId=-1;
    public String SSID,preSharedKey;
    public java.util.BitSet allowedKeyManagement=new java.util.BitSet();
    public static class KeyMgmt {public static int WPA_PSK=1;}
}''',
'android/net/wifi/WifiManager': '''
public class WifiManager {
    public java.util.List<WifiConfiguration> list=new java.util.ArrayList<>();
    public int add,update,enable;
    public boolean reject;
    public java.util.List<WifiConfiguration> getConfiguredNetworks(){return list;}
    public int addNetwork(WifiConfiguration c){
        add++; if(reject)return -1;
        list.add(c); c.networkId=9; return 9;
    }
    public int updateNetwork(WifiConfiguration c){update++;return reject?-1:c.networkId;}
    public boolean enableNetwork(int id,boolean only){assert only&&id==9;enable++;return !reject;}
}''',
'android/content/Context': '''public class Context {
    public int launches,tethers,services,watches; public boolean denyService,denyActivity;
    public void startForegroundService(Intent i){services++;}
    public Context getApplicationContext(){return this;}
    public Object getContentResolver(){return this;}
    public void startActivity(Intent i){assert i.flags==1;launches++;if(denyActivity)throw new SecurityException();}
}''',
'android/content/Intent': '''public class Intent {
    public static String ACTION_BOOT_COMPLETED="boot",ACTION_MY_PACKAGE_REPLACED="replaced";
    public static int FLAG_ACTIVITY_NEW_TASK=1;
    public boolean getBooleanExtra(String key,boolean def){return def;}
    public int flags; public String action=ACTION_BOOT_COMPLETED;
    public Intent(Context c,Class<?> k){}
    public Intent putExtra(String name,boolean value){assert name.equals("boot") && value;return this;}
    public Intent addFlags(int f){flags=f;return this;}
    public String getAction(){return action;} public Intent setAction(String value){action=value;return this;}
}''',
'android/content/BroadcastReceiver': '''public abstract class BroadcastReceiver {
    public abstract void onReceive(Context c,Intent i);
    public static class PendingResult {public void finish(){}}
    public PendingResult goAsync(){return new PendingResult();}
}''',
'android/os/Build':'public class Build {public static class VERSION {public static int SDK_INT=28;}}',
'android/os/Handler':'public class Handler {public Handler(Looper l){} public void postDelayed(Runnable r,int t){r.run();} public void removeCallbacks(Runnable r){}}',
'android/os/Looper':'public class Looper {public static Looper getMainLooper(){return null;}}',
'android/util/Log':'public class Log {public static void i(String k,String s){}}',
'android/provider/Settings':'''public class Settings {
    public static class Global {public static String state="invalid"; public static String getString(Object o,String k){return state;}}
    public static class System {public static boolean canWrite(Object o){return true;}}
}''',
'dev/univ/nyanplay/BootTest':'''
import android.content.*;
class InternetSession {static boolean held;static boolean active(Context c){return held;}static void request(Context c,boolean enter,boolean open){assert !enter;assert open==PlaySettings.boot;c.services++;}}
class BluetoothEqService {static String BOOT="boot",WAKE="wake";static void sync(Context c,boolean wake,String reason){}}
class HfpGainService {static boolean refresh;static void sync(Context c,boolean wake){refresh=wake;}}
class IsgMemory {static int calls;static void sync(Context c){calls++;}}
class SuperRaceService {static int calls;static void sync(Context c){calls++;}}
class MainActivity {static boolean hotspot(){return false;}}
class LocalWifiService {static String note; static void bootNote(Context c,String status){note=status;} static void boot(Context c){c.services++;if(c.denyService)throw new SecurityException();} static void watch(Context c){c.watches++;}}
class PlaySettings {
    static boolean local;
    static boolean localWifi(Context c){return local;}
    static boolean phone, boot;
    static boolean phoneHotspotTest(Context c){return phone;}
    static boolean boot(Context c){return boot;}
}
class TetherRequest {static void start(Context c,android.os.Handler h,Runnable r){c.tethers++;}}
public class BootTest {
    public static void main(String[] args) {
        BootReceiver receiver=new BootReceiver();
        for(String action:new String[]{Intent.ACTION_BOOT_COMPLETED,BootReceiver.ACTION_BOOT_HU})
        for(boolean phone:new boolean[]{false,true}) for(boolean boot:new boolean[]{false,true})
        for(boolean local:new boolean[]{false,true}) for(boolean wired:new boolean[]{false,true}) {
            Context c=new Context();
            SuperRaceService.calls=0;IsgMemory.calls=0;HfpGainService.refresh=false;
            android.provider.Settings.Global.state=wired?"active":"invalid";
            PlaySettings.local=local; PlaySettings.phone=phone; PlaySettings.boot=boot;
            receiver.onReceive(c,new Intent(c,MainActivity.class).setAction(action));
            assert SuperRaceService.calls==1 && IsgMemory.calls==1 && HfpGainService.refresh;
            boolean adb=local&&!phone&&!wired;
            assert c.services==(adb?1:0);
            assert c.launches==(!wired&&boot?1:0);
            assert c.watches==1+(!adb&&!wired&&boot?1:0);
            assert c.tethers==(!local&&!wired&&!boot&&!phone?1:0);
        }
        PlaySettings.boot=true;
        Context update=new Context();
        receiver.onReceive(update,new Intent(update,MainActivity.class).setAction(Intent.ACTION_MY_PACKAGE_REPLACED));
        assert update.watches==1 && update.launches==0 && update.services==0 && update.tethers==0;
        for(boolean boot:new boolean[]{false,true}) {
            InternetSession.held=true;PlaySettings.boot=boot;
            Context held=new Context();
            receiver.onReceive(held,new Intent(held,MainActivity.class).setAction(BootReceiver.ACTION_BOOT_HU));
            assert held.services==1 && held.launches==0 && held.tethers==0 && held.watches==1;
            Context heldUpdate=new Context();
            receiver.onReceive(heldUpdate,new Intent(heldUpdate,MainActivity.class).setAction(Intent.ACTION_MY_PACKAGE_REPLACED));
            assert !HfpGainService.refresh;
            assert heldUpdate.services==0 && heldUpdate.launches==0 && heldUpdate.watches==1;
        }
        InternetSession.held=false;
        int isgBefore=IsgMemory.calls;
        Context unrelated=new Context();
        receiver.onReceive(unrelated,new Intent(unrelated,MainActivity.class).setAction("other"));
        receiver.onReceive(unrelated,null);
        assert unrelated.services==0 && unrelated.launches==0 && IsgMemory.calls==isgBefore;
        PlaySettings.local=true;PlaySettings.phone=false;PlaySettings.boot=true;
        android.provider.Settings.Global.state="invalid";
        Context deniedWifi=new Context();deniedWifi.denyService=true;
        receiver.onReceive(deniedWifi,new Intent(deniedWifi,MainActivity.class));
        assert deniedWifi.services==1 && deniedWifi.launches==1;
        Context deniedActivity=new Context();deniedActivity.denyActivity=true;
        receiver.onReceive(deniedActivity,new Intent(deniedActivity,MainActivity.class));
        assert deniedActivity.services==1 && deniedActivity.launches==1;
        assert LocalWifiService.note.contains("Android не открыл Purragan");
        System.out.println("OK boot: 32 cold/wake combinations, independent 5 GHz launch, denied service and activity");
    }
}''',
'dev/fio/livi/SelectionTest':'''
import android.content.SharedPreferences;
import android.net.wifi.*;
public class SelectionTest {
    public static void main(String[] args) {
        WifiManager wifi=new WifiManager();
        SharedPreferences store=new SharedPreferences();
        PhoneWifi client=new PhoneWifi(wifi,store);
        WifiConfiguration open=new WifiConfiguration();
        open.SSID=PhoneWifi.quoted("phone"); open.networkId=4; wifi.list.add(open);
        assert !PhoneWifi.protectedNetwork(wifi,4,"phone");
        assert client.select("phone","fixture1");
        assert wifi.add==1 && wifi.enable==1 && wifi.update==0;
        assert PhoneWifi.protectedNetwork(wifi,9,"phone");
        assert !PhoneWifi.protectedNetwork(wifi,9,"other");
        assert new PhoneWifi(wifi,store).select("phone","fixture1");
        assert wifi.add==1 && wifi.update==0;
        store.changed=true;
        assert client.select("phone","fixture2") && wifi.update==1;
        assert client.select("phone","fixture2") && wifi.update==1;
        store.id=-1; store.changed=true;
        assert client.select("phone","fixture2") && wifi.update==1;
        wifi.reject=true;
        assert !client.select("phone","fixture2");
        wifi.list.clear();
        assert !new PhoneWifi(wifi,store).select("phone","fixture2");
        wifi.list=null;
        assert !client.select("phone","fixture2");
        System.out.println("OK Wi-Fi: add, reuse, exact protected SSID, change, foreign profile, rejection");
    }
}'''
}
with TemporaryDirectory() as folder:
    tmp = Path(folder)
    for name, body in files.items():
        path = tmp/(name+'.java')
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    subprocess.run([java/'javac','-d',tmp,*tmp.rglob('*.java'),src/'PhoneWifi.java',root/'BootReceiver.java'],check=True)
    for test in ['dev.fio.livi.SelectionTest','dev.univ.nyanplay.BootTest']:
        subprocess.run([java/'java','-ea','-cp',tmp,test],check=True)
