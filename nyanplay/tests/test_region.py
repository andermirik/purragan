"""Execute production helper against a stateful Binder double, including rollback."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
files={
'android/os/IBinder':'public interface IBinder {}',
'android/os/Process':'public class Process {public static int myUid(){return Integer.getInteger("uid",1000);}}',
'android/os/SystemProperties':'''public class SystemProperties {
 public static String get(String key){return System.getProperty("build","SWC.281O.000012_20240604_Car_Y");}
}''',
'android/os/ServiceManager':'''public class ServiceManager {
 public static IBinder getService(String name){return null;}
}''',
'android/net/wifi/IWifiManager':'''public class IWifiManager {
 public static class Stub {public static IWifiManager asInterface(android.os.IBinder b){return new IWifiManager();}}
 public static class Config {
  public int apBand,apChannel=6; public String name="unchanged",preSharedKey="fixture",SSID=System.getProperty("ssid","Purragan"),security="WPA2-PSK";
  public Config(){apBand=Integer.getInteger("band",0);}
  public Config(Config c){apBand=c.apBand;apChannel=c.apChannel;name=c.name;preSharedKey=c.preSharedKey;SSID=c.SSID;security=c.security;}
 }
 int state=Integer.getInteger("state",11);
 String country=System.getProperty("country");
 Config saved=new Config();
 public Config getWifiApConfiguration(){
  if(Boolean.getBoolean("noRead"))throw new SecurityException();
  return new Config(saved);
 }
 public int getWifiApEnabledState(){return state;}
 public String getCountryCode(){return country;}
 public void setCountryCode(String code){
  System.out.println("COUNTRY");
  if(!Boolean.getBoolean("ignoreRU"))country=code;
 }
 public boolean stopSoftAp(){System.out.println("STOP");state=11;return true;}
 public boolean startSoftAp(Config config){System.out.println("START");state=13;return true;}
 public boolean setWifiApConfiguration(Config config,String caller){
  assert caller.equals("android");
  assert config.name.equals("unchanged") && config.preSharedKey.equals("fixture") && config.security.equals("WPA2-PSK");
  if(config.apBand!=Integer.getInteger("band",0))assert config.apChannel==0;
  else assert config.apChannel==6;
  assert config.SSID.equals(System.getProperty("ssid","Purragan"));
  System.out.println("SAVE"+config.apBand);
  if(Boolean.getBoolean("noWrite") && config.apBand==1)return false;

  saved=new Config(config);
  if(Boolean.getBoolean("corrupt") && config.apBand==1)saved.preSharedKey="changed";
  if(Boolean.getBoolean("rename") && config.apBand==1)saved.SSID="changed";
  if(Boolean.getBoolean("convert") && config.apBand==1)saved.apBand=-1;
  return true;
 }
}'''
}
cases=[
(['ssid=Nyangun','state=13','band=1','country=RU'],['NYAN_WIFI_RU_OK_ACTIVE']),
(['ssid=custom','state=13','band=1','country=RU'],['NYAN_WIFI_RU_OK_ACTIVE']),
(['ssid=custom','check=true','state=13','band=1','country=RU'],['NYAN_WIFI_CHECK_READY']),
(['ssid=Гараж 5','band=1','country=RU'],['NYAN_WIFI_RU_OK_SYSTEM']),
(['ssid=Гараж 5','state=13','country=RU'],['STOP','SAVE1','NYAN_WIFI_RU_OK_SYSTEM']),
(['ssid=custom','band=1','target=0'],['SAVE0','NYAN_WIFI_24_OK']),
(['ssid=custom','state=13','country=RU','corrupt=true'],['STOP','SAVE1','COUNTRY','SAVE0','START','NYAN_WIFI_ROLLBACK_OK']),
(['ssid=custom','state=11','country=RU','rename=true'],['SAVE1','SAVE0','NYAN_WIFI_PROFILE_VERIFY']),
(['check=true','state=13','band=1','country=RU'],['NYAN_WIFI_CHECK_READY']),
(['check=true','state=13','band=1','country=CN'],['NYAN_WIFI_CHECK_MISMATCH']),
(['check=true','state=11'],['NYAN_WIFI_CHECK_OFF']),
(['check=true','state=14'],['NYAN_WIFI_CHECK_OFF']),
(['check=true','target=0','state=13','band=0'],['NYAN_WIFI_CHECK_READY']),

(['target=0','band=1','state=13','country=CN'],['STOP','SAVE0','NYAN_WIFI_24_OK']),
(['target=0','band=0','state=13'],['NYAN_WIFI_24_OK_ACTIVE']),
(['target=0','band=1'],['SAVE0','NYAN_WIFI_24_OK']),

([],['COUNTRY','SAVE1','NYAN_WIFI_RU_OK_SYSTEM']),
(['country=RU','band=1'],['NYAN_WIFI_RU_OK_SYSTEM']),
(['country=RU','band=1','state=13'],['NYAN_WIFI_RU_OK_ACTIVE']),
(['country=CN','state=13'],['STOP','COUNTRY','SAVE1','NYAN_WIFI_RU_OK_SYSTEM']),
(['state=13','noRead=true'],['NYAN_WIFI_PROFILE_READ']),
(['country=CN','state=13','noWrite=true'],['STOP','COUNTRY','SAVE1','COUNTRY','SAVE0','START','NYAN_WIFI_ROLLBACK_OK']),
(['country=CN','state=13','convert=true'],['STOP','COUNTRY','SAVE1','COUNTRY','SAVE0','START','NYAN_WIFI_ROLLBACK_OK']),
(['build=other'],['NYAN_WIFI_WRONG_BUILD']),
(['state=14'],['COUNTRY','SAVE1','NYAN_WIFI_RU_OK_SYSTEM']),
(['noWrite=true'],['COUNTRY','SAVE1','NYAN_WIFI_PROFILE_WRITE']),
(['ignoreRU=true'],['COUNTRY','NYAN_WIFI_RU_FAILED'])
]
with TemporaryDirectory() as tmp:
 for name,body in files.items():
  p=Path(tmp,name+'.java');p.parent.mkdir(parents=True,exist_ok=True)
  p.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
 subprocess.run([tools/'javac','-d',tmp,*Path(tmp).rglob('*.java'),root/'helper/NyanWifiRegion.java'],check=True)
 for args,expected in cases:
  lines=subprocess.check_output([tools/'java','-ea','-cp',tmp,*['-D'+a for a in args if not a.startswith('target=') and a!='check=true'],'NyanWifiRegion',*(['0' if 'target=0' in args else '1']),*(['check'] if 'check=true' in args else [])],text=True).splitlines()
  assert lines==expected,(args,lines,expected)
 print("OK region: prepare, active no-op, band update, read refusal before stop, rollback, state, readback")
