from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

src=Path(__file__).resolve().parents[1]/'LIVI-main/android/app/src/main/java/dev/fio/livi'
files={
'android/content/Context':'''public class Context {
 public android.bluetooth.BluetoothManager manager=new android.bluetooth.BluetoothManager();
 public <T>T getSystemService(Class<T> type){return type.cast(manager);}
}''',
'android/bluetooth/BluetoothManager':'''public class BluetoothManager {
 public BluetoothAdapter adapter=new BluetoothAdapter();
 public BluetoothAdapter getAdapter(){return adapter;}
}''',
'android/bluetooth/BluetoothAdapter':'''public class BluetoothAdapter {
 public boolean on=true,denied,ignore;
 public int writes;
 public String name="OEM";
 public String getName(){return name;}
 public boolean isEnabled(){return on;}
 public boolean setName(String n){
  assert on;writes++;
  if(denied)return false;
  if(!ignore)name=n;
  return true;
 }
}''',
'android/util/Log':'''public class Log { public static int w(String tag,String message){
 assert !message.contains("Феликс");return 0;
}}''',
'dev/fio/livi/NameTest':'''import android.content.Context;
class CarNetwork {
 static final CarNetwork CAR=new CarNetwork();
 String[] data;boolean linked,fail;int reads;
 boolean linked(Context c){return linked;}
 boolean link(Context c,boolean value){if(fail)return false;linked=value;return true;}
 String savedName(Context c){reads++;return data==null?null:data[0];}
}
public class NameTest {
 public static void main(String[] args) {
  Context c=new Context();CarNetwork profile=CarNetwork.CAR;
  android.bluetooth.BluetoothAdapter bt=c.manager.adapter;
  profile.data=new String[]{"Феликс 7","fixture"};
  CarName.apply(c,"existing");assert bt.name.equals("existing") && profile.reads==0;
  CarName.apply(c,null);assert bt.writes==1;
  profile.fail=true;assert !CarName.link(c,"Феликс 7",true);assert !profile.linked && bt.writes==1;
  profile.fail=false;assert !CarName.link(c,"stale",true);
  assert CarName.link(c,"Феликс 7",true);
  assert CarName.apply(c,null)==CarName.State.MATCH && bt.name.equals("Феликс 7");
  for(int n=0;n<100;n++)CarName.apply(c,"native");
  assert bt.writes==2:"repeated name write";
  profile.data=null;CarName.apply(c,"native");assert bt.writes==2;
  profile.data=new String[]{"Next","fixture"};
  bt.on=false;assert CarName.apply(c,null)==CarName.State.OFF && bt.writes==2;
  bt.on=true;bt.denied=true;assert CarName.apply(c,null)==CarName.State.FAILED;
  bt.denied=false;bt.ignore=true;assert CarName.apply(c,null)==CarName.State.FAILED;
  bt.ignore=false;assert CarName.apply(c,"native")==CarName.State.MATCH && bt.name.equals("Next");
  assert CarName.link(c,"Next",false);
  int writes=bt.writes;CarName.apply(c,null);assert bt.writes==writes;
  CarName.apply(c,"native");assert bt.name.equals("native");
  System.out.println("OK Bluetooth name: opt-in, exact UTF-8, unavailable profile, no-op, off, denial, readback, unlink");
 }
}'''
}
with TemporaryDirectory() as temp:
    folder=Path(temp)
    for name,body in files.items():
        path=folder/(name+'.java');path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    jdk=Path('/opt/homebrew/opt/openjdk/bin')
    subprocess.run([jdk/'javac','-d',folder,src/'CarName.java',*folder.rglob('*.java')],check=True)
    subprocess.run([jdk/'java','-ea','-cp',folder,'dev.fio.livi.NameTest'],check=True)
