"""Exercise the receiver's save and probe-button paths without a Wi-Fi adapter."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

src=Path(__file__).resolve().parents[1]/'LIVI-main/android/app/src/main/java/dev/fio/livi'
join=(src/'PhoneJoin.java').read_text()
assert 'Settings.ACTION_' not in join and 'connection_failure' not in join
assert 'primary("Сеть и пароль",this::choosePhone)' in join
assert 'else if(!auto && !joinOnce)' in join
store=join[join.index('    private void store('):join.index('    private void retry()')]
primary=join[join.index('    private void primary('):join.index('    private void probe(')]
probe=join[join.index('    private void probe('):join.index('    @Override public void onBackPressed()')]
reset=join[join.index('    private void resetNetwork()'):join.index('    private void check()')]
fixture='''import java.util.concurrent.*;
class CarNetwork {
    static final CarNetwork PHONE=new CarNetwork(), INTERNET=new CarNetwork();
    String[] saved; int writes; boolean fail;
    boolean forget(Object c){saved=null;return true;}
    boolean save(Object c,String name,String key){
        writes++;
        if(fail)return false;
        saved=new String[]{name,key};
        return true;
    }
}
class PhoneWifi {
    static int changes;
    static void changed(Object p,String name){changes++;}
}
class Network {}
class PhoneNetwork {
    static Network current;
    static boolean denied;
    static Network internetNetwork(Object app,String ssid){if(denied)throw new SecurityException();return current;}
}
class InternetProbe {
    record Result(boolean internet,boolean github,String message){}
    static Result check(Network network){return new Result(true,true,"ok");}
}
public class JoinTest {
    static class Signal {boolean online;void connected(boolean x){online=x;}}
    Signal signal=new Signal();
    boolean probing;
    int tick,probeGeneration,nextRequest;
    Network checkedNetwork;
    void reconnect(){retry();}

    boolean internet,loading,active=true,edit,joinOnce;
    int retries;
    String[] profile;
    CarNetwork source;
    static final int MODE_PRIVATE=0;
    Object getSharedPreferences(String name,int mode){return null;}
    boolean isDestroyed(){return false;}
    boolean isFinishing(){return false;}
    void finish(){}
    void displayNetworks(){}
    void status(String s){}
    void form(){}
    void retry(){retries++;}
    final BlockingQueue<Runnable> main=new LinkedBlockingQueue<>();
    void runOnUiThread(Runnable r){main.add(r);}
    static class Dialog {void dismiss(){}}
    Dialog dialog;
    static class Button {
        boolean enabled; float alpha;
        java.util.function.Consumer<Object> listener;
        void primary(String text,Runnable action){}
        void setEnabled(boolean x){enabled=x;}
        void setText(String text){}
        void setAlpha(float x){alpha=x;}
        void setOnClickListener(java.util.function.Consumer<Object> x){listener=x;}
    }
    Button home=new Button(),internetAction=new Button();
    void save(String name,String pass)throws Exception {
        dialog=new Dialog();
        store(new String[]{name,pass});
        main.poll(2,TimeUnit.SECONDS).run();
        assert !loading;
    }
''' + store + primary + probe + reset + '''
    public static void main(String[] args)throws Exception {
        JoinTest join=new JoinTest();
        CarNetwork phone=CarNetwork.PHONE,data=CarNetwork.INTERNET;
        join.source=phone;
        join.profile=phone.saved=new String[]{"phone","fixture"};
        join.internet=true;
        data.fail=true;
        join.save("data","fixture2");
        assert join.source==phone && join.retries==0 && PhoneWifi.changes==0;
        data.fail=false;
        join.save("data","fixture2");
        assert join.source==data && join.retries==1 && PhoneWifi.changes==1;
        assert data.saved[0].equals("data") && phone.saved[0].equals("phone") && phone.writes==0;
        join.save("data","fixture2");
        assert data.writes==2 && PhoneWifi.changes==1;
        join.primary("busy",null);
        assert !join.internetAction.enabled && join.internetAction.listener==null && join.internetAction.alpha<1;
        join.primary("resume",join::retry);
        assert join.internetAction.enabled && join.internetAction.alpha==1;
        join.internetAction.listener.accept(null);
        assert join.retries==3;
        assert !join.joinOnce;
        Network network=new Network();
        for(int failure=0;failure<3;failure++){
            join.signal.online=true;join.checkedNetwork=network;
            PhoneNetwork.current=failure==0?null:new Network();
            PhoneNetwork.denied=failure==2;
            join.probe(network);assert !join.internetAction.enabled;
            join.main.poll(2,TimeUnit.SECONDS).run();
            assert join.checkedNetwork==null && !join.probing && !join.signal.online && join.internetAction.enabled;
            PhoneNetwork.denied=false;
            PhoneNetwork.current=join.checkedNetwork=network;
            join.probe(network);
            join.main.poll(2,TimeUnit.SECONDS).run();
            assert join.signal.online && join.internetAction.enabled && !join.probing;
        }
        join.probe(network);join.resetNetwork();join.probe(network);
        Runnable first=join.main.poll(2,TimeUnit.SECONDS),second=join.main.poll(2,TimeUnit.SECONDS);
        first.run();second.run();
        assert join.signal.online && join.internetAction.enabled && !join.probing;
        join.source=phone;join.internet=false;join.edit=true;join.profile=phone.saved;
        join.save("phone","fixture3");
        assert phone.writes==1 && phone.saved[1].equals("fixture3") && data.saved[1].equals("fixture2");
        assert PhoneWifi.changes==2;
        JoinTest manual=new JoinTest();
        manual.save("phone","fixture");
        assert manual.joinOnce && manual.retries==1;
        System.out.println("OK profile save: internet fallback, failure, no-op, password isolation, probe button");
    }
}
'''
jdk=Path('/opt/homebrew/opt/openjdk/bin')
with TemporaryDirectory() as temp:
    file=Path(temp)/'JoinTest.java'
    file.write_text(fixture)
    subprocess.run([jdk/'javac','-d',temp,file],check=True)
    subprocess.run([jdk/'java','-ea','-cp',temp,'JoinTest'],check=True)
