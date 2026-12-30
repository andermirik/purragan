"""Complete an earlier Wi-Fi operation after a new boot or power-off."""
from pathlib import Path
import tempfile
import subprocess

text = Path('LocalWifiService.java').read_text()
finish = text[text.index('    private void finishRequest('):text.index('    private void internet(')]
source = """
class Wake {
    long requestPower=1,pendingPower=2;
    boolean checking,deny=true,running=true;
    int stops,starts;
    String checkedResult;
    void stopIdle(int id){assert id==3;stops++;}
    void boot(Wake context){assert !running;starts++;if(deny)throw new SecurityException();}
    static class InternetSession {static boolean active(Wake context){return false;}}
    static class BootReceiver {
        static long power=2;
        static String status;
        static long currentPower(){return power;}
        static void networkFinished(Wake context,long p,String s){assert p==power;status=s;}
    }
    static class Startup {static boolean needsPreparation(String s,boolean ap){return true;}}
    static class NetworkUi {static int READY=3;}
    static class MainActivity {static boolean hotspot(){return true;}}
    static String last(Wake context){return "";}
    static int phase(Wake context){return 3;}
""" + finish + """
    public static void main(String[] args) {
        Wake w=new Wake();w.finishRequest(3);
        assert w.starts==1 && w.stops==1 && !w.running && w.pendingPower==-1;
        assert BootReceiver.status.contains("не запустил");
        BootReceiver.status=null;
        w=new Wake();w.deny=false;w.finishRequest(3);
        assert w.starts==1 && w.stops==0 && BootReceiver.status==null;
        w=new Wake();BootReceiver.power=-1;w.finishRequest(3);
        assert w.starts==0 && w.stops==1 && BootReceiver.status==null;
        w=new Wake();BootReceiver.power=w.requestPower=w.pendingPower;w.finishRequest(3);
        assert w.starts==0 && w.stops==1 && BootReceiver.status.contains("готова");
        System.out.println("OK superseded Wi-Fi, service denial, power-off and success");
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    path=Path(tmp)/'Wake.java'
    path.write_text(source)
    subprocess.run(['javac','-d',tmp,path],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'Wake'],check=True)
