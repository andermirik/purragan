"""Exercise Android's in-memory preference update even when commit returns false."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess,os

root=Path(__file__).resolve().parents[1]
src=root/'LIVI-main/android/app/src/main/java/dev/fio/livi'
files={
'android/content/Context':'''public class Context {
 public static final int MODE_PRIVATE=0;
 public final SharedPreferences prefs=new SharedPreferences();
 public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
}''',
'android/content/SharedPreferences':'''public class SharedPreferences {
 public String record;public boolean linked,fail;
 public String getString(String k,String fallback){return record;}
 public boolean getBoolean(String k,boolean fallback){return linked;}
 public SharedPreferences edit(){return this;}
 public SharedPreferences putBoolean(String k,boolean b){linked=b;return this;}
 public SharedPreferences putString(String k,String v){record=v;return this;}
 public SharedPreferences remove(String k){record=null;return this;}
 public boolean commit(){return !fail;}
 public void apply(){}
}''',
'dev/fio/livi/StoreTest':'''import android.content.Context;
public class StoreTest {
 public static void main(String[] args) {
  Context c=new Context();CarNetwork car=CarNetwork.CAR;
  c.prefs.fail=true;
  assert !car.storeRecord(c,"initial") && c.prefs.record==null;
  assert !car.link(c,true) && !car.linked(c);
  c.prefs.fail=false;
  assert car.storeRecord(c,"old") && car.link(c,true);
  assert !CarNetwork.PHONE.link(c,true) && !CarNetwork.PHONE.linked(c);
  c.prefs.fail=true;
  assert !car.storeRecord(c,"new");
  assert c.getSharedPreferences("car",0).record.equals("old"):"failed update leaked into reopened editor";
  assert !car.link(c,false) && car.linked(c);
  c.prefs.fail=false;assert car.storeRecord(c,"new") && c.prefs.record.equals("new");
  System.out.println("OK profile storage: first save, failed rename, reopen, retry, link rollback, phone isolation");
 }
}'''
}
with TemporaryDirectory() as temp:
    folder=Path(temp)
    for name,body in files.items():
        path=folder/(name+'.java');path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    jdk=Path('/opt/homebrew/opt/openjdk/bin')
    jar=root/'toolchain/android/platforms/android-36/android.jar'
    subprocess.run([jdk/'javac','-cp',jar,'-d',folder,src/'CarNetwork.java',*folder.rglob('*.java')],check=True)
    subprocess.run([jdk/'java','-ea','-cp',os.pathsep.join(map(str,[folder,jar])),'dev.fio.livi.StoreTest'],check=True)
