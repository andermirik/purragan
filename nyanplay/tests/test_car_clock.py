"""Run production clock handlers with a simulated HU. No host clock changes."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

base = Path(__file__).resolve().parents[2]
java = Path('/opt/homebrew/opt/openjdk/bin')
files = {
'android/content/BroadcastReceiver': '''
public abstract class BroadcastReceiver {
    public abstract void onReceive(Context c,Intent i);
    public static class PendingResult {public void finish(){}}
    public PendingResult goAsync(){return new PendingResult();}
}''',
'android/content/SharedPreferences': '''
public class SharedPreferences {
    java.util.Map<String,String> m=new java.util.HashMap<>();
    public String getString(String k,String d){return m.getOrDefault(k,d);}
    public Editor edit(){return new Editor();}
    public class Editor {
        public Editor putString(String k,String v){m.put(k,v);return this;}
        public Editor remove(String k){m.remove(k);return this;}
        public void apply(){}
    }
}''',
'android/content/Context': '''
public class Context {
    public SharedPreferences prefs=new SharedPreferences();
    public SharedPreferences getSharedPreferences(String k,int mode){return prefs;}
    public Context getApplicationContext(){return this;}
    public void sendBroadcast(Intent i){}
}''',
'android/content/Intent': '''
public class Intent {
    public Intent(Context c,Class<?> cls){}
    public long seconds,received;
    public boolean hasExtra(String k){return seconds!=0;}
    public long getLongExtra(String k,long fallback){return k.equals("seconds")?seconds:received;}
    public int getIntExtra(String k,int fallback){return 180;}
}''',
'android/os/SystemClock': '''
public class SystemClock {public static long now=5000;public static long elapsedRealtime(){return now;}}
''',
'dev/fio/livi/SessionTest': '''
public class SessionTest {
    public static void main(String[] args){
        PhoneClock clock=new PhoneClock();
        java.util.List<Long> sent=new java.util.ArrayList<>();
        PhoneClock.Sink sink=(s,o,t)->sent.add(s);
        clock.sample(776862000L,180,1000,1000,sink);
        assert sent.isEmpty();
        clock.projection(true,1500,sink);
        clock.sample(776862001L,180,1700,1700,sink);
        clock.projection(false,1800,sink);
        clock.sample(776862002L,180,2000,2000,sink);
        clock.projection(true,65000,sink);
        clock.sample(0,180,65001,65001,sink);
        clock.sample(Long.MAX_VALUE,180,65002,65002,sink);
        clock.sample(776862064L,180,65003,65003,sink);
        assert sent.equals(java.util.Arrays.asList(776862000L,0L,776862064L)):sent;
    }
}''',
'dev/univ/nyanplay/ClockTest': r'''
import android.content.*;
import android.os.SystemClock;
import java.util.TimeZone;
import dev.univ.nyanui.PhoneTime;
class ShellPassword {ShellPassword(Context c){} byte[] read(){throw new AssertionError();}}
class DeviceShell {static String quote(String s){return "'"+s+"'";}}
class AdbProbe {
    static int calls;static String last;
    static Runnable atPrompt=()->{};
    static String clock(java.util.function.Supplier<String> make,java.util.function.Supplier<byte[]> login,
                        java.util.function.BooleanSupplier ready,long left){
        calls++;
        atPrompt.run();
        SystemClock.now+=500;
        assert ready.getAsBoolean();
        last=make.get();
        return "denied";
    }
}
public class ClockTest {
    public static void main(String[] args)throws Exception{
        assert PhoneTime.unix(776862000L)==1755169200L;
        assert PhoneTime.unix(1755169200L)==1755169200L;
        assert PhoneTime.unix(0)==-1 && PhoneTime.unix(Long.MAX_VALUE)==-1;
        assert ClockPolicy.offset(-210).equals("UTC-03:30");
        assert !ClockPolicy.adjust(-2000) && ClockPolicy.adjust(2001);
        assert !ClockPolicy.valid("GMT;exit");
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Context c=new Context();
        Intent event=new Intent(c,CarClock.class);
        java.lang.reflect.Method sync=CarClock.class.getDeclaredMethod("sync",Context.class,Intent.class,boolean.class,long.class);
        sync.setAccessible(true);
        event.seconds=System.currentTimeMillis()/1000;
        event.received=5000;
        long start=System.nanoTime();
        for(int i=0;i<1000;i++)sync.invoke(null,c,event,false,12000L);
        sync.invoke(null,c,event,true,12000L);
        assert AdbProbe.calls==0;
        System.out.println("Clock: 1000 no-op checks + matching phone, 0 ADB, "+(System.nanoTime()-start)/1000000+" ms");
        CarClock.select(c,"Europe/Moscow");
        sync.invoke(null,c,event,false,12000L);
        assert AdbProbe.calls==1 && AdbProbe.last.contains("set-timezone 'Europe/Moscow'") && !AdbProbe.last.contains("set-time ");
        assert CarClock.report(c).contains("denied");
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Moscow"));
        sync.invoke(null,c,event,false,12000L);
        assert AdbProbe.calls==1 && !CarClock.report(c).contains("denied");
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        event.seconds=776862000L;
        AdbProbe.atPrompt=()->CarClock.select(c,"Asia/Tokyo");
        sync.invoke(null,c,event,true,12000L);
        assert AdbProbe.calls==2 && AdbProbe.last.contains("set-timezone 'Asia/Tokyo'") && AdbProbe.last.contains("set-time 1755169201000"):AdbProbe.last;
        assert CarClock.report(c).contains("остаток");
        CarClock.select(c,"");
        SystemClock.now=70000;
        sync.invoke(null,c,event,true,77000L);
        assert AdbProbe.calls==2 && CarClock.report(c).contains("устаревшие");
        System.out.println("OK clock: epochs, stale, reset, no feedback, denied, changed preference during authentication");
    }
}'''
}
with TemporaryDirectory() as tmp:
    for name,src in files.items():
        path=Path(tmp)/(name+'.java')
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text('package '+name.rsplit('/',1)[0].replace('/','.')+';\n'+src)
    subprocess.run([java/'javac','-d',tmp,*Path(tmp).rglob('*.java'),base/'shared/PhoneTime.java',
        base/'nyanplay/ClockPolicy.java',base/'nyanplay/CarClock.java',
        base/'LIVI-main/android/app/src/main/java/dev/fio/livi/PhoneClock.java'],check=True)
    for name in ['dev.fio.livi.SessionTest','dev.univ.nyanplay.ClockTest']:
        subprocess.run([java/'java','-ea','-cp',tmp,name],check=True)
