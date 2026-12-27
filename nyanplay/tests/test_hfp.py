"""Verify that the microphone status UI never changes HFP volume or starts capture."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
files={
'android/bluetooth/BluetoothDevice':'public class BluetoothDevice {}',
'android/bluetooth/BluetoothProfile':'''public interface BluetoothProfile {
 interface ServiceListener {void onServiceConnected(int p,BluetoothProfile s); void onServiceDisconnected(int p);}
 java.util.List<BluetoothDevice> getConnectedDevices();
}''',
'android/bluetooth/BluetoothAdapter':'''public class BluetoothAdapter {
 public static BluetoothAdapter getDefaultAdapter(){return new BluetoothAdapter();}
 public boolean isEnabled(){return true;}
 public boolean getProfileProxy(android.content.Context c,BluetoothProfile.ServiceListener l,int p){return p==16;}
 public static int closes;
 public void closeProfileProxy(int p,BluetoothProfile s){closes++;}
}''',
'android/content/Context':'''public class Context {
 public static final String AUDIO_SERVICE="audio";
 public Object getSystemService(String key){return new android.media.AudioManager();}
 public Context getApplicationContext(){return this;}
}''',
'android/media/AudioManager':'''public class AudioManager {
 public static boolean muted;
 public boolean isMicrophoneMute(){return muted;}
}''',
'android/os/SystemClock':'''public class SystemClock {
 public static long now;
 public static long elapsedRealtime(){return now;}
}''',
'android/os/Handler':'''public class Handler {
 public static Runnable next;
 public void removeCallbacks(Runnable r){if(next==r)next=null;}
 public void removeCallbacksAndMessages(Object o){next=null;}
 public void postDelayed(Runnable r,int ms){next=r;}
}''',
'android/util/Log':'''public class Log {
 public static void w(String tag,String message){}
 public static void i(String tag,String message){}
}''',
'dev/univ/nyanplay/Trial':'''import android.bluetooth.*;
import android.os.*;
import java.util.*;
public class Trial implements BluetoothProfile {
 int state;
 BluetoothDevice phone=new BluetoothDevice();
 List<Integer> commands=new ArrayList<>();
 public List<BluetoothDevice> getConnectedDevices(){return Collections.singletonList(phone);}
 public int getAudioState(BluetoothDevice d){return state;}
 public boolean SetMicVal(BluetoothDevice d,int n){assert d==phone;commands.add(n);return true;}
 void tick(long ms){SystemClock.now+=ms;Handler.next.run();}
 void run(){
  List<String> statuses=new ArrayList<>();
  HfpMic h=new HfpMic(new android.content.Context(),statuses::add);
  h.onServiceConnected(16,this);
  assert statuses.get(statuses.size()-1).equals("Bluetooth подключён");
  state=2;tick(300);
  assert statuses.get(statuses.size()-1).equals("Микрофон Bluetooth работает");
  android.media.AudioManager.muted=true;tick(300);
  assert statuses.get(statuses.size()-1).equals("Микрофон выключен");
  android.media.AudioManager.muted=false;
  for(int i=0;i<100;i++){state=i%3;tick(1500);}
  assert commands.isEmpty();
  h.close();assert Handler.next==null && BluetoothAdapter.closes==1;
  int count=statuses.size();h.onServiceDisconnected(16);assert statuses.size()==count;
  h.onServiceConnected(16,this);assert BluetoothAdapter.closes==2 && Handler.next==null;
 }
 public static void main(String[] args){new Trial().run();System.out.println("OK read-only HFP status and lifecycle");}
}'''
}
with TemporaryDirectory() as tmp:
    for name,body in files.items():
        p=Path(tmp)/(name+'.java')
        p.parent.mkdir(parents=True,exist_ok=True)
        p.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+body)
    subprocess.run([tools/'javac','-d',tmp,*Path(tmp).rglob('*.java'),root/'HfpMic.java'],check=True)
    subprocess.run([tools/'java','-ea','-cp',tmp,'dev.univ.nyanplay.Trial'],check=True)
