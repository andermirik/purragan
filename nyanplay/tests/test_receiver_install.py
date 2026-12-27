"""Exercise the production receiver installer with a fake Android package manager and shell."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
tools = Path('/opt/homebrew/opt/openjdk/bin')
files = {
'android/content/pm/Signature': '''public final class Signature {
 private final String value;
 public Signature(String value){this.value=value;}
 public boolean equals(Object other){return other instanceof Signature && value.equals(((Signature)other).value);}
 public int hashCode(){return value.hashCode();}
}''',
'android/content/pm/PackageInfo': '''public class PackageInfo {
 public String packageName;
 public int versionCode;
 public Signature[] signatures;
}''',
'android/content/pm/PackageManager': '''public class PackageManager {
 public static final int GET_SIGNATURES=64;
 public static class NameNotFoundException extends Exception {}
 public PackageInfo own,receiver,embedded;
 public int archiveReads,receiverReads;
 public PackageInfo getPackageInfo(String name,int flags) throws NameNotFoundException {
  assert flags==GET_SIGNATURES;
  if(name.equals("dev.univ.nyanplay"))return own;
  assert name.equals("dev.fio.livi");receiverReads++;
  if(receiver==null)throw new NameNotFoundException();
  return receiver;
 }
 public PackageInfo getPackageArchiveInfo(String path,int flags) {
  assert flags==GET_SIGNATURES && path.endsWith("receiver.tmp") && new java.io.File(path).isFile();
  archiveReads++;return embedded;
 }
}''',
'android/content/res/AssetManager': '''public class AssetManager {
 public int opens;
 public java.io.InputStream open(String name) {
  assert name.equals("receiver.apk");opens++;
  return new java.io.ByteArrayInputStream(new byte[]{80,75,3,4,7,8,9});
 }
}''',
'android/content/Context': '''public class Context {
 public final android.content.pm.PackageManager pm=new android.content.pm.PackageManager();
 public final android.content.res.AssetManager assets=new android.content.res.AssetManager();
 private final java.io.File directory;
 public Context(java.io.File directory){this.directory=directory;assert directory.mkdirs();}
 public Context getApplicationContext(){return this;}
 public android.content.pm.PackageManager getPackageManager(){return pm;}
 public String getPackageName(){return "dev.univ.nyanplay";}
 public android.content.res.AssetManager getAssets(){return assets;}
 public java.io.File getFilesDir(){return directory;}
}''',
'android/os/Looper': '''public class Looper {public static Looper getMainLooper(){return new Looper();}}''',
'android/os/Handler': '''public class Handler {
 public Handler(Looper looper){}
 public void post(Runnable runnable){runnable.run();}
}''',
'dev/univ/nyanplay/DeviceShell': '''import android.content.Context;
import android.content.pm.PackageInfo;
import java.util.function.BooleanSupplier;
final class DeviceShell {
 static int calls;
 static String reply="INSTALLED";
 static PackageInfo after;
 static boolean throwsError;
 static String run(Context c,String command,String header,int timeout,BooleanSupplier valid) throws Exception {
  calls++;
  assert header.equals("NYAN_RECEIVER") && timeout>=45 && valid.getAsBoolean();
  java.io.File archive=ReceiverInstaller.archive(c);
  assert archive.isFile() && archive.length()==7;
  assert command.contains("pm install -r -S 7 < "+quote(archive.getAbsolutePath()));
  assert command.contains("id -u") && command.contains("ROOT_REQUIRED");
  if(throwsError)throw new java.io.IOException();
  if(after!=null)c.pm.receiver=after;
  return reply;
 }
 static String quote(String text){return "'"+text.replace("'","'\\\\''")+"'";}
}''',
'dev/univ/nyanplay/InstallTest': '''import android.content.Context;
import android.content.pm.*;
import java.io.File;
import java.lang.reflect.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
public class InstallTest {
 static File base;
 static int sequence;
 static Signature[] signer(String... names) {
  Signature[] s=new Signature[names.length];
  for(int i=0;i<names.length;i++)s[i]=new Signature(names[i]);
  return s;
 }
 static PackageInfo pkg(String name,int version,Signature[] signatures) {
  PackageInfo p=new PackageInfo();p.packageName=name;p.versionCode=version;p.signatures=signatures;return p;
 }
 static PackageInfo valid(){return pkg(ReceiverInstaller.PACKAGE,ReceiverInstaller.VERSION,signer("key"));}
 static Context fresh() {
  Context c=new Context(new File(base,"case "+(++sequence)));
  c.pm.own=pkg(c.getPackageName(),1,signer("key"));c.pm.embedded=valid();
  DeviceShell.calls=0;DeviceShell.after=null;DeviceShell.reply="INSTALLED";DeviceShell.throwsError=false;
  return c;
 }
 static String install(Context c) throws Exception {
  Method m=ReceiverInstaller.class.getDeclaredMethod("install",Context.class);m.setAccessible(true);
  return (String)m.invoke(null,c);
 }
 static void rejected(Context c) throws Exception {
  assert install(c)!=null;
  assert DeviceShell.calls==0 && !ReceiverInstaller.manualAvailable();
  assert !new File(c.getFilesDir(),"receiver.tmp").exists();
 }
 public static void main(String[] args) throws Exception {
  base=new File(args[0]);
  for(int version:new int[]{ReceiverInstaller.VERSION,ReceiverInstaller.VERSION+7}) {
   Context c=fresh();c.pm.receiver=valid();c.pm.receiver.versionCode=version;
   assert install(c)==null;
   assert c.assets.opens==0 && c.pm.archiveReads==0 && DeviceShell.calls==0;
   assert !ReceiverInstaller.archive(c).exists();
  }
  Context multiple=fresh();multiple.pm.own.signatures=signer("first","second");
  multiple.pm.receiver=valid();multiple.pm.receiver.signatures=signer("second","first");
  assert ReceiverInstaller.installed(multiple);
  multiple.pm.receiver.signatures=signer("first");assert !ReceiverInstaller.installed(multiple);
  for(Signature[] bad:new Signature[][]{null,signer(),signer("foreign")}) {
   Context c=fresh();c.pm.receiver=valid();c.pm.receiver.signatures=bad;
   assert !ReceiverInstaller.installed(c);
   assert install(c).contains("Подпись") && c.assets.opens==0 && DeviceShell.calls==0;
  }
  for(int variation=0;variation<6;variation++) {
   Context c=fresh();
   switch(variation) {
    case 0:c.pm.embedded=null;break;
    case 1:c.pm.embedded.packageName="dev.univ.foreign";break;
    case 2:c.pm.embedded.versionCode--;break;
    case 3:c.pm.embedded.versionCode++;break;
    case 4:c.pm.embedded.signatures=signer("foreign");break;
    case 5:c.pm.embedded.signatures=null;break;
   }
   rejected(c);assert c.assets.opens==1 && c.pm.archiveReads==1;
  }
  for(boolean old:new boolean[]{false,true}) {
   Context c=fresh();
   if(old){c.pm.receiver=valid();c.pm.receiver.versionCode--;assert !ReceiverInstaller.installed(c);}
   DeviceShell.after=valid();
   assert install(c)==null;
   assert c.assets.opens==1 && c.pm.archiveReads==1 && DeviceShell.calls==1;
   assert ReceiverInstaller.installed(c) && ReceiverInstaller.manualAvailable();
   assert install(c)==null && c.assets.opens==1 && DeviceShell.calls==1;
  }
  for(String reply:new String[]{"INSTALLED","ROOT_UNAVAILABLE","INSTALL_FAILED"}) {
   Context c=fresh();DeviceShell.reply=reply;
   assert install(c)!=null;
   assert c.pm.receiverReads>=2 && DeviceShell.calls==1 && ReceiverInstaller.manualAvailable();
   assert ReceiverInstaller.archive(c).isFile();
   // A later Android confirmation is detected on the next resume, without extraction.
   c.pm.receiver=valid();assert install(c)==null && c.assets.opens==1;
  }
  for(int variation=0;variation<2;variation++) {
   Context c=fresh();DeviceShell.after=valid();
   if(variation==0)DeviceShell.after.versionCode--;
   else DeviceShell.after.signatures=signer("foreign");
   assert install(c)!=null && !ReceiverInstaller.installed(c);
  }
  Context concurrent=fresh();DeviceShell.after=valid();
  CountDownLatch both=new CountDownLatch(2);AtomicReference<String> unexpected=new AtomicReference<>();
  java.util.function.Consumer<String> complete=error->{if(error!=null)unexpected.set(error);both.countDown();};
  ReceiverInstaller.ensure(concurrent,complete);ReceiverInstaller.ensure(concurrent,complete);
  assert both.await(3,TimeUnit.SECONDS) && unexpected.get()==null;
  assert DeviceShell.calls==1 && concurrent.assets.opens==1;
  Context denied=fresh();DeviceShell.throwsError=true;
  CountDownLatch done=new CountDownLatch(1);AtomicReference<String> result=new AtomicReference<>();
  ReceiverInstaller.ensure(denied,error->{result.set(error);done.countDown();});
  assert done.await(3,TimeUnit.SECONDS) && result.get()!=null;
  assert DeviceShell.calls==1 && ReceiverInstaller.manualAvailable();
  Field worker=ReceiverInstaller.class.getDeclaredField("worker");worker.setAccessible(true);
  ((ExecutorService)worker.get(null)).shutdownNow();
  System.out.println("OK receiver installer: signer/version/package, zero-work skip, serial duplicate requests, package recheck, root failure and manual continuation");
 }
}'''
}
with TemporaryDirectory() as temporary:
    folder = Path(temporary)
    for name, body in files.items():
        path = folder / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + name.rsplit('/', 1)[0].replace('/', '.') + ';\n' + body)
    subprocess.run([tools / 'javac', '-encoding', 'UTF-8', '-d', folder,
                    *folder.rglob('*.java'), root / 'ReceiverInstaller.java'], check=True)
    subprocess.run([tools / 'java', '-ea', '-cp', folder, 'dev.univ.nyanplay.InstallTest', folder],
                   check=True, timeout=15)
