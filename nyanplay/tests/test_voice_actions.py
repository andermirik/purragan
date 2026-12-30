"""Drive the real v28 executor against an in-memory car. No Android operations or network."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
fixtures = {
    'android/content/Intent.java': '''package android.content;
public class Intent {
 public Class<?> activity;
 public int flags;
 public static final int FLAG_ACTIVITY_NEW_TASK=268435456;
 public Intent(Context context, Class<?> activity){this.activity=activity;}
 public Intent addFlags(int flags){this.flags|=flags;return this;}
}''',
    'android/content/Context.java': '''package android.content;
public class Context {
 public boolean available=true;
 public Intent started;
 public Context getPackageManager(){return this;}
 public Object resolveActivity(Intent intent,int flags){return available?this:null;}
 public void startActivity(Intent intent){started=intent;}
}''',
    'android/util/Log.java': '''package android.util;
public class Log {public static int w(String tag,String message){return 0;}}''',
    'android/util/ArraySet.java': '''package android.util;
public class ArraySet<T> extends java.util.HashSet<T>{}''',
    'android/os/SystemClock.java': '''package android.os;
public class SystemClock {
 public static long now=1000;
 public static long elapsedRealtime(){return now;}
 public static long elapsedRealtimeNanos(){return now*1000000L;}
 public static void sleep(long ms){now+=ms;}
}''',
    'android/car/hardware/CarPropertyValue.java': '''package android.car.hardware;
public class CarPropertyValue<T> {
 public static final int STATUS_AVAILABLE=0;
 public long stamp=99;
 public int id,area,status;
 public T value;
 public CarPropertyValue(int p,int a,T v){id=p;area=a;value=v;}
 public int getPropertyId(){return id;}
 public int getAreaId(){return area;}
 public int getStatus(){return status;}
 public long getTimestamp(){return stamp;}
 public T getValue(){return value;}
}''',
    'dev/univ/nyanplay/Probe.java': '''package dev.univ.nyanplay;
import android.content.Context;
import android.car.hardware.CarPropertyValue;
import java.util.*;

class MainActivity {}
class CarServiceAdapter {
 final Map<String,CarPropertyValue<?>> values=new HashMap<>();
 final List<String> writes=new ArrayList<>();
 int evs=2,opens,reads,readonly,absent,queries;
 long session=1;
 boolean connected=true,ignore,fail,replace;
 boolean isConnected(){return connected;}
 long generation(){return session;}
 Object manager(String name){assert "car_ext_evs".equals(name) || "property".equals(name);return this;}
 public class Config {
  int id;
  Config(int id){this.id=id;}
  public int getPropertyId(){return id;}
  public int getAccess(){return id==readonly?1:3;}
 }
 public List<Config> getPropertyList(android.util.ArraySet<Integer> ids){
  queries++;
  List<Config> result=new ArrayList<>();
  for(int id:ids)if(id!=absent)result.add(new Config(id));
  return result;
 }
 public CarServiceAdapter sendMessage(int command){
  if(command==1){opens++;if(!ignore)evs=1;}else assert command==3;
  return this;
 }
 public List<CarServiceAdapter> getDataList(){return Collections.singletonList(this);}
 public int getIntValue(){return evs;}
 <T>CarPropertyValue<T> put(int p,int a,T value){
  CarPropertyValue<T> v=new CarPropertyValue<>(p,a,value);values.put(p+":"+a,v);return v;
 }
 @SuppressWarnings("unchecked")
 <T>CarPropertyValue<T> read(Class<T> type,int p,int a){
  reads++;
  if(replace)session++;
  return (CarPropertyValue<T>)values.get(p+":"+a);
 }
 <T>void set(Class<T> type,int p,int a,T value){
  assert type.isInstance(value);
  writes.add(p+":"+a+"="+value);
  if(fail)throw new IllegalStateException();
  if(ignore)return;
  if(p==356517136 || p==356517125 || p==356517130){
   assert value.equals(3);
   put(p,a,3-(int)values.get(p+":"+a).value);
  }else if(p==624957704)put(356517140,a,value);
  else if(p==557903927)put(p,a,(Integer)value-103);
  else put(p,a,value);
 }
}
public class Probe {
 static final Context context=new Context();
 static CarServiceAdapter c;
 static void reset(){
  c=new CarServiceAdapter();context.started=null;context.available=true;
  c.put(692073816,0,1);c.put(692073816,1,1);
  c.put(557855830,16777216,2);c.put(322962692,1,1);c.put(322962692,2,1);
  for(int area:new int[]{1,4,16,64})c.put(356517131,area,0);
  c.put(356517139,1,0);
  c.put(358614275,1,29f);c.put(356517140,15,3);c.put(356517121,15,1);
  c.put(356517136,15,2);c.put(356517125,15,1);c.put(356517130,15,1);c.put(356517128,15,1);
  for(int area:new int[]{16,64,256,1024})c.put(322964416,area,0);
  c.put(557903927,16777216,100);c.put(557855232,0,177);
 }
 static String run(String text)throws Exception{return VoiceActions.run(context,c,text,()->true);}
 static void ok(String text,String... writes)throws Exception{
  c.writes.clear();
  String result=run(text);
  assert !result.startsWith("!"):text+" "+result;
  assert c.writes.equals(Arrays.asList(writes)):text+" "+c.writes;
 }
 static void denied(String text)throws Exception{
  String result=run(text);
  assert result.startsWith("!"):text+" "+result;
  assert c.writes.isEmpty() && c.opens==0 && context.started==null:text+" "+c.writes;
 }
 public static void main(String[] args)throws Exception{
  reset();
  ok("wheel:on seat:driver:on","692073816:0=2","356517131:1=3");
  assert c.queries==1;
  ok("wheel:on seat:driver:on");
  assert c.queries==1;
  ok("wheel:off seat:driver:off","692073816:0=1","356517131:1=0");
  ok("seat:passenger:1 seat:rear_left:on seat:rear_right:2",
     "356517131:4=1","356517131:16=2","356517131:64=2");
  ok("ventilation:on","356517139:1=3");
  ok("ventilation:1","356517139:1=1");
  ok("windshield:on rear_glass:on defog:on","557855830:16777216=1","322962692:2=2","322962692:1=2");
  ok("windshield:off rear_glass:off","557855830:16777216=2","322962692:2=1");
  ok("delta:-6","358614275:1=23.0");
  ok("climate:22.5","358614275:1=22.5");
  ok("delta:14","358614275:1=32.0");
  ok("fan:8 direction:feet_glass","624957704:15=8","356517121:15=5");
  ok("fan_delta:-7","624957704:15=1");
  ok("ac:on auto:on recirc:on","356517125:15=3","356517130:15=3","356517128:15=0");
  ok("ac:on auto:on recirc:on");
  ok("hvac:off","356517136:15=3");
  ok("window:front:25 window:rear:100","322964416:16=25","322964416:64=25",
     "322964416:256=100","322964416:1024=100");
  ok("window:all:0","322964416:16=0","322964416:64=0","322964416:256=0","322964416:1024=0");
  ok("shade:close","557903927:16777216=103");
  ok("shade:open","557903927:16777216=203");
  for(int pct=1;pct<=100;pct++)ok("window:driver:"+pct,"322964416:16="+pct);
  for(int n=36;n<=64;n++){
   String text=n%2==0?Integer.toString(n/2):Float.toString(n/2f);
   ok("climate:"+text,"358614275:1="+(n/2f));
  }
  for(int n=2;n<=8;n++)ok("fan:"+n,"624957704:15="+n);
  ok("direction:face","356517121:15=1");
  ok("direction:feet","356517121:15=2");
  ok("direction:feet_face","356517121:15=3");
  ok("hvac:on ac:off auto:off recirc:off","356517136:15=3","356517125:15=3",
     "356517130:15=3","356517128:15=1");
  assert run("status:engine").equals("?Температура двигателя 85 °C");
  ok("camera");ok("camera");assert c.opens==1;
  ok("carplay");assert context.started.activity==MainActivity.class && context.started.flags==268435456;
  reset();
  for(String text:new String[]{null,"","-","wheel:on  seat:driver:on","seat:passenger:1 save:1","seat:driver:3 recall:2",
   "wheel:on trunk:open","trunk:close","roof:open","spoiler:up","wheel:on window:all:101","window:rear:-1",
   "seat:driver:0","seat:rear_left:3","seat:rear_right:1 seat:rear_right:off","seat:unknown:on","ventilation:passenger:on",
   "seat:driver:on ventilation:on","window:driver:25 window:front:25","auto:on fan_delta:2","auto:on defog:on",
   "hvac:off direction:face","hvac:off climate:20","carplay camera","carplay anything","camera wheel:off:1",
   "wheel:on wheel:off","wheel:on fan_delta:8","delta:0","climate:17","climate:20.25","climate:NaN","climate:22.0",
   "climate:28 delta:1","ac:start","status:unknown"})denied(text);
  context.available=false;denied("wheel:on carplay");
  c.evs=0;denied("seat:driver:2 camera");
  for(int fault:new int[]{2,4,5,6}){c.put(692073816,1,fault);denied("seat:driver:1 wheel:on");}
  reset();c.put(356517131,4,0).status=1;denied("wheel:on seat:passenger:3");
  c.put(322964416,1024,0).area=16;denied("window:all:25");
  c.put(557855232,0,255);denied("status:engine");
  c.put(358614275,1,29f).stamp=0;denied("delta:-2");
  c.put(358614275,1,Float.NaN);denied("climate:23");
  c.put(356517140,15,0).stamp=Long.MAX_VALUE;denied("fan:4");
  c.put(692073816,0,1).id=3;denied("wheel:on");
  reset();c.replace=true;denied("seat:driver:on");
  reset();c.readonly=356517131;denied("wheel:on seat:driver:on");
  reset();c.absent=624957704;denied("seat:driver:on fan:5");
  reset();c.connected=false;denied("wheel:on");
  reset();
  assert VoiceActions.run(context,c,"wheel:on",()->false).startsWith("!");
  assert c.writes.isEmpty() && c.reads==0;
  assert VoiceActions.run(context,c,"wheel:on seat:driver:on",()->c.writes.isEmpty()).startsWith("!");
  assert c.writes.equals(Collections.singletonList("692073816:0=2"));
  reset();c.ignore=true;
  assert run("ac:on carplay").startsWith("!") && c.writes.size()==1 && context.started==null;
  assert run("camera").startsWith("!") && c.opens==1;
  reset();c.fail=true;
  assert run("seat:driver:1 wheel:on").startsWith("!") && c.writes.size()==1;
  System.out.println("VoiceActions OK");
 }
}
''',
}

with TemporaryDirectory() as tmp:
    directory = Path(tmp)
    for name, content in fixtures.items():
        target = directory / name
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding='utf-8')
    subprocess.run(['javac', '--release', '8', '-encoding', 'UTF-8', '-d', tmp,
                    root / 'VoiceActions.java', root / 'SprintTelemetry.java', *fixtures], cwd=tmp, check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, 'dev.univ.nyanplay.Probe'], cwd=tmp, check=True)
