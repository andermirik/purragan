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
    public java.util.Map<String,Object> fields=new java.util.HashMap<>();
    public int writes;
    public int getInt(String key,int fallback){return (int)fields.getOrDefault(key,fallback);}
    public boolean getBoolean(String key,boolean fallback){return (boolean)fields.getOrDefault(key,fallback);}
    public SharedPreferences edit(){writes++;return this;}
    public SharedPreferences putInt(String k,int x){fields.put(k,x);return this;}
    public SharedPreferences putBoolean(String k,boolean x){fields.put(k,x);return this;}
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
        list.add(c); c.networkId=8+add; return c.networkId;
    }
    public int updateNetwork(WifiConfiguration c){update++;return reject?-1:c.networkId;}
    public boolean enableNetwork(int id,boolean only){assert only && id>=9;enable++;return !reject;}
}''',
'android/content/Context': '''public class Context {
    public Intent requested; public int launches,tethers,services,watches; public boolean denyService,denyActivity;
    public void startForegroundService(Intent i){services++;}
    public Context getApplicationContext(){return this;}
    public Object getContentResolver(){return this;}
    public void startActivity(Intent i){assert i.flags==1;requested=i;launches++;if(denyActivity)throw new SecurityException();}
}''',
'android/content/Intent': '''public class Intent {
    public static String ACTION_BOOT_COMPLETED="boot",ACTION_MY_PACKAGE_REPLACED="replaced";
    public static int FLAG_ACTIVITY_NEW_TASK=1;
    long attempt;
    public Intent putExtra(String key,long id){attempt=id;return this;}
    public long getLongExtra(String key,long def){return attempt==0?def:attempt;}
    public int mode;public int getIntExtra(String k,int d){return mode;}
    boolean returned,visible;public Intent(String a){action=a;}
    public boolean getBooleanExtra(String key,boolean def){return key.endsWith(".visible")?visible:key.equals("internet_return")?returned:def;}
    public int flags; public String action=ACTION_BOOT_COMPLETED;
    public Intent(Context c,Class<?> k){}
    public Intent putExtra(String name,boolean value){assert value;if(name.endsWith(".visible"))visible=value;returned=name.equals("internet_return");return this;}
    android.os.ResultReceiver result;public Intent putExtra(String key,android.os.ResultReceiver r){result=r;return this;}public android.os.ResultReceiver result(){return result;}
    public boolean hasExtra(String k){return result!=null;}
    public android.os.ResultReceiver getParcelableExtra(String k){return result;}
    public void removeExtra(String k){result=null;}
    public Intent addFlags(int f){flags=f;return this;}
    public String getAction(){return action;} public Intent setAction(String value){action=value;return this;}
}''',
'android/content/BroadcastReceiver': '''public abstract class BroadcastReceiver {
    public abstract void onReceive(Context c,Intent i);
    public static class PendingResult {public void finish(){}}
    public PendingResult goAsync(){return new PendingResult();}
}''',
'android/os/Build':'public class Build {public static class VERSION {public static int SDK_INT=28;}}',
'android/os/SystemClock':'public class SystemClock {public static long now,step=7000;public static long elapsedRealtime(){return now+=step;}}',
'android/os/Bundle':'public class Bundle {}',
'android/os/Parcel':'public class Parcel {ResultReceiver origin;public static Parcel obtain(){return new Parcel();} public void setDataPosition(int n){assert n==0;} public void recycle(){}}',
'android/os/ResultReceiver':'''public class ResultReceiver {
 ResultReceiver origin=this;public ResultReceiver(Handler h){}protected void onReceiveResult(int code,Bundle b){}
 public void send(int n,Bundle b){origin.onReceiveResult(n,b);}
 public void writeToParcel(Parcel p,int flags){p.origin=this;}
 public static class Creator {public ResultReceiver createFromParcel(Parcel p){ResultReceiver proxy=new ResultReceiver(null);proxy.origin=p.origin;return proxy;}}
 public static Creator CREATOR=new Creator();
}''',
'android/os/Handler':'''public class Handler {public Handler(Looper l){} static java.util.List<Runnable> timers=new java.util.ArrayList<>();
 public void postDelayed(Runnable r,int t){timers.add(r);}
 public void removeCallbacks(Runnable r){timers.remove(r);}
 public static void newest(){timers.remove(timers.size()-1).run();}
 public static void tick(){timers.remove(0).run();}
 public static void drain(){while(!timers.isEmpty())timers.remove(0).run();}}''',
'android/os/Looper':'public class Looper {public static Looper getMainLooper(){return null;}}',
'android/util/Log':'public class Log {public static void i(String k,String s){}}',
'android/provider/Settings':'''public class Settings {
    public static class Global {public static String state="invalid",top="com.iflytek.autofly.launcher/.recommend.RecommendMainActivity"; public static String getString(Object o,String k){return k.equals("top_app_window_package")?top:state;}}
    public static class System {public static boolean canWrite(Object o){return true;}}
}''',
'dev/univ/nyanplay/BootTest':'''
import android.content.*;
class InternetSession {static boolean held;static boolean active(Context c){return held;}static void request(Context c,boolean enter,boolean open){assert !enter;assert !open;c.services++;}}
class BluetoothEqService {static String BOOT="boot",WAKE="wake";static void sync(Context c,boolean wake,String reason){}}
class HfpGainService {static boolean refresh;static void sync(Context c,boolean wake){refresh=wake;}}
class CarClock {static void restore(Context c){}}
class VoiceHints {static int calls;static void attach(Context c){calls++;}}
class VoiceService {static int calls;static void sync(Context c){calls++;}}
class IsgMemory {static int calls;static void sync(Context c){calls++;}}
class SuperRaceService {static int calls;static void sync(Context c){calls++;}}
class MainActivity {static boolean hotspot(){return false;}}
class LocalWifiService {
 static long since=-1;static boolean screen=true;
 static boolean paired;static boolean pairedBoot(Context c,boolean hu,boolean completed){boolean result=completed&&paired;if(hu)paired=true;return result;}
 static void clearBootPair(Context c){paired=false;}
 static boolean interactive(Context c){return screen;}
 static long pending(Context c){return since;}
 static void pending(Context c,long time){since=time;}
 static void coldBoot(Context c){} static String note; static void bootNote(Context c,String status){note=status;} static void boot(Context c){c.services++;if(c.denyService)throw new SecurityException();} static void watch(Context c){c.watches++;}}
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
            SuperRaceService.calls=0;IsgMemory.calls=0;VoiceService.calls=0;VoiceHints.calls=0;HfpGainService.refresh=false;
            android.provider.Settings.Global.state=wired?"active":"invalid";
            PlaySettings.local=local; PlaySettings.phone=phone; PlaySettings.boot=boot;
            receiver.onReceive(c,new Intent(c,MainActivity.class).setAction(action));
            assert SuperRaceService.calls==1 && VoiceService.calls==1 && IsgMemory.calls==1 && HfpGainService.refresh;
            boolean adb=local&&!phone&&!wired;
            assert c.services==(adb?1:0);
            if(!wired && boot && action.equals(BootReceiver.ACTION_BOOT_HU))android.os.Handler.newest();
            assert c.launches==(!wired&&boot?1:0);
            assert c.watches==1;
            assert VoiceHints.calls==(Intent.ACTION_BOOT_COMPLETED.equals(action)?1:0);
            assert c.tethers==(!local&&!wired&&!boot&&!phone?1:0);
        }
        PlaySettings.boot=true;
        Context update=new Context();VoiceHints.calls=0;
        VoiceService.calls=0;
        receiver.onReceive(update,new Intent(update,MainActivity.class).setAction(Intent.ACTION_MY_PACKAGE_REPLACED));
        assert VoiceHints.calls==1;
        assert VoiceService.calls==1 && update.watches==1 && update.launches==0 && update.services==0 && update.tethers==0;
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
        android.os.Handler.drain();
        assert deniedActivity.launches==2 && BootReceiver.openingStatus(deniedActivity).contains("Android не открыл");
        for(int mode=0;mode<15;mode++) {
            PlaySettings.boot=true; InternetSession.held=false; android.provider.Settings.Global.state="invalid";
            Context test=new Context();
            receiver.onReceive(test,new Intent(test,MainActivity.class));
            assert test.launches==1;
            Intent launch=new Intent(test,MainActivity.class);
            switch(mode) {
             case 13: case 14:
                android.provider.Settings.Global.top="dev.univ.nyanplay/.MainActivity";
                BootReceiver.focus(test,test.requested,true);
                BootReceiver.focus(test,test.requested,false);
                if(mode==14)BootReceiver.splash(test,test.requested,false);
                break;
             case 0: BootReceiver.splash(test,test.requested,true);break;
             case 1: BootReceiver.handoff(test.requested,launch);assert launch.result().getClass()==android.os.ResultReceiver.class;
                Intent phone=dev.univ.nyanui.OpeningResult.forward(launch,new Intent(test,MainActivity.class));
                dev.univ.nyanui.OpeningResult.report(phone,true);assert phone.result()!=null;break;
             case 2: PlaySettings.boot=false;break;
             case 3: InternetSession.held=true;break;
             case 4: android.provider.Settings.Global.state="active";break;
             case 5: BootReceiver.cancelOpening();break;
             case 6: BootReceiver.handoff(test.requested,launch);receiver.onReceive(test,new Intent(test,MainActivity.class));
                launch.result().send(1,null); assert !LocalWifiService.note.contains("приёмника");
                BootReceiver.splash(test,test.requested,true);break;
             case 8: BootReceiver.splash(test,test.requested,true);BootReceiver.splash(test,test.requested,false);BootReceiver.networkFinished(test,BootReceiver.currentPower(),"AP");break;
             case 9: BootReceiver.handoff(test.requested,launch);break;
             case 10: android.provider.Settings.Global.top="other/Menu";break;
             case 11: android.provider.Settings.Global.top="com.iflytek.autofly.launcher/.apps.AppListActivity";break;
             case 12: android.provider.Settings.Global.top="com.incall.welscreen/com.incall.activity.WelcomeActivity";break;
            }
            android.os.Handler.drain();
            if(mode>=13){
                BootReceiver.focus(test,test.requested,true);
                assert BootReceiver.allowed(test,test.requested)==(mode==13);
            }
            assert test.launches==((mode>=6&&mode<10)||mode==12?2:1):mode;
            if(mode==0) {
                BootReceiver.networkFinished(test,BootReceiver.currentPower(),"Точка готова");
                assert LocalWifiService.note.contains("заставка") && LocalWifiService.note.contains("Точка готова");
            }
            if(mode==7) {
                BootReceiver.handoff(test.requested,launch);
                assert LocalWifiService.note.contains("не подтверждено");
            }
            if(mode==1)assert BootReceiver.openingStatus(test).contains("приёмника");
        }
        android.os.SystemClock.step=0;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        Context late=new Context();
        android.provider.Settings.Global.top="";
        receiver.onReceive(late,new Intent(late,MainActivity.class));
        android.os.Handler.tick();assert late.launches==1;
        android.provider.Settings.Global.top="com.iflytek.autofly.launcher/.recommend.RecommendMainActivity";
        android.os.Handler.drain();assert late.launches==2;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        Context delayedCable=new Context();
        android.provider.Settings.Global.state="valid";
        receiver.onReceive(delayedCable,new Intent(delayedCable,MainActivity.class));
        android.provider.Settings.Global.state="invalid";
        android.os.Handler.tick();android.os.Handler.tick();assert delayedCable.launches==1;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);Context stale=new Context();
        android.provider.Settings.Global.state="valid";receiver.onReceive(stale,new Intent(stale,MainActivity.class));
        android.provider.Settings.Global.state="invalid";receiver.onReceive(stale,new Intent(stale,MainActivity.class).setAction(BootReceiver.ACTION_BOOT_HU));
        assert stale.launches==0;
        android.os.Handler.tick();assert stale.launches==1;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        Context ipo=new Context();Intent restart=new Intent(ipo,MainActivity.class);restart.mode=1;
        LocalWifiService.screen=false;receiver.onReceive(ipo,restart);
        assert ipo.launches==0 && LocalWifiService.since>=0;
        LocalWifiService.screen=true;
        BootReceiver.screenOn(ipo);receiver.onReceive(ipo,new Intent(BootReceiver.ACTION_BOOT_HU));
        android.provider.Settings.Global.top="com.incall.welscreen/com.incall.activity.WelcomeActivity";
        android.os.Handler.tick();assert ipo.launches==0;
        android.provider.Settings.Global.top="com.iflytek.autofly.launcher/.recommend.RecommendMainActivity";
        android.os.Handler.tick();assert ipo.launches==1 && LocalWifiService.since<0;
        Intent phone=new Intent(ipo,MainActivity.class);
        BootReceiver.handoff(ipo.requested,phone);phone.result().send(1,null);
        android.os.Handler.tick();assert ipo.launches==2;
        BootReceiver.handoff(ipo.requested,phone);phone.result().send(1,null);
        android.provider.Settings.Global.top="dev.fio.livi/.LiviActivity";
        android.os.Handler.drain();assert ipo.launches==2 && LocalWifiService.note.contains("открыто");
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);receiver.onReceive(ipo,restart);
        android.provider.Settings.Global.top="other/Menu";android.os.Handler.drain();assert ipo.launches==2;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);receiver.onReceive(ipo,restart);BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        android.os.Handler.drain();assert ipo.launches==2 && LocalWifiService.since<0;
        android.provider.Settings.Global.top="com.iflytek.autofly.launcher/.recommend.RecommendMainActivity";
        android.provider.Settings.Global.top="com.iflytek.autofly.launcher/.recommend.RecommendMainActivity";
        receiver.onReceive(ipo,restart);android.os.Handler.tick();
        Intent leaving=new Intent(ipo,MainActivity.class);
        BootReceiver.handoff(ipo.requested,leaving);
        dev.univ.nyanui.OpeningResult.report(leaving,true);
        dev.univ.nyanui.OpeningResult.report(leaving,false);
        android.os.Handler.drain();assert leaving.result()==null && ipo.launches==3;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        receiver.onReceive(ipo,new Intent(BootReceiver.ACTION_BOOT_HU));android.os.Handler.tick();
        BootReceiver.end(ipo.requested,"Home");
        android.os.SystemClock.now+=7000;
        receiver.onReceive(ipo,restart);android.os.Handler.drain();
        assert ipo.launches==4 && LocalWifiService.note.equals("Home");
        // Simulate process-static state loss, retaining only preferences.
        BootReceiver.powerOff();receiver.onReceive(ipo,restart);android.os.Handler.drain();
        assert ipo.launches==4;
        LocalWifiService.since=android.os.SystemClock.now;LocalWifiService.screen=false;
        int watching=ipo.watches;
        receiver.onReceive(ipo,restart);
        assert ipo.watches==watching+1 && LocalWifiService.since>=0 && ipo.launches==4;
        LocalWifiService.screen=true;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);receiver.onReceive(ipo,new Intent(BootReceiver.ACTION_BOOT_HU));
        android.os.Handler.tick();
        Intent lateWelcome=new Intent(ipo,MainActivity.class);
        BootReceiver.handoff(ipo.requested,lateWelcome);
        dev.univ.nyanui.OpeningResult.report(lateWelcome,true);
        dev.univ.nyanui.OpeningResult.leave(lateWelcome);
        android.provider.Settings.Global.top="com.incall.welscreen/com.incall.activity.WelcomeActivity";
        android.os.Handler.tick();
        android.provider.Settings.Global.top="com.iflytek.autofly.launcher/.recommend.RecommendMainActivity";
        android.os.Handler.tick();assert ipo.launches==6;
        BootReceiver.handoff(ipo.requested,lateWelcome);
        dev.univ.nyanui.OpeningResult.report(lateWelcome,true);
        dev.univ.nyanui.OpeningResult.report(lateWelcome,false);
        android.os.Handler.drain();assert ipo.launches==6;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);LocalWifiService.screen=false;
        receiver.onReceive(ipo,new Intent(BootReceiver.ACTION_BOOT_HU));
        android.os.SystemClock.now+=120000;LocalWifiService.screen=true;
        BootReceiver.screenOn(ipo);android.os.Handler.tick();assert ipo.launches==7;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);LocalWifiService.since=123;
        assert BootReceiver.allowed(ipo,new Intent(ipo,MainActivity.class)) && LocalWifiService.since<0;
        Context restored=new Context();
        LocalWifiService.since=android.os.SystemClock.now;
        BootReceiver.screenOn(restored);android.os.Handler.tick();
        assert restored.launches==1 && !BootReceiver.servicesPrepared(restored.requested);
        Context wake=new Context(); BootReceiver.powerOff();LocalWifiService.clearBootPair(null);
        Intent hu=new Intent(wake,MainActivity.class).setAction(BootReceiver.ACTION_BOOT_HU);
        receiver.onReceive(wake,new Intent(wake,MainActivity.class));receiver.onReceive(wake,hu);assert wake.launches==1;
        android.os.SystemClock.now+=300000;receiver.onReceive(wake,hu);android.os.Handler.tick();assert wake.launches==2;
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);receiver.onReceive(wake,hu);android.os.Handler.tick();assert wake.launches==3;
        Intent automatic=wake.requested;
        assert BootReceiver.servicesPrepared(automatic);
        assert BootReceiver.allowed(wake,automatic);
        android.provider.Settings.Global.state="valid";
        assert !BootReceiver.allowed(wake,automatic);
        assert BootReceiver.allowed(wake,new Intent(wake,MainActivity.class));
        android.provider.Settings.Global.state="invalid";
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);receiver.onReceive(wake,hu);android.os.Handler.tick();
        BootReceiver.end(automatic,"stale");assert BootReceiver.allowed(wake,wake.requested);
        long ignition=BootReceiver.currentPower();
        BootReceiver.powerOff();LocalWifiService.clearBootPair(null);assert !BootReceiver.allowed(wake,wake.requested);
        LocalWifiService.note="off";BootReceiver.networkFinished(wake,ignition,"late");assert LocalWifiService.note.equals("off");
        BootReceiver.returnFromInternet(wake,ignition);assert wake.launches==4;
        android.os.SystemClock.now+=1000;receiver.onReceive(wake,hu);android.os.Handler.tick();assert wake.launches==5;
        BootReceiver.returnFromInternet(wake,ignition);assert wake.launches==5;
        BootReceiver.returnFromInternet(wake,BootReceiver.currentPower());assert wake.launches==6;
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
        PhoneWifi client=new PhoneWifi(wifi,store,false);
        WifiConfiguration open=new WifiConfiguration();
        open.SSID=PhoneWifi.quoted("phone"); open.networkId=4; wifi.list.add(open);
        assert !PhoneWifi.protectedNetwork(wifi,4,"phone");
        assert client.select("phone","fixture1");
        assert wifi.add==1 && wifi.enable==1 && wifi.update==0;
        assert PhoneWifi.protectedNetwork(wifi,9,"phone");
        assert !PhoneWifi.protectedNetwork(wifi,9,"other");
        int writes=store.writes;
        for(int i=0;i<100;i++)assert new PhoneWifi(wifi,store,false).select("phone","fixture1");
        assert wifi.add==1 && wifi.update==0 && store.writes==writes;
        PhoneWifi data=new PhoneWifi(wifi,store,true);
        assert data.select("other","fixture3") && wifi.add==2;
        PhoneWifi.changed(store,"phone");
        assert data.select("other","fixture3") && wifi.update==0;
        assert client.select("phone","fixture2") && wifi.update==1;
        assert client.select("phone","fixture2") && wifi.update==1;
        assert data.select("phone","fixture4") && wifi.update==2;
        assert client.select("phone","fixture2") && wifi.update==3;
        assert !store.fields.toString().contains("fixture") && !store.fields.toString().contains("phone");
        PhoneWifi.changed(store,"phone");
        wifi.reject=true;
        assert !client.select("phone","fixture2") && client.androidPassword() && wifi.update==4;
        wifi.reject=false;
        assert client.select("phone","fixture2") && !client.androidPassword() && wifi.update==5;
        wifi.list.get(1).networkId=42;
        PhoneWifi.changed(store,"phone");
        assert client.select("phone","fixture5") && client.androidPassword() && wifi.update==5;
        store.fields.clear();store.putInt("created",42).putBoolean("changed",true);
        assert client.select("phone","fixture5") && client.androidPassword() && wifi.update==5;
        wifi.reject=true;
        assert !client.select("phone","fixture2");
        wifi.list.clear();
        assert !new PhoneWifi(wifi,store,false).select("phone","fixture2");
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
    subprocess.run([java/'javac','-d',tmp,*tmp.rglob('*.java'),src/'PhoneWifi.java',root/'BootReceiver.java',root.parent/'shared/OpeningResult.java'],check=True)
    for test in ['dev.fio.livi.SelectionTest','dev.univ.nyanplay.BootTest']:
        subprocess.run([java/'java','-ea','-cp',tmp,test],check=True)
