"""Exercise the Android-facing controller with a virtual clock and no real shell or Wi-Fi."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

root=Path(__file__).resolve().parents[1]
src={
'android.content.Context':'''
public class Context {
 public Context getApplicationContext(){return this;}
 public android.net.wifi.WifiManager wifi=new android.net.wifi.WifiManager();
 public android.net.ConnectivityManager cm=new android.net.ConnectivityManager();
 public SharedPreferences prefs=new SharedPreferences();
 public SharedPreferences getSharedPreferences(String k,int i){return prefs;}
 public Object getContentResolver(){return null;}
 public String sourceDir="test.apk";
 public Context getApplicationInfo(){return this;}
 public <T>T getSystemService(Class<T> t){return t.cast(t.isInstance(wifi)?wifi:cm);}
}''',
'android.content.SharedPreferences':'''
public class SharedPreferences extends java.util.HashMap<String,Object> {
 public interface OnSharedPreferenceChangeListener {void onSharedPreferenceChanged(SharedPreferences p,String k);}
 public java.util.List<OnSharedPreferenceChangeListener> listeners=new java.util.ArrayList<>();
 private java.util.Set<String> changes=new java.util.HashSet<>();
 public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listeners.add(l);}
 public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l){listeners.remove(l);}
 public boolean getBoolean(String k,boolean fallback){Object v=get(k);return v==null?fallback:java.lang.Boolean.TRUE.equals(v) || java.lang.Integer.valueOf(1).equals(v);}
 public int getInt(String k,int fallback){return containsKey(k)?(Integer)get(k):fallback;}
 public long getLong(String k,long fallback){return containsKey(k)?(Long)get(k):fallback;}
 public String getString(String k,String fallback){return containsKey(k)?(String)get(k):fallback;}
 public boolean contains(String k){return containsKey(k);}
 public SharedPreferences edit(){return this;}
 public SharedPreferences putInt(String k,int v){put(k,v);changes.add(k);return this;}
 public SharedPreferences putLong(String k,long v){put(k,v);changes.add(k);return this;}
 public SharedPreferences putBoolean(String k,boolean v){put(k,v);changes.add(k);return this;}
 public SharedPreferences putString(String k,String v){put(k,v);changes.add(k);return this;}
 public SharedPreferences remove(String k){super.remove(k);changes.add(k);return this;}
 public void apply(){commit();}
 public boolean commit(){java.util.Set<String> keys=new java.util.HashSet<>(changes);changes.clear();for(String key:keys)for(OnSharedPreferenceChangeListener l:new java.util.ArrayList<>(listeners))l.onSharedPreferenceChanged(this,key);return true;}
}''',
'android.provider.Settings':'''public class Settings {
 public static class Global {public static int boot=1;public static int getInt(Object o,String k,int v){return boot;}}
}''',
'android.util.Log':'public class Log {public static void w(String a,String b){}}',
'android.os.SystemClock':'''public class SystemClock {
 static long now;public static long elapsedRealtime(){return now;}
 public static long elapsedRealtimeNanos(){return now*1000000;}
 public static void sleep(int n){now+=n;}
}''',
'android.net.wifi.SupplicantState':'public enum SupplicantState {COMPLETED}',
'android.net.wifi.WifiInfo':'''public class WifiInfo {
 public int id=-1,ip=0;
 public int getNetworkId(){return id;}
 public int getIpAddress(){return ip;}
 public SupplicantState getSupplicantState(){return SupplicantState.COMPLETED;}
}''',
'android.net.wifi.WifiConfiguration':'''public class WifiConfiguration {
 public int networkId=42;
 public String SSID="private-name";
 public java.util.BitSet allowedKeyManagement=new java.util.BitSet();
 public static class KeyMgmt {public static final int WPA_PSK=1;}
}''',
'android.net.wifi.WifiManager':'''public class WifiManager {
 public static final int WIFI_STATE_DISABLED=1,WIFI_STATE_ENABLED=3;
 public int state=1,requests,reads;public boolean dhcp=true,pendingEnable;
 public void finishPendingEnable(){if(pendingEnable){pendingEnable=false;state=3;}}
 public WifiConfiguration target=new WifiConfiguration();
 public WifiInfo info=new WifiInfo();
 public int getWifiState(){return state;}
 public WifiInfo getConnectionInfo(){return info;}
 public java.util.List<WifiConfiguration> getConfiguredNetworks(){reads++;return java.util.Arrays.asList(target);}
 public boolean enableNetwork(int id,boolean select){
    assert id==42 && select && state==3;requests++;info.id=id;info.ip=dhcp?1:0;return true;
 }
}''',
'android.net.Network':'public class Network {}',
'android.net.NetworkCapabilities':'''public class NetworkCapabilities {
 public static final int TRANSPORT_WIFI=1,TRANSPORT_VPN=4,NET_CAPABILITY_VALIDATED=16;
 public boolean valid=true;
 public boolean hasTransport(int t){return t==1;}
 public boolean hasCapability(int c){return valid && c==16;}
}''',
'android.net.ConnectivityManager':'''public class ConnectivityManager {
 public NetworkCapabilities caps=new NetworkCapabilities();
 public Network[] getAllNetworks(){return new Network[]{new Network()};}
 public NetworkCapabilities getNetworkCapabilities(Network n){return caps;}
}''',
'org.json.JSONObject':'''public class JSONObject {
 String frame;
 public JSONObject(String v){frame=v;}
 public boolean has(String k){return frame.contains(k);}
 public boolean optBoolean(String k){return has(k);}
 public boolean getBoolean(String k){return has(k);}
 public int getInt(String k){return 1;}
 public String optString(String k){return "";}
}''',
'dev.univ.nyanplay.TrialTest':'''
import android.content.Context;
import android.net.wifi.*;
class PlaySettings {static String PREFERENCES="test";}
class MainActivity {static boolean ap=true;static boolean hotspot(){return ap;}}
class InternetSession {static boolean active(Context c){return false;}}
class DeviceShell {
 static String quote(String s){return s;}
 static boolean supported,lose,drop,delayEnable,rejectStop;
 static int calls,stops,stopFailures;
 static Runnable duringStop;
 static String readData(Context c,String command,String header,int timeout,java.util.function.BooleanSupplier valid){
    assert valid.getAsBoolean() && !command.contains(c.wifi.target.SSID);
    assert command.contains("/system/framework/wifi-service.jar");
    calls++;
    if(command.contains(" inspect "))return "{mode}";
    if(command.contains(" stop ")){stops++;if(duringStop!=null){Runnable r=duringStop;duringStop=null;r.run();}if(stopFailures>0){stopFailures--;throw new IllegalStateException();}if(rejectStop)return "{rejected}";c.wifi.pendingEnable=false;c.wifi.state=1;return "{accepted}";}
    assert command.contains(" start ");
    if(!supported)return "{mode}";
    if(delayEnable)c.wifi.pendingEnable=true;else c.wifi.state=3;
    if(drop)MainActivity.ap=false;
    return lose?"TIMEOUT":"{mode,current,accepted}";
 }
}
public class TrialTest {
 public static void main(String[] args){
    Context c=new Context();WifiTrial t=new WifiTrial(c);WifiManager w=c.wifi;
    WifiConfiguration target=w.target;
    t.connect(target);assert DeviceShell.calls==0;
    t.inspect();assert DeviceShell.calls==1 && w.state==1;
    c.prefs.putInt(WifiTrial.FLAG,1);
    t.connect(target);assert DeviceShell.calls==1;
    target.allowedKeyManagement.set(1);
    t.connect(target);assert !t.owned() && w.requests==0 && DeviceShell.calls==2;
    DeviceShell.supported=true;
    w.state=3;t.connect(target);assert DeviceShell.calls==2 && w.requests==0;
    w.state=1;DeviceShell.lose=true;t.connect(target);
    assert w.state==1 && !t.owned() && DeviceShell.stops==1;
    DeviceShell.lose=false;DeviceShell.drop=true;t.connect(target);
    assert w.state==1 && w.requests==0 && !t.owned();
    DeviceShell.drop=false;MainActivity.ap=true;w.dhcp=false;t.connect(target);
    assert w.state==1 && w.requests==1 && !t.owned();
    w.dhcp=true;c.cm.caps.valid=false;t.connect(target);
    assert w.state==3 && t.owned() && WifiTrial.message().contains("не подтверждён");
    t.stop("");assert !t.owned() && w.state==1;
    c.cm.caps.valid=true;t.connect(target);
    assert t.owned() && WifiTrial.message().contains("Android подтвердил");
    w.info.id=9;t.stop("");assert !t.owned() && w.state==3;
    w.state=1;t.connect(target);assert t.owned();
    android.provider.Settings.Global.boot++;
    assert !new WifiTrial(c).owned();
    assert !WifiTrial.message().contains(target.SSID);
 }
}'''
}
if __name__=="__main__":
    with TemporaryDirectory() as tmp:
        files=[]
        for name,body in src.items():
            package,cls=name.rsplit('.',1)
            file=Path(tmp)/(cls+'.java')
            file.write_text('package '+package+';\n'+body)
            files.append(file)
        subprocess.run(['javac','--release','8','-d',tmp,root/'WifiTrial.java',*files],check=True)
        subprocess.run(['java','-ea','-cp',tmp,'dev.univ.nyanplay.TrialTest'],check=True)
