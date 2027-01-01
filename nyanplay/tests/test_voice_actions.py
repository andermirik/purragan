"""Drive the production command executor against an in-memory car. No Android operations or network."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
import sys

root = Path(__file__).resolve().parents[1]
fixtures = {
    'android/content/Intent.java': '''package android.content;
public class Intent {
 public Class<?> activity;
 public String target,extra;
 public int tab;
 public Intent(){}
 public Intent setClassName(String pkg,String name){target=pkg+"/"+name;return this;}
 public Intent putExtra(String key,int value){extra=key;tab=value;return this;}
 public int flags;
 public static final int FLAG_ACTIVITY_NEW_TASK=268435456;
 public Intent(Context context, Class<?> activity){this.activity=activity;}
 public Intent addFlags(int flags){this.flags|=flags;return this;}
}''',
    'android/content/Context.java': '''package android.content;
public class Context {
 public int fileAccesses;
 public java.io.File getFilesDir(){fileAccesses++;return new java.io.File(".");}
 public boolean available=true,launchDenied;
 public Intent started;
 public Context getPackageManager(){return this;}
 public Object resolveActivity(Intent intent,int flags){return available?this:null;}
 public void startActivity(Intent intent){if(launchDenied)throw new SecurityException();started=intent;}
}''',
    'android/util/Log.java': '''package android.util;
public class Log {public static int w(String tag,String message){return 0;}}''',
    'android/util/ArraySet.java': '''package android.util;
public class ArraySet<T> extends java.util.HashSet<T>{}''',
    'android/os/Build.java': '''package android.os;
public class Build { public static String DISPLAY="SWC.281O.test"; }''',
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
    'android/car/hardware/property/CarPropertyManager.java': '''package android.car.hardware.property;
public abstract class CarPropertyManager {
 public abstract <T>android.car.hardware.CarPropertyValue<T> getProperty(Class<T> type,int p,int a);
 public interface CarPropertyEventListener {
  void onChangeEvent(android.car.hardware.CarPropertyValue event);
  void onErrorEvent(int id,int area);
 }
 public abstract boolean registerListener(CarPropertyEventListener l,int id,float rate);
 public abstract void unregisterListener(CarPropertyEventListener l,int id);
 public abstract <T>android.car.hardware.CarPropertyValue<T> getProperty(int id,int area);
 public abstract <T>void setProperty(Class<T> type,int p,int a,T v);
}''',
    'dev/univ/nyanplay/Probe.java': '''package dev.univ.nyanplay;
import android.content.Context;
import android.car.hardware.CarPropertyValue;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.*;

class MainActivity {}
class SprintSpeed {static final int GEAR=557921322,SPEED=291504647,VALID=692073501;}
class IsgMemory {static final int IGNITION=289408009;}
class SonyDsp {static final int CONFIG=561049603;}
class InternetSession {
 static boolean held;
 static int exits;
 static boolean active(Context c){return held;}
 static void request(Context c,boolean enter,boolean launch){
  assert held && !enter && launch && c.started==null;
  exits++;
 }
}
class LocalWifiService {
 static boolean switching,busy;
 static boolean internetSwitching(){return switching;}
 static boolean isBusy(){return switching || busy;}
}
class UpdatePanel {
 static boolean active;
 static boolean downloading(){return active;}
}
class CarServiceAdapter extends android.car.hardware.property.CarPropertyManager {
 enum Status {CONNECTING,CONNECTED,DISCONNECTED}
 static int clients,closed;
 static CarServiceAdapter open(Context context,Runnable listener){clients++;return Probe.c;}
 void close(){closed++;}
 int connecting,managers;
 int registrations,retirements;
 boolean subscribe=true;
 Runnable onRegister,onSeat;
 byte[] response={10,45,1,25,(byte)139,2,3,4,5,6,7};
 CarPropertyEventListener listener;
 public boolean registerListener(CarPropertyEventListener l,int id,float rate){
  assert listener==null && id==561001556 && rate==0;
  registrations++;
  listener=l;
  // Cached value must never count as an answer.
  l.onChangeEvent(put(id,0,new byte[]{10,1,1,2,3}));
  if(onRegister!=null)onRegister.run();
  return subscribe;
 }
 public void unregisterListener(CarPropertyEventListener l,int id){
  assert l==listener && id==561001556;
  listener=null;retirements++;
 }
 public <T>CarPropertyValue<T> getProperty(int p,int a){
  assert p==557921322;
  return getProperty(null,p,a);
 }
 void event(int id,int area,byte[] reply,long offset,int status){
  CarPropertyValue<byte[]> value=new CarPropertyValue<>(id,area,reply);
  value.stamp=android.os.SystemClock.elapsedRealtimeNanos()+offset;
  value.status=status;listener.onChangeEvent(value);
 }
 Runnable afterQuery,afterRead;
 boolean switchEvs,delaySpoiler;
 Status status(){return connecting-->0?Status.CONNECTING:connected?Status.CONNECTED:Status.DISCONNECTED;}
 <T>T manager(String name,Class<T> cls){managers++;return cls.cast(manager(name));}
 final Map<String,CarPropertyValue<?>> values=new HashMap<>();
 final List<String> writes=new ArrayList<>();
 final List<Long> seatTimes=new ArrayList<>();
 int ignoreProperty,failProperty;
 int evs=2,opens,reads,readonly,absent,queries;
 CarServiceAdapter evsReply=this;
 List<CarServiceAdapter> evsData=Collections.singletonList(this);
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
  if(afterQuery!=null)afterQuery.run();
  return result;
 }
 public CarServiceAdapter sendMessage(int command){
  if(switchEvs)session++;
  if(command==1){opens++;if(!ignore)evs=1;}else assert command==3;
  return evsReply;
 }
 public List<CarServiceAdapter> getDataList(){return evsData;}
 public int getIntValue(){return evs;}
 <T>CarPropertyValue<T> put(int p,int a,T value){
  CarPropertyValue<T> v=new CarPropertyValue<>(p,a,value);values.put(p+":"+a,v);return v;
 }
 @SuppressWarnings("unchecked")
 public <T>CarPropertyValue<T> getProperty(Class<T> type,int p,int a){
  reads++;
  if(replace)session++;
  CarPropertyValue<T> result=(CarPropertyValue<T>)values.get(p+":"+a);
  if(afterRead!=null)afterRead.run();
  return result;
 }
 public <T>void setProperty(Class<T> type,int p,int a,T value){
  assert type.isInstance(value);
  if(p==561001556){
   assert a==0 && listener!=null && type==byte[].class;
   seatTimes.add(SystemClock.now);
   writes.add("seat="+Arrays.toString((byte[])value));
   if(fail)throw new IllegalStateException();
   if(onSeat!=null)onSeat.run();
   android.os.SystemClock.sleep(2);
   if(!ignore)event(p,0,response,0,0);
   return;
  }
  writes.add(p+":"+a+"="+value);
  if(fail || failProperty==p)throw new IllegalStateException();
  if(ignore || ignoreProperty==p)return;
  if(p==692121656){
   assert a==3 && (value.equals(1)||value.equals(2));
   put(p,3,value.equals(1)?101:1);
   if(delaySpoiler)put(p,4,value.equals(1)?2:3);
  }else if(p==356517136 || p==356517125 || p==356517130){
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
  c=new CarServiceAdapter();context.started=null;context.available=true;context.launchDenied=false;
  c.put(692073816,0,1);c.put(692073816,1,1);
  byte[] config=new byte[64];config[31]=16;config[63]=11;
  c.put(561049603,0,config);
  c.put(289408009,0,4);c.put(557921322,0,new Object[]{0,0});
  c.put(692073501,0,0);c.put(291504647,0,0f);
  c.put(557855830,16777216,2);c.put(322962692,1,1);c.put(322962692,2,1);
  for(int area:new int[]{1,4,16,64})c.put(356517131,area,0);
  c.put(356517139,1,0);
  c.put(358614275,1,29f);c.put(356517140,15,3);c.put(356517121,15,1);
  c.put(356517136,15,2);c.put(356517125,15,1);c.put(356517130,15,1);c.put(356517128,15,1);
  for(int area:new int[]{16,64,256,1024})c.put(322964416,area,0);
  c.put(557903927,16777216,100);c.put(557855232,0,177);
  c.put(291504904,0,340000f);
  c.put(692121656,3,1);c.put(692121656,4,1);
 }
 static VoiceActions.Result result(String text)throws Exception{
  VoiceActions.Result result=VoiceActions.run(context,c,text,()->true);
  assert result.outcome.startsWith("!")==result.packet.isEmpty():text;
  return result;
 }
 static String run(String text)throws Exception{return result(text).outcome;}
 static void ok(String text,String... writes)throws Exception{
  c.writes.clear();
  String result=run(text);
  assert !result.startsWith("!"):text+" "+result;
  assert c.writes.equals(Arrays.asList(writes)):text+" "+c.writes;
 }
 static String denied(String text)throws Exception{
  String result=run(text);
  assert result.startsWith("!"):text+" "+result;
  assert c.writes.isEmpty() && c.opens==0 && context.started==null:text+" "+c.writes;
  return result;
 }
 static void timeout(String text,long budget,String... writes)throws Exception{
  c.ignore=true;
  long start=android.os.SystemClock.now;
  assert run(text).equals("!Автомобиль не подтвердил результат");
  long elapsed=android.os.SystemClock.now-start;
  assert c.writes.equals(Arrays.asList(writes)):text+" "+c.writes;
  assert elapsed>=budget && elapsed<budget+250:text+" "+elapsed+" ms, "+c.reads+" reads";
 }
 static final String capture="seat=[9, 0, 0, 0, 0, 0, 0, 0, 0]";
 static String move(int slot){return "seat=[9, "+slot+", 0, 25, -117, 0, 0, 0, 0]";}
 static String save(int slot,int expected){
  return VoiceActions.saveSeat(context,c,slot,expected,()->true);
 }
 static void populate()throws Exception{
  for(int slot=1;slot<=3;slot++){
   reset();c.response[1]=(byte)slot;
   int expected=SeatProfiles.read(context,slot);
   assert save(slot,expected).equals("Профиль "+slot+" сохранён");
   assert c.writes.equals(Collections.singletonList(capture));
   assert c.reads==5 && c.queries==1 && c.registrations==1 && c.retirements==1;
   assert SeatProfiles.read(new Context(),slot)==((slot<<16)|25<<8|139);
  }
 }
 static void measure(int expected,long... delays){
  VoiceActions.SeatMove move=VoiceActions.lastSeatMove;
  long start=move==null?SystemClock.now:move.startedAt;
  int files=context.fileAccesses,clients=CarServiceAdapter.clients;
  int position=VoiceActions.measureSeat(context,move,()->context.available);
  assert position==expected:position+" vs "+expected;
  assert context.fileAccesses==files && !VoiceActions.seatInUse();
  assert c.writes.equals(Collections.nCopies(delays.length,capture)):c.writes;
  for(int i=0;i<delays.length;i++)assert c.seatTimes.get(i)-start==delays[i]:c.seatTimes;
  assert c.listener==null && c.registrations==c.retirements;
  assert CarServiceAdapter.clients==clients+1 && CarServiceAdapter.closed==clients+1;
 }
 static void measurements()throws Exception{
  int first=SeatProfiles.read(context,1),second=SeatProfiles.read(context,2);
  Integer[] slots={first,first,second};
  assert SeatProfiles.canMatch(slots) && SeatProfiles.match(slots,first)==0;
  assert SeatProfiles.match(slots,second)==3 && SeatProfiles.match(slots,second+1)==0;
  for(Integer[] unavailable:new Integer[][]{{0,-1,0},{first,first,0},{first,null,second}}){
   assert !SeatProfiles.canMatch(unavailable);
   assert SeatProfiles.match(unavailable,first)==0 && SeatProfiles.match(unavailable,0)==0;
  }
  slots=new Integer[]{-1,second,0};
  assert SeatProfiles.canMatch(slots) && SeatProfiles.match(slots,second)==2 && SeatProfiles.match(slots,-1)==0;

  reset();c.response[1]=1;assert VoiceActions.lastSeatMove==null;measure(first,0L);
  reset();c.readonly=561001556;measure(0);
  reset();c.onRegister=()->context.available=false;measure(0);
  reset();c.onSeat=()->c.session++;measure(0,0L);
  reset();c.onSeat=()->context.available=false;c.ignore=true;
  long start=SystemClock.now;
  measure(0,0L);assert SystemClock.now-start>=1000; // drain even on cancellation
  reset();c.onSeat=()->{
   assert VoiceActions.seatInUse();
   assert VoiceActions.lastSeatMove.target==second && VoiceActions.lastSeatMove.startedAt==SystemClock.now;
   assert VoiceActions.measureSeat(context,VoiceActions.lastSeatMove,()->true)==0;
  };
  int clients=CarServiceAdapter.clients;
  ok("recall:2",move(2));
  assert CarServiceAdapter.clients==clients;
  VoiceActions.SeatMove move=VoiceActions.lastSeatMove;
  reset();c.onSeat=()->c.response[1]=(byte)Math.min(2,c.writes.size());
  measure(second,2000L,5000L,9000L); // pass slot 1, confirm the second reading
  assert c.queries==1 && c.reads==13 && VoiceActions.lastSeatMove==move;
  assert !move.pending();
  reset();c.response[1]=1;measure(first,SystemClock.now-move.startedAt); // a subsequent adjustment is visible immediately on re-entry
  VoiceActions.lastSeatMove=move=new VoiceActions.SeatMove(second);
  SystemClock.sleep(6000);
  reset();c.response[1]=1;measure(first,9000L); // entering late skips past deadlines
  reset();c.response[1]=1;measure(first,SystemClock.now-move.startedAt); // old target no longer constrains a fresh reading
  reset();VoiceActions.lastSeatMove=new VoiceActions.SeatMove(second);
  clients=CarServiceAdapter.clients;
  assert VoiceActions.measureSeat(context,move,()->true)==0;
  assert VoiceActions.measureSeat(context,VoiceActions.lastSeatMove,()->false)==0;
  assert c.reads==0 && c.writes.isEmpty() && CarServiceAdapter.clients==clients;
  c.response[1]=1;measure(first,2000L,5000L,9000L);
  assert c.queries==1 && c.reads==13;
  reset();VoiceActions.lastSeatMove=new VoiceActions.SeatMove(second);
  c.response=new byte[]{9};measure(0,2000L); // stop immediately on rejection
  reset();c.response[1]=1;c.onSeat=()->c.put(557921322,0,new Object[]{0,1});
  measure(0,5000L);assert c.registrations==2; // recheck interlocks before each request
  reset();VoiceActions.lastSeatMove=new VoiceActions.SeatMove(second);
  c.onSeat=()->VoiceActions.lastSeatMove=new VoiceActions.SeatMove(first);
  c.response[1]=2;measure(0,2000L); // superseded before reply
  reset();c.response[1]=2;
  long leave=SystemClock.now+3000;
  assert VoiceActions.measureSeat(context,VoiceActions.lastSeatMove,()->SystemClock.now<leave)==0;
  assert SystemClock.now<leave+200 && c.writes.equals(Collections.singletonList(capture));
  assert c.listener==null && CarServiceAdapter.clients==CarServiceAdapter.closed;

  // An explicit command may start while a reading is in flight. Its request
  // must wait for that reply, and the obsolete reading must not be shown.
  reset();VoiceActions.lastSeatMove=new VoiceActions.SeatMove(first);
  c.response[1]=1;
  CountDownLatch ready=new CountDownLatch(1);
  FutureTask<String> recall=new FutureTask<>(()->run("recall:2"));
  c.onSeat=()->{
   c.onSeat=null;c.afterQuery=ready::countDown;
   new Thread(recall).start();
   try{assert ready.await(2,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}
   assert VoiceActions.seatInUse();
  };
  assert VoiceActions.measureSeat(context,VoiceActions.lastSeatMove,()->true)==0;
  assert recall.get(2,TimeUnit.SECONDS).contains("принята");
  assert c.writes.equals(Arrays.asList(capture,move(2))) && c.retirements==2 && !VoiceActions.seatInUse();
  assert VoiceActions.lastSeatMove.target==second && CarServiceAdapter.clients==CarServiceAdapter.closed;
 }
 static VoiceActions.Result dispatch(String packet)throws Exception{
  return VoiceActions.dispatch(context,c,packet,()->true);
 }
 static void partial(String packet,String kept,String... writes)throws Exception{
  VoiceActions.Result result=dispatch(packet);
  assert result.partial && result.packet.equals(kept) && !result.outcome.startsWith("!"):packet+" "+result.packet+" "+result.outcome;
  assert c.writes.equals(Arrays.asList(writes)):packet+" "+c.writes;
  assert !VoiceActions.seatInUse();
 }
 static void compounds()throws Exception{
  String wheel="692073816:0=2";
  String seat="356517131:1=3";
  for(String blocked:new String[]{"roof:open","save:2","camera carplay","ac:on hvac:off",
    "seat:driver:on ventilation:on","window:front:25 window:driver:0","fan:4 auto:on",
    "auto:on defog:on","climate:25 delta:-1","recall:2 recall:3"}){
   reset();partial(blocked+" wheel:on","wheel:on",wheel);
   assert c.opens==0 && context.started==null;
  }
  reset();c.readonly=356517131;partial("seat:driver:2 wheel:on","wheel:on",wheel);
  assert c.queries==1 && c.managers==1;
  reset();c.absent=624957704;partial("wheel:on fan:5","wheel:on",wheel);
  reset();c.evsReply=null;partial("camera wheel:on","wheel:on",wheel);
  reset();context.available=false;partial("carplay wheel:on","wheel:on",wheel);
  reset();c.connected=false;partial("wheel:on carplay","carplay");
  assert context.started!=null;
  reset();c.afterQuery=()->c.session++;
  assert dispatch("wheel:on carplay").packet.isEmpty() && context.started==null;
  reset();LocalWifiService.switching=true;partial("wheel:on carplay","wheel:on",wheel);
  LocalWifiService.switching=false;
  reset();c.put(291504904,0,Float.NaN);partial("wheel:on status:range","wheel:on",wheel);
  reset();c.put(692073816,1,2);partial("wheel:on seat:driver:on","seat:driver:3",seat);
  reset();c.put(692121656,4,2);partial("wheel:on spoiler:up","wheel:on",wheel);
  reset();c.put(322964416,16,0).status=1;partial("window:all:100 wheel:on","wheel:on",wheel);
  reset();c.put(358614275,1,17.5f);partial("wheel:on delta:-1","wheel:on",wheel);
  reset();c.failProperty=692073816;partial("wheel:on seat:driver:on","seat:driver:3",wheel,seat);
  reset();c.ignoreProperty=322964416;
  long now=SystemClock.now;
  partial("window:driver:50 window:passenger:25 wheel:on","wheel:on","322964416:16=50","322964416:64=25",wheel);
  assert SystemClock.now-now>=5000 && SystemClock.now-now<5300;
  reset();c.afterQuery=()->c.session++;
  assert dispatch("wheel:on seat:driver:on").packet.isEmpty() && c.writes.isEmpty();
  reset();assert VoiceActions.dispatch(context,c,"wheel:on seat:driver:on",()->c.writes.isEmpty()).packet.isEmpty();
  assert c.writes.equals(Collections.singletonList(wheel));
  reset();assert dispatch("wheel:on seat:driver:99").packet.isEmpty() && c.writes.isEmpty();
  reset();assert dispatch("wheel:on wheel:off").packet.isEmpty() && c.writes.isEmpty();
  reset();assert dispatch("wheel:on wheel:on").packet.equals("wheel:on") && c.writes.size()==1;
  reset();assert dispatch("status:engine status:range").outcome.contains("340 км");
  reset();
  VoiceActions.Result overlay=dispatch("window:front:25 delta:-2 status:engine");
  assert overlay.samples.get("engine").intValue()==85;
  assert overlay.samples.get("climate").floatValue()==29;
  assert overlay.samples.get("driver").intValue()==0 && overlay.samples.get("passenger").intValue()==0;
  assert overlay.packet.contains("climate:27");
  reset();c.readonly=358614275;
  overlay=dispatch("climate:22 wheel:on");
  assert overlay.partial && overlay.samples.isEmpty() && overlay.packet.equals("wheel:on");
  reset();c.connecting=1000;now=SystemClock.now;
  assert dispatch("wheel:on seat:driver:on").packet.isEmpty() && c.writes.isEmpty();
  assert SystemClock.now-now<=8030 && c.reads==0;
  reset();assert dispatch("hvac:on climate:23 wheel:on").outcome.equals("Выполнено действий · 3");
  reset();c.readonly=356517125;c.put(356517136,15,1);
  partial("hvac:on climate:23 ac:on","hvac:on climate:23","356517136:15=3","358614275:1=23.0");
  reset();c.readonly=358614275;c.put(356517136,15,1);
  partial("hvac:on climate:23 wheel:on","wheel:on",wheel);
  reset();c.readonly=358614275;c.put(356517136,15,1);
  partial("hvac:on climate:23 ac:on","ac:on","356517125:15=3");
  reset();int clients=CarServiceAdapter.clients;
  String pack="wheel:on seat:driver:on";
  assert VoiceActions.dispatch(context,null,pack,()->true).packet.equals("wheel:on seat:driver:3");
  assert c.writes.equals(Arrays.asList(wheel,seat)) && c.queries==1 && c.managers==1;
  assert CarServiceAdapter.clients==clients+1 && CarServiceAdapter.closed==clients+1;
  c.writes.clear();
  assert !dispatch(pack).partial && c.writes.isEmpty() && c.queries==1;
  System.out.println("Compound dispatch: independent failures, conflict groups, generation, shared deadline and no replay OK");
 }
 static void profiles()throws Exception{
  reset();
  assert VoiceActions.run(context,null,"recall:1",()->true).outcome.contains("сохраните");
  assert c.reads==0 && CarServiceAdapter.clients==0;
  denied("recall:1 wheel:on");
  reset();partial("recall:1 wheel:on","wheel:on","692073816:0=2");
  populate();
  reset();c.put(557921322,0,new Object[]{0,2});
  partial("recall:1 wheel:on","wheel:on","692073816:0=2");
  assert c.retirements==1;
  reset();c.response=new byte[]{9};
  partial("recall:1 wheel:on","wheel:on",move(1),"692073816:0=2");
  reset();VoiceActions.lastSeatMove=null;
  measurements();
  reset();VoiceActions.lastSeatMove=null;
  c.response[1]=1;c.response[3]=0;
  assert save(1,SeatProfiles.read(context,1)).contains("сохранён");
  c.writes.clear();
  String minimum="seat=[9, 1, 0, 0, -117, 0, 0, 0, 0]";
  VoiceActions.Result same=result("recall:1");
  assert same.outcome.contains("принята") && same.packet.equals("recall:1");
  assert c.writes.equals(Collections.singletonList(minimum));
  ok("wheel:on recall:1",minimum,"692073816:0=2");
  c.response[3]=1;
  ok("recall:1",minimum);
  VoiceActions.SeatMove original=VoiceActions.lastSeatMove;
  reset();c.response=new byte[]{10}; // A move needs only an ACK, not coordinates.
  ok("recall:1",minimum);
  assert VoiceActions.lastSeatMove!=original && VoiceActions.lastSeatMove.pending();
  reset();c.response[1]=1;
  c.onSeat=()->c.response[3]=(byte)(c.writes.size()==1?0:1);
  measure((1<<16)|(1<<8)|139,2000L,5000L,9000L);
  assert !VoiceActions.lastSeatMove.reached();
  reset();c.response[1]=1;c.response[3]=0;
  VoiceActions.lastSeatMove=new VoiceActions.SeatMove(original.target);
  measure(original.target,2000L,5000L);
  assert VoiceActions.lastSeatMove.reached();
  populate();
  for(int slot=1;slot<=3;slot++){
   reset();
   VoiceActions.lastSeatMove=null;
   String recall="recall:"+slot;
   VoiceActions.Result result=VoiceActions.run(context,null,recall,()->true);
   assert result.packet.equals(recall) && result.outcome.contains("принята"):result.outcome;
   assert context.started==null && c.writes.equals(Collections.singletonList(move(slot)));
   assert c.reads==5 && c.queries==1 && c.registrations==1 && c.retirements==1;
   assert CarServiceAdapter.clients==CarServiceAdapter.closed;
  }
  reset();ok("seat:driver:3 recall:2",move(2),"356517131:1=3");
  reset();ok("recall:2 camera",move(2));assert c.opens==1;
  reset();ok("carplay recall:3",move(3));assert context.started.activity==MainActivity.class;
  reset();denied("recall:1 recall:3");denied("wheel:on recall:2 bad");
  reset();c.readonly=561001556;denied("wheel:on recall:1");assert c.registrations==0;
  reset();c.subscribe=false;denied("recall:2");assert c.retirements==1;
  reset();c.onRegister=()->c.session++;denied("recall:1");
  reset();c.onRegister=()->c.put(557921322,0,new Integer[]{0,1});denied("wheel:on recall:2");
  int old=SeatProfiles.read(context,1);
  assert save(1,old).startsWith("!") && c.writes.isEmpty();
  reset();c.put(289408009,0,2);denied("recall:2");
  reset();c.put(692073501,0,1);denied("recall:2");
  reset();c.put(557921322,0,new Object[]{1,0});denied("recall:2");
  reset();c.put(557921322,0,new Object[]{0});denied("recall:2");
  for(float speed:new float[]{Float.NaN,-1,4,60,Float.POSITIVE_INFINITY}){
   reset();c.put(291504647,0,speed);denied("wheel:on recall:2");
  }
  reset();c.put(291504647,0,3f);c.put(557921322,0,new Integer[]{0,0});
  ok("recall:3",move(3));
  reset();c.put(561049603,0,new byte[63]);denied("recall:1");
  for(int variant:new int[]{10,12,15}){
   reset();byte[] config=new byte[64];config[63]=(byte)variant;
   if(variant!=12)config[31]=16;
   c.put(561049603,0,config);denied("recall:1");
  }
  reset();android.os.Build.DISPLAY="SWC.202.test";denied("recall:1");android.os.Build.DISPLAY="SWC.281O.test";
  reset();assert save(1,0).startsWith("!") && c.writes.isEmpty();
  for(byte[] answer:new byte[][]{{9},{10},{10,0,0,0,0},{10,3,0,-1,2},{10,1,2,3},{6,2,3,4,5}}){
   reset();c.response=answer;
   assert save(1,old).startsWith("!") && c.writes.equals(Collections.singletonList(capture));
   assert SeatProfiles.read(context,1)==old && c.retirements==1;
  }
  reset();c.ignore=true;
  c.onSeat=()->{
   byte[] response={10,91,0,99,65};
   c.event(561001556,0,response,-1,0);
   c.event(561001556,0,response,1000000000,0);
   c.event(561001556,1,response,0,0);
   c.event(561001555,0,response,0,0);
   assert save(2,0).contains("Уже");
  };
  long start=android.os.SystemClock.now;
  assert save(1,old).startsWith("!") && android.os.SystemClock.now-start>=1000;
  assert SeatProfiles.read(context,1)==old && c.writes.size()==1 && c.retirements==1;
  reset();c.onSeat=()->c.session++;
  assert save(1,old).startsWith("!") && SeatProfiles.read(context,1)==old;
  reset();assert VoiceActions.saveSeat(context,c,1,old,()->c.writes.isEmpty()).startsWith("!");
  assert SeatProfiles.read(context,1)==old && c.retirements==1;
  reset();VoiceActions.lastSeatMove=null;c.response=new byte[]{9};
  assert run("wheel:on recall:1").startsWith("!") && c.writes.equals(Collections.singletonList(move(1)));
  reset();c.ignore=true;
  assert run("wheel:on recall:1").contains("не подтвердило") && c.writes.equals(Collections.singletonList(move(1)));
  reset();c.fail=true;start=android.os.SystemClock.now;
  assert run("recall:1").startsWith("!") && c.writes.size()==1 && c.retirements==1;
  assert android.os.SystemClock.now-start>=1000; // failure after possible send
  reset();c.put(291504647,0,3.9f);ok("recall:3",move(3));
  reset();c.onSeat=()->c.listener.onErrorEvent(561001556,0);
  assert run("recall:1").startsWith("!") && c.writes.size()==1;
  reset();c.response[1]=1;
  java.io.File temp=new java.io.File(context.getFilesDir(),"driver-seat-1.tmp");
  assert temp.mkdir();
  assert !save(1,old).startsWith("!") && temp.isDirectory(); // equal, no disk write
  c.response[1]=82;assert save(1,old).startsWith("!") && SeatProfiles.read(context,1)==old;
  assert !save(1,old).startsWith("!") && SeatProfiles.read(context,1)!=old;
  java.io.File target=new java.io.File(context.getFilesDir(),"driver-seat-1");
  try(java.io.RandomAccessFile f=new java.io.RandomAccessFile(target,"rw")){f.seek(2);f.writeByte(9);}
  reset();denied("recall:1");
  assert SeatProfiles.read(context,1)==-1 && SeatProfiles.read(context,2)>0;
  assert !save(1,-1).startsWith("!");
  System.out.println("Seat memory: profiles, interlocks, stale replies, concurrency, storage and recovery OK");
 }
 public static void main(String[] args)throws Exception{
  reset();
  String comfort="wheel:on seat:driver:on seat:rear_left:on delta:-5.5 fan_delta:2";
  assert result(comfort).packet.equals("wheel:on seat:driver:3 seat:rear_left:2 climate:23.5 fan:5");
  reset();
  c.put(358614275,1,18f);c.put(356517140,15,8);c.put(356517139,1,3);
  assert result("delta:-1 fan_delta:1 ventilation:on window:all:0").packet.equals(
    "climate:18 fan:8 ventilation:3 window:all:0");
  assert c.queries==0 && c.writes.isEmpty() && c.reads==7;
  reset();
  c.put(356517140,15,9);
  denied("fan_delta:-1");
  ok("fan:2","624957704:15=2");
  c.put(356517140,15,9);
  ok("fan_delta:1","624957704:15=1");
  reset();
  for(int invalid:new int[]{-1,10}){c.put(356517140,15,invalid);denied("fan:2");}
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
  for(String text:new String[]{null,"","-","wheel:on  seat:driver:on","seat:passenger:1 save:1","seat:driver:3 recall:4",
   "recall:0","recall:02","recall:3 recall:1","recall:1 camera","carplay recall:3","save:2",
   "wheel:on trunk:open","trunk:close","roof:open","spoiler:open","wheel:on window:all:101","window:rear:-1",
   "seat:driver:0","seat:rear_left:3","seat:rear_right:1 seat:rear_right:off","seat:unknown:on","ventilation:passenger:on",
   "seat:driver:on ventilation:on","window:driver:25 window:front:25","auto:on fan_delta:2","auto:on defog:on",
   "hvac:off direction:face","hvac:off climate:20","carplay camera","carplay anything","camera wheel:off:1",
   "wheel:on wheel:off","wheel:on fan_delta:8","delta:0","climate:17","climate:20.25","climate:NaN","climate:22.0",
   "climate:28 delta:1","ac:start","status:unknown"})denied(text);
  context.available=false;denied("wheel:on carplay");
  denied("seat:driver:3 recall:2");
  profiles();
  compounds();
  reset();c.evsReply=null;
  assert denied("seat:driver:2 camera").equals("!Камеры недоступны");
  c.evsReply=c;c.evsData=null;
  assert denied("seat:driver:2 camera").equals("!Нет данных от камер");
  c.evsData=Collections.emptyList();
  assert denied("seat:driver:2 camera").equals("!Нет данных от камер");
  c.evsData=Collections.singletonList(null);
  assert denied("seat:driver:2 camera").equals("!Нет данных от камер");
  reset();c.evs=0;
  assert denied("seat:driver:2 camera").equals("!Нет данных от камер");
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
  assert VoiceActions.run(context,c,"wheel:on",()->false).outcome.startsWith("!");
  assert c.writes.isEmpty() && c.reads==0;
  assert VoiceActions.run(context,c,"wheel:on seat:driver:on",()->c.writes.isEmpty()).outcome.startsWith("!");
  assert c.writes.equals(Collections.singletonList("692073816:0=2"));
  reset();c.ignore=true;
  assert run("ac:on carplay").startsWith("!") && c.writes.size()==1 && context.started==null;
  assert run("camera").startsWith("!") && c.opens==1;
  reset();c.fail=true;
  assert run("seat:driver:1 wheel:on").startsWith("!") && c.writes.size()==1;
  reset();
  c.connecting=80;
  ok("window:driver:37","322964416:16=37");
  assert c.managers==1;
  reset();c.connecting=1000;denied("wheel:on");assert c.reads==0;
  long cancelAt=android.os.SystemClock.now+60;
  assert VoiceActions.run(context,c,"wheel:on",()->android.os.SystemClock.now<cancelAt).outcome.startsWith("!");
  assert c.reads==0 && c.writes.isEmpty() && android.os.SystemClock.now==cancelAt;
  reset();c.connected=false;ok("carplay");assert c.managers==0;
  reset();InternetSession.held=true;
  LocalWifiService.switching=true;denied("wheel:on carplay");
  LocalWifiService.switching=false;LocalWifiService.busy=true;denied("carplay");
  LocalWifiService.busy=false;UpdatePanel.active=true;denied("wheel:on carplay");
  UpdatePanel.active=false;assert InternetSession.exits==0;reset();
  ok("carplay");assert InternetSession.exits==1 && context.started==null && c.managers==0;
  reset();InternetSession.held=false;
  c.afterQuery=()->InternetSession.held=true;
  assert run("wheel:on carplay").startsWith("!") && InternetSession.exits==1 && context.started==null;
  InternetSession.held=false;
  reset();c.afterQuery=()->c.session++;denied("wheel:on");
  reset();c.switchEvs=true;denied("camera");
  reset();
  c.put(358614275,1,17.5f);denied("wheel:on delta:-1");ok("delta:1","358614275:1=18.5");
  reset();c.put(358614275,1,32.5f);denied("delta:1");ok("delta:-1","358614275:1=31.5");
  reset();c.put(356517140,15,0);denied("fan_delta:-1");ok("fan_delta:1","624957704:15=1");
  reset();
  assert run("status:range").equals("?Запас хода · 340 км");
  assert c.queries==0 && c.reads==1 && c.writes.isEmpty();
  assert run("wheel:on status:range").equals("?Запас хода · 340 км");
  assert c.writes.equals(Collections.singletonList("692073816:0=2"));
  reset();c.put(291504904,0,450f);assert run("status:range").equals("?Запас хода · <1 км");
  c.put(291504904,0,0f);assert run("status:range").equals("?Запас хода · 0 км");
  for(float v:new float[]{-1f,Float.NaN,Float.POSITIVE_INFINITY}){
    c.put(291504904,0,v);denied("wheel:on status:range");
  }
  reset();ok("spoiler:down");assert c.queries==0 && c.reads==2;
  ok("spoiler:up","692121656:3=1");ok("spoiler:up");ok("spoiler:down","692121656:3=2");
  reset();c.put(692121656,3,95);ok("spoiler:up");
  c.put(692121656,4,2);denied("wheel:on spoiler:up");
  reset();c.put(692121656,3,0);denied("wheel:on spoiler:down");
  reset();c.put(692121656,3,41);denied("spoiler:down");
  reset();c.afterQuery=()->c.put(692121656,4,2);denied("spoiler:up");
  reset();c.ignore=true;assert run("spoiler:up").startsWith("!") && c.writes.size()==1;
  reset();c.delaySpoiler=true;
  assert run("spoiler:up").startsWith("!") && c.writes.size()==1;
  reset();c.delaySpoiler=true;
  long stoppedAt=android.os.SystemClock.now+100;
  c.afterRead=()->{if(android.os.SystemClock.now>=stoppedAt)c.put(692121656,4,1);};
  ok("spoiler:up","692121656:3=1");
  assert android.os.SystemClock.now>=stoppedAt;
  // The wheel returned to off while the wing was still moving.
  reset();c.delaySpoiler=true;
  long start=android.os.SystemClock.now;
  c.afterRead=()->{
   if(android.os.SystemClock.now>start){
    c.put(692121656,4,1);c.put(692073816,0,1);
   }
  };
  assert run("wheel:on spoiler:up carplay").startsWith("!");
  assert c.writes.size()==2 && context.started==null;
  // Only an actual body command needs time for a motor to move.
  reset();ok("window:all:0");
  assert c.reads==4 && c.queries==0 && c.writes.isEmpty();
  reset();timeout("window:all:0 wheel:on",1500,"692073816:0=2");
  reset();c.put(557903927,16777216,0);
  timeout("shade:close wheel:on",1500,"692073816:0=2");
  reset();timeout("spoiler:down wheel:on",1500,"692073816:0=2");
  reset();c.afterQuery=()->c.put(692121656,3,101);
  timeout("spoiler:up wheel:on",1500,"692073816:0=2");
  reset();timeout("window:driver:25",5000,"322964416:16=25");
  reset();timeout("shade:close",5000,"557903927:16777216=103");
  reset();timeout("spoiler:up",5000,"692121656:3=1");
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
                    root / 'VoiceActions.java', root / 'SeatProfiles.java', root / 'VoiceNluData.java',
                    root / 'VoiceNluQuestion.java', root / 'VoiceNluWords.java', root / 'VoiceNluPlan.java',
                    root / 'SprintTelemetry.java', *fixtures], cwd=tmp, check=True)
    subprocess.run(['java', '-ea', '-cp', tmp, 'dev.univ.nyanplay.Probe'], cwd=tmp, check=True)

    # Optional host test with the installed NLU directory, no microphone or vehicle.
    if len(sys.argv)==3:
        jar,nlu=[Path(value).resolve() for value in sys.argv[1:]]
        mixed=directory/'Mixed.java'
        mixed.write_text('''package dev.univ.nyanplay;
import java.io.File;
import java.util.Arrays;
public class Mixed extends Probe {
 static void check(VoiceNlu voice,String phrase,String kept,String... writes)throws Exception{
  voice.reset();
  String command=voice.accept(phrase);
  assert !command.isEmpty() && !command.startsWith("?") && voice.pendingTarget().isEmpty():phrase;
  VoiceActions.Result result=dispatch(command);
  assert kept.equals(result.packet):phrase+" "+command+" "+result.packet+" "+result.outcome;
  assert voice.skipped() || result.partial:phrase;
  assert c.writes.equals(Arrays.asList(writes)):phrase+" "+c.writes;
 }
 public static void main(String[] args)throws Exception{
  try(VoiceNlu voice=new VoiceNlu(new File(args[0]))){
   String wheel="692073816:0=2";
   for(String phrase:new String[]{"открой люк и включи обогрев руля",
    "включи обогрев руля и сохрани профиль два","включи обогрев руля и вызови профиль два",
    "включи обогрев руля и включи вентиляцию кресла пассажира","открой окно и включи обогрев руля",
    "включи обогрев руля и открой окно и закрой все окна","поставь климат на 23 и поставь климат на 25 и включи обогрев руля"}){
    reset();check(voice,phrase,"wheel:on",wheel);
   }
   reset();c.put(291504904,0,Float.NaN);
   check(voice,"включи обогрев руля и скажи запас хода","wheel:on",wheel);
   reset();c.put(692121656,4,2);
   check(voice,"включи обогрев руля и подними спойлер","wheel:on",wheel);
   reset();check(voice,"включи обогрев руля и выключи обогрев руля и включи кондиционер","ac:on","356517125:15=3");
   populate();reset();c.put(557921322,0,new Object[]{0,2});
   check(voice,"включи обогрев руля и вызови профиль два","wheel:on",wheel);
   assert c.retirements==1;
   System.out.println("v33 mixed commands to simulated vehicle OK");
  }
 }
}''',encoding='utf-8')
        cp=f'{tmp}:{jar}'
        subprocess.run(['javac','--release','8','-encoding','UTF-8','-cp',cp,'-d',tmp,
                        *root.glob('VoiceNlu*.java'),mixed],cwd=tmp,check=True)
        (directory/'mixed').mkdir()
        subprocess.run(['java','-ea','-cp',cp,'dev.univ.nyanplay.Mixed',nlu],cwd=directory/'mixed',check=True)

    # Optional release run: host ONNX Runtime JAR, voice-v1 archives, synthetic wheel + seat WAV.
    if len(sys.argv)==4:
        jar,archives,wav=[Path(value).resolve() for value in sys.argv[1:]]
        integration=directory/'BundleActions.java'
        integration.write_text('''package dev.univ.nyanplay;
import java.io.File;
import java.util.Arrays;
public class BundleActions extends Probe {
 public static void main(String[] args)throws Exception{
  VoiceFiles files=VoiceBundleTest.install(new File("install"),new File(args[0]),new File(args[1]));
  try(VoiceEngine engine=new VoiceEngine(files)){
   reset();
   String text=engine.asr.recognize(VoiceBundleTest.utterance(engine.asr,new File(args[2])));
   ok(engine.nlu.accept(text),"692073816:0=2","356517131:1=3");
   populate();
   for(int slot=1;slot<=3;slot++){
    reset();
    String number=new String[]{"один","два","три"}[slot-1];
    ok(engine.nlu.accept("включи профиль "+number),move(slot));
    assert engine.nlu.accept("вызови профиль кресла").startsWith("?");
    ok(engine.nlu.accept(number),move(slot));
    assert engine.nlu.accept("вызови профиль кресла").startsWith("?");
    assert Arrays.equals(engine.nlu.choices(),new String[]{"Профиль 1","Профиль 2","Профиль 3"});
    ok(engine.nlu.select(slot-1),move(slot));
    assert engine.nlu.select(slot-1).equals("cancel");
   }
   reset();
   ok(engine.nlu.accept("вызови второй профиль кресла"),move(2));
   reset();
   ok(engine.nlu.accept("включи профиль два и включи обогрев руля"),move(2),"692073816:0=2");
   reset();
   assert engine.nlu.accept("сохрани профиль два").isEmpty();
   reset();
   ok(engine.nlu.accept("включи руль"),"692073816:0=2");
   ok(engine.nlu.accept("выключи руль"),"692073816:0=1");
   assert engine.nlu.accept("включи обогрев руля и сидений").startsWith("?");
   ok(engine.nlu.select(1),"692073816:0=2","356517131:4=3");
   assert engine.nlu.accept("выключи руль и сиденье").startsWith("?");
   ok(engine.nlu.accept("пассажирское"),"692073816:0=1","356517131:4=0");
   assert engine.nlu.accept("обогрев руля уже включи").startsWith("?");
   assert engine.nlu.select(1).equals("cancel");
   assert engine.nlu.accept("обогрев руля уже включи").startsWith("?");
   ok(engine.nlu.accept("да"),"692073816:0=2");
   reset();
   ok(engine.nlu.accept("включи обогрев обоих стекол"),"557855830:16777216=1","322962692:2=2");
   reset();
   ok(engine.nlu.accept("включи подогрев задних сидений на максимум"),"356517131:16=2","356517131:64=2");
   reset();
   c.put(356517125,15,2);c.put(356517131,1,3);
   ok(engine.nlu.accept("выключи подогрев водительского сиденья и кондиционер"),
      "356517125:15=3","356517131:1=0");
   reset();
   assert engine.nlu.accept("открой окно на четверть").equals("?Какое окно открыть?");
   ok(engine.nlu.accept("все"),"322964416:16=25","322964416:64=25","322964416:256=25","322964416:1024=25");
   ok(engine.nlu.accept("открой мое окно на тридцать семь процентов"),"322964416:16=37");
   reset();
   assert engine.nlu.accept("открой окно на четверть").startsWith("?");
   ok(engine.nlu.select(2),"322964416:256=25");
   reset();
   ok(engine.nlu.accept("слегка подогрей мое кресло"),"356517131:1=1");
   reset();
   assert engine.nlu.accept("включи вентиляцию на вторую ступень").startsWith("?");
   ok(engine.nlu.select(0),"356517139:1=2");
   reset();
   assert engine.nlu.accept("включи обогрев заднего").startsWith("?");
   ok(engine.nlu.accept("стекла"),"322962692:2=2");
   reset();
   c.put(356517128,15,2);
   ok(engine.nlu.accept("верни подачу наружного воздуха"),"356517128:15=1");
   reset();
   c.put(356517128,15,0);
   ok(engine.nlu.accept("включи наружный воздух и кондиционер"),"356517125:15=3","356517128:15=1");
   ok(engine.nlu.accept("выключи наружный воздух и кондиционер"),"356517125:15=3","356517128:15=0");
   ok(engine.nlu.accept("включи подачу наружного воздуха и подними спойлер"),"356517128:15=1","692121656:3=1");
   reset();
   ok(engine.nlu.accept("открой левые окна на четверть"),"322964416:16=25","322964416:256=25");
   reset();
   assert engine.nlu.accept("открой окно на 37 процентов").startsWith("?");
   ok(engine.nlu.accept("переднее левое и заднее правое"),"322964416:16=37","322964416:1024=37");
   reset();
   c.put(356517136,15,1);
   ok(engine.nlu.accept("включи климат на 23,5"),"356517136:15=3","358614275:1=23.5");
   reset();
   c.put(356517131,4,3);c.put(356517131,64,1);
   ok(engine.nlu.accept("у пассажира спереди и за ним подогрев сидений отключи"),
      "356517131:4=0","356517131:64=0");
   reset();
   ok(engine.nlu.accept("открой спойлер"),"692121656:3=1");
   ok(engine.nlu.accept("выключи спойлер"),"692121656:3=2");
   assert run(engine.nlu.accept("какой запас хода")).equals("?Запас хода · 340 км");
   VoiceNluData data=new VoiceNluData(files.dir("nlu"));
   populate();
   int accepted=0,blocked=0,profiles=0;
   for(int i=0;i<data.targets.size();i++){
    String key=data.targets.get(i);
    for(String value:data.values.get(i)){
     reset();
     String command=VoiceNluData.code(key,value);
     if(key.equals("recall")){
      ok(command,move(Integer.parseInt(value)));profiles++;
     }else if(key.equals("roof") || key.equals("trunk")){
      denied(command);blocked++;
     }else{
      String result=run(command);
      assert !result.startsWith("!"):command+" "+result;
      accepted++;
     }
    }
   }
   System.out.println("WAV to simulated vehicle OK. Packet variants accepted="+accepted+" profiles="+profiles+" unavailable="+blocked);
  }
 }
}''',encoding='utf-8')
        cp=f'{tmp}:{jar}'
        sources=[*root.glob('VoiceNlu*.java'),*root.glob('VoiceAsr*.java'),root/'VoiceFiles.java',
                 root/'VoiceEngine.java',root/'ReleaseDownload.java',root/'tests/VoiceBundleTest.java',integration]
        subprocess.run(['javac','--release','8','-encoding','UTF-8','-cp',cp,'-d',tmp,*sources],cwd=tmp,check=True)
        subprocess.run(['java','-ea','-cp',cp,'dev.univ.nyanplay.BundleActions',root.parent/'voice/parts.txt',
                        archives,wav],cwd=tmp,check=True)
