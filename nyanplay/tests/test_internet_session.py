"""Exercise persisted temporary-mode ownership and explicit cross-task reopening."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
root=Path(__file__).resolve().parents[1]
files={
'android/app/Activity.java':'package android.app;public class Activity extends android.content.Context {}',
'android/content/Context.java':'''package android.content;public class Context {
 public final SharedPreferences store=new SharedPreferences();public Intent opened,service;
 public SharedPreferences getSharedPreferences(String k,int m){assert k.equals("internet_session");return store;}
 public Object getContentResolver(){return this;}
 public void startForegroundService(Intent i){service=i;}
 public void startActivity(Intent i){opened=i;}
}''',
'android/content/SharedPreferences.java':'''package android.content;public class SharedPreferences {
 public final java.util.Map<String,Object> values=new java.util.HashMap<>();public boolean fail;
 public int getInt(String k,int d){return (Integer)values.getOrDefault(k,d);}
 public boolean getBoolean(String k,boolean d){return (Boolean)values.getOrDefault(k,d);}
 public String getString(String k,String d){return (String)values.getOrDefault(k,d);}
 public Editor edit(){return new Editor();}
 public class Editor {
  java.util.Map<String,Object> staged=new java.util.HashMap<>();
  public Editor putInt(String k,int v){staged.put(k,v);return this;}
  public Editor putBoolean(String k,boolean v){staged.put(k,v);return this;}
  public Editor putString(String k,String v){staged.put(k,v);return this;}
  public boolean commit(){values.putAll(staged);return !fail;}
  public void apply(){values.putAll(staged);}
 }
}''',
'android/content/Intent.java':'''package android.content;public class Intent {
 public static final int FLAG_ACTIVITY_NEW_TASK=1,FLAG_ACTIVITY_CLEAR_TOP=2;
 public int flags;public String target;public final java.util.Map<String,Object> extras=new java.util.HashMap<>();
 public Intent(){}public Intent(Context c,Class<?> k){target=k.getName();}
 public Intent putExtra(String k,String v){extras.put(k,v);return this;}
 public Intent putExtra(String k,boolean v){extras.put(k,v);return this;}
 public Intent setClassName(String p,String k){target=k;return this;}
 public Intent addFlags(int f){flags|=f;return this;}
}''',
'android/provider/Settings.java':'''package android.provider;public class Settings {
 public static class Global {public static int boot=147;public static int getInt(Object c,String k,int d){return boot;}}
}''',
'dev/univ/nyanui/NyanHome.java':'package dev.univ.nyanui;public class NyanHome {public static final String INTERNET_ONLY="only",INTERNET_ACTION="action",INTERNET_RETURN="return";}',
'dev/univ/nyanplay/InternetSession.java':(root/'InternetSession.java').read_text(),
'dev/univ/nyanplay/SessionTest.java':'''package dev.univ.nyanplay;
import android.content.*;import android.provider.Settings;
class LocalWifiService {}
public class SessionTest {
 public static void main(String[] args) {
  Context c=new Context();assert !InternetSession.active(c);
  assert InternetSession.active(c,true) && InternetSession.active(c) && !InternetSession.ready(c);
  assert InternetSession.ready(c,true) && InternetSession.ready(c);
  c.store.fail=true;assert !InternetSession.active(c,false) && InternetSession.active(c) && InternetSession.ready(c);
  c.store.fail=false;
  InternetSession.open(c);
  assert c.opened.target.equals("dev.fio.livi.PhoneJoin") && Boolean.TRUE.equals(c.opened.extras.get("only"));
  assert c.opened.flags==(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  android.app.Activity screen=new android.app.Activity();InternetSession.open(screen);
  assert screen.opened.flags==Intent.FLAG_ACTIVITY_CLEAR_TOP;
  InternetSession.request(c,false,false);assert c.service.extras.get("action").equals("exit") && Boolean.FALSE.equals(c.service.extras.get("return"));
  Settings.Global.boot++;assert !InternetSession.active(c) && !InternetSession.ready(c);
  assert InternetSession.active(c,true);assert !InternetSession.ready(c);
  assert InternetSession.active(c,false) && !InternetSession.active(c);
  c.store.fail=true;assert !InternetSession.active(c,true) && !InternetSession.active(c);
  System.out.println("OK internet session: checked persistence, failure rollback, boot-scoped hold, explicit return and cross-task clear-top reopen");
 }
}'''}
with TemporaryDirectory() as d:
    tmp=Path(d)
    for name,value in files.items():
        path=tmp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(value)
    jdk=Path('/opt/homebrew/opt/openjdk/bin')
    subprocess.run([jdk/'javac','-d',d,*[str(tmp/p) for p in files]],check=True)
    subprocess.run([jdk/'java','-ea','-cp',d,'dev.univ.nyanplay.SessionTest'],check=True)
