"""Exercise the production bridge and root-runner guards with in-memory Android/shell stand-ins."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
files={
'org/json/JSONException': 'public class JSONException extends Exception {public JSONException(){super();}}',
'org/json/JSONObject': r'''import java.util.*;
public class JSONObject {
 public static final Object NULL=new Object(){public String toString(){return "null";}};
 final Map<String,Object> data=new LinkedHashMap<>();
 public JSONObject(){}
 public JSONObject(String s)throws JSONException {
  Parser p=new Parser(s);JSONObject o=p.object();p.ws();if(p.i!=s.length())throw new JSONException();data.putAll(o.data);
 }
 public JSONObject put(String k,Object v)throws JSONException {data.put(k,v==null?NULL:v);return this;}
 public Object opt(String k){return data.get(k);}
 public String optString(String k){Object v=opt(k);return v==null||v==NULL?"":v.toString();}
 public String getString(String k)throws JSONException {Object v=opt(k);if(!(v instanceof String))throw new JSONException();return (String)v;}
 public int getInt(String k)throws JSONException {Object v=opt(k);if(!(v instanceof Number))throw new JSONException();return ((Number)v).intValue();}
 public boolean isNull(String k){return opt(k)==null||opt(k)==NULL;}
 public JSONObject optJSONObject(String k){Object v=opt(k);return v instanceof JSONObject?(JSONObject)v:null;}
 public String toString(){StringBuilder s=new StringBuilder("{");for(Map.Entry<String,Object>e:data.entrySet()) {
  if(s.length()>1)s.append(',');s.append(q(e.getKey())).append(':');Object v=e.getValue();s.append(v instanceof String?q((String)v):v.toString());
 }return s.append('}').toString();}
 static String q(String s){return "\""+s.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
 static class Parser {
  final String s;int i;Parser(String s){this.s=s;}
  void ws(){while(i<s.length()&&Character.isWhitespace(s.charAt(i)))i++;}
  void take(char c)throws JSONException{ws();if(i>=s.length()||s.charAt(i++)!=c)throw new JSONException();}
  String string()throws JSONException{take('"');StringBuilder b=new StringBuilder();while(i<s.length()){
   char c=s.charAt(i++);if(c=='"')return b.toString();if(c=='\\'){if(i>=s.length())throw new JSONException();c=s.charAt(i++);}b.append(c);
  }throw new JSONException();}
  JSONObject object()throws JSONException{take('{');JSONObject o=new JSONObject();ws();if(i<s.length()&&s.charAt(i)=='}'){i++;return o;}
   for(;;){String k=string();take(':');o.put(k,value());ws();if(i>=s.length())throw new JSONException();char c=s.charAt(i++);if(c=='}')return o;if(c!=',')throw new JSONException();}
  }
  Object value()throws JSONException{ws();if(i>=s.length())throw new JSONException();char c=s.charAt(i);if(c=='{')return object();if(c=='"')return string();
   for(String v:new String[]{"null","true","false"})if(s.startsWith(v,i)){i+=v.length();return v.equals("null")?NULL:Boolean.valueOf(v);}
   int a=i;while(i<s.length()&&"-0123456789.".indexOf(s.charAt(i))>=0)i++;
   try{return Double.valueOf(s.substring(a,i));}catch(RuntimeException e){throw new JSONException();}
  }
 }
}''',
'android/content/pm/ApplicationInfo': 'public class ApplicationInfo {public String sourceDir="/fixture/Purragan.apk";}',
'android/content/Context': '''public class Context {
 public Context getApplicationContext(){return this;}
 public android.content.pm.ApplicationInfo getApplicationInfo(){return new android.content.pm.ApplicationInfo();}
}''',
'android/os/Looper': 'public class Looper {public static Looper getMainLooper(){if(Boolean.getBoolean("forbidLooper"))throw new AssertionError();return new Looper();}}',
'android/os/Handler': 'public class Handler {public Handler(Looper l){}public void post(Runnable r){r.run();}}',
'android/os/SystemClock': 'public class SystemClock {public static long elapsedRealtime(){return 1000;}public static void sleep(long t){}}',
'android/os/Process': 'public class Process {public static int myUid(){return 2000;}}',
'android/util/Log': 'public class Log {public static void w(String t,String m){}}',
'dev/univ/nyanplay/DeviceShell': '''import java.util.*;
import java.util.function.*;
import java.util.regex.*;
import org.json.*;
final class DeviceShell {
 static int calls;
 static String mode="ok",expectedBefore="1";
 static Runnable after=()->{};
 static final String INSTANCE="11111111-2222-3333-4444-555555555555";
 static String quote(String s){return "'"+s+"'";}
 static String readData(android.content.Context c,String command,String header,int timeout,BooleanSupplier valid)throws Exception {
  assert valid.getAsBoolean();calls++;
  assert header.equals("NYAN_LAUNCH") && command.contains("'dev.univ.nyanplay.LaunchControlBridge$Runner'");
  Matcher m=Pattern.compile("'([^']*)'").matcher(command);List<String>q=new ArrayList<>();while(m.find())q.add(m.group(1));
  String action=q.get(2),instance=q.get(3),expected=q.get(4),seq=q.get(5);
  assert command.endsWith((action.equals("on")?" 3000":" 7000")+"; fi");
  assert timeout==(action.equals("read")?22:12) && LaunchControlBridge.Runner.uuid(seq);
  if(!action.equals("read"))assert instance.equals(INSTANCE)&&expected.equals(expectedBefore);
  if(mode.equals("timeout"))return "TIMEOUT";
  JSONObject out=LaunchControlBridge.Runner.reply(instance.equals("-")?INSTANCE:instance,seq,action.equals("read")?"read":"confirmed",null);
  out.put("raw",action.equals("off")?2:1);
  if(mode.equals("wrong_raw"))out.put("raw",action.equals("on")?2:1);
  if(mode.equals("read_reply"))out.put("kind","read");
  if(mode.equals("confirmed_reply"))out.put("kind","confirmed");
  if(mode.equals("pending"))out.put("kind","pending");
  if(mode.equals("wrong_seq"))out.put("seq",UUID.randomUUID().toString());
  if(mode.equals("wrong_instance"))out.put("instance",UUID.randomUUID().toString());
  after.run();return out.toString();
 }
}''',
'dev/univ/nyanplay/LaunchTest': '''import org.json.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class LaunchTest {
 static final String I=DeviceShell.INSTANCE,S="aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";
 static JSONObject state()throws Exception{return LaunchControlBridge.Runner.reply(I,S,"read",null).put("raw",1).put("commandVersion",3);}
 static JSONObject request(String action,JSONObject previous,AtomicBoolean valid)throws Exception {
  CountDownLatch done=new CountDownLatch(1);AtomicReference<JSONObject>result=new AtomicReference<>();
  LaunchControlBridge.request(new android.content.Context(),action,previous,"on".equals(action)?3000:Long.MAX_VALUE,valid::get,r->{result.set(r);done.countDown();});
  assert done.await(3,TimeUnit.SECONDS);return result.get();
 }
 static void kind(JSONObject r,String kind,String reason){assert r.optString("kind").equals(kind):r;if(reason!=null)assert r.optString("reason").equals(reason):r;}
 public static void main(String[] args)throws Exception {
  JSONObject contract=LaunchControlBridge.Runner.clean(state().put("raw",2).put("acc",true).put("capability",0));
  assert contract.opt("acc").equals(Boolean.TRUE) && contract.getInt("capability")==0 && contract.getInt("raw")==2;
  assert contract.getInt("commandVersion")==3;
  assert !LaunchControlBridge.Runner.currentCommands(new JSONObject().put("commandVersion","3"));
  assert !LaunchControlBridge.Runner.currentCommands(new JSONObject().put("commandVersion",2));
  JSONObject invalid=LaunchControlBridge.Runner.clean(state().put("acc",2).put("capability",true));
  assert invalid.isNull("acc") && invalid.isNull("capability");
  kind(LaunchControlBridge.Runner.clean(LaunchControlBridge.Runner.reply(null,S,"unknown","BACKEND_NOT_READY")),"unknown","BACKEND_NOT_READY");
  java.io.File plain=new java.io.File(args[0],"plain");assert plain.createNewFile();
  java.nio.file.Path link=new java.io.File(args[0],"link").toPath();
  java.nio.file.Files.createSymbolicLink(link,plain.toPath());
  java.lang.reflect.Method safe=LaunchControlBridge.Runner.class.getDeclaredMethod("plain",java.io.File.class);safe.setAccessible(true);
  assert (Boolean)safe.invoke(null,plain) && !(Boolean)safe.invoke(null,link.toFile());
  assert LaunchControlBridge.Runner.uuid(I)&&!LaunchControlBridge.Runner.uuid("1-2-3-4-5");
  assert !LaunchControlBridge.Runner.uuid("../"+I)&&!LaunchControlBridge.Runner.raw("1");
  kind(request("on",state(),new AtomicBoolean(false)),"rejected","CANCELLED_BEFORE_DISPATCH");assert DeviceShell.calls==0;
  kind(request("on",null,new AtomicBoolean(true)),"rejected","READ_REQUIRED");assert DeviceShell.calls==0;
  kind(request("on",state().put("commandVersion",2),new AtomicBoolean(true)),"rejected","BACKEND_UPDATE_REQUIRED");assert DeviceShell.calls==0;
  kind(request("on",LaunchControlBridge.Runner.reply(I,S,"read",null).put("raw",2),new AtomicBoolean(true)),"rejected","BACKEND_UPDATE_REQUIRED");assert DeviceShell.calls==0;
  kind(request("read; reboot",null,new AtomicBoolean(true)),"rejected","INVALID_ACTION");assert DeviceShell.calls==0;
  kind(request("read",null,new AtomicBoolean(true)),"read",null);
  kind(request("on",state(),new AtomicBoolean(true)),"confirmed",null);
  JSONObject off=request("off",state(),new AtomicBoolean(true));kind(off,"confirmed",null);assert off.getInt("raw")==2;
  DeviceShell.expectedBefore="2";
  JSONObject on=request("on",state().put("raw",2),new AtomicBoolean(true));kind(on,"confirmed",null);assert on.getInt("raw")==1;
  DeviceShell.expectedBefore="1";
  for(String action:new String[]{"on","off"}) {
   DeviceShell.mode="wrong_raw";kind(request(action,state(),new AtomicBoolean(true)),"unknown","REPLY_STATE_MISMATCH");
   DeviceShell.mode="read_reply";kind(request(action,state(),new AtomicBoolean(true)),"unknown","REPLY_STATE_MISMATCH");
   DeviceShell.mode="pending";kind(request(action,state(),new AtomicBoolean(true)),"unknown","REPLY_STATE_MISMATCH");
  }
  DeviceShell.mode="confirmed_reply";kind(request("read",null,new AtomicBoolean(true)),"unknown","REPLY_STATE_MISMATCH");
  DeviceShell.mode="pending";kind(request("read",null,new AtomicBoolean(true)),"unknown","REPLY_STATE_MISMATCH");
  DeviceShell.mode="timeout";int before=DeviceShell.calls;
  kind(request("on",state(),new AtomicBoolean(true)),"unknown","RESULT_UNCONFIRMED");assert DeviceShell.calls==before+1;
  DeviceShell.mode="wrong_seq";kind(request("on",state(),new AtomicBoolean(true)),"unknown","REPLY_ID_MISMATCH");
  DeviceShell.mode="wrong_instance";kind(request("on",state(),new AtomicBoolean(true)),"unknown","INSTANCE_CHANGED");
  DeviceShell.mode="ok";AtomicBoolean live=new AtomicBoolean(true);DeviceShell.after=()->live.set(false);
  kind(request("on",state(),live),"confirmed",null);
  live.set(true);
  kind(request("read",null,live),"unknown","RESULT_NOT_OBSERVED");
  JSONObject main=state().put("kind","pending");
  assert LaunchControlBridge.Runner.resultFor(main,I,S)==null;
  JSONObject other=state().put("seq","12345678-2222-3333-4444-555555555555").put("kind","pending");
  other.put("rejection",LaunchControlBridge.Runner.reply(I,S,"rejected","BUSY"));
  kind(LaunchControlBridge.Runner.resultFor(other,I,S),"rejected","BUSY");
  other.put("rejection",JSONObject.NULL);assert LaunchControlBridge.Runner.resultFor(other,I,S)==null;
  java.lang.reflect.Field worker=LaunchControlBridge.class.getDeclaredField("worker");worker.setAccessible(true);
  ((ExecutorService)worker.get(null)).shutdownNow();
  System.out.println("OK launch bridge: UUID/raw gates, pre-dispatch cancellation, single dispatch, uncertain replies and nested BUSY");
 }
}'''
}
with TemporaryDirectory() as d:
 folder=Path(d)
 for name,body in files.items():
  p=folder/(name+'.java');p.parent.mkdir(parents=True,exist_ok=True)
  p.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
 subprocess.run([tools/'javac','-encoding','UTF-8','-d',folder,*folder.rglob('*.java'),root/'LaunchControlBridge.java'],check=True)
 subprocess.run([tools/'java','-ea','-cp',folder,'dev.univ.nyanplay.LaunchTest',folder.resolve()],check=True,timeout=12)

 # The root entry point must not initialize an Android UI Looper or touch root paths on refusal.
 reply=subprocess.check_output([tools/'java','-DforbidLooper=true','-cp',folder,
     'dev.univ.nyanplay.LaunchControlBridge$Runner','read','-','-',
     'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee','7000'],text=True,timeout=4)
 assert reply.strip()=='NYAN_LAUNCH ROOT_REQUIRED'
 for name,body in {
  'ShellPassword':'class ShellPassword {ShellPassword(android.content.Context c){}byte[] read(){return null;}}',
  'AdbProbe':'class AdbProbe {static String applyRegion(String s,java.util.function.Supplier<byte[]> l,java.util.function.BooleanSupplier v,long left){throw new AssertionError();} static String applyRegion(String s,java.util.function.Supplier<byte[]> l,java.util.function.BooleanSupplier v){throw new AssertionError();}}',
  'FrameTest':r'''public class FrameTest {public static void main(String[] args) {
    assert DeviceShell.parse("NYAN_RECEIVER INSTALLED","NYAN_RECEIVER").equals("INSTALLED");
    assert DeviceShell.parseData("other {\"seq\":1}","NYAN_LAUNCH")==null;
    assert DeviceShell.parseData("NYAN_LAUNCH {\"kind\":\"read\"}","NYAN_LAUNCH").startsWith("{");
    assert DeviceShell.parseData("NYAN_LAUNCH ROOT_REQUIRED","NYAN_LAUNCH").equals("ROOT_REQUIRED");
    assert DeviceShell.parseData("NYAN_LAUNCH {"+new String(new char[4096])+"}","NYAN_LAUNCH")==null;
    System.out.println("OK launch frame: isolated header, bound, legacy result and no root Looper");
  }}'''
 }.items():
  path=folder/('dev/univ/nyanplay/'+name+'.java');path.write_text('package dev.univ.nyanplay;\n'+body)
 subprocess.run([tools/'javac','-cp',folder,'-d',folder,
     *[folder/('dev/univ/nyanplay/'+n+'.java') for n in ['ShellPassword','AdbProbe','FrameTest']],root/'DeviceShell.java'],check=True)
 subprocess.run([tools/'java','-ea','-cp',folder,'dev.univ.nyanplay.FrameTest'],check=True,timeout=4)
