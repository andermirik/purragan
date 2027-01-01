"""Run WifiHal against Android 9 callback shapes, without a radio or binder."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[1]
package = 'package android.hardware.wifi.V1_0;\nimport java.util.*;\n'
wifi = package + """
public class IWifi {
    public static class Status {public int code;}
    public static IWifi getService(boolean retry){assert !retry;return new IWifi();}
    public boolean isStarted(){return true;}
    public interface getChipIdsCallback {void onValues(Status s,List<Integer> ids);}
    public interface getChipCallback {void onValues(Status s,IWifiChip chip);}
    public void getChipIds(getChipIdsCallback cb){cb.onValues(new Status(),Arrays.asList(3));}
    public void getChip(int id,getChipCallback cb){assert id==3;cb.onValues(new Status(),new IWifiChip());}
}
"""
chip = package + """
public class IWifiChip {
    public static boolean fail;
    public static List<?> modes,ap,sta,p2p,nan;
    public static class Mode {
        public int id;
        public List<?> availableCombinations;
        public Mode(int i,Object... c){id=i;availableCombinations=Arrays.asList(c);}
    }
    public static class Combo {
        public List<?> limits;
        public Combo(Object... ls){limits=Arrays.asList(ls);}
    }
    public static class Limit {
        public int maxIfaces;
        public List<Integer> types;
        public Limit(int n,Integer... ts){maxIfaces=n;types=Arrays.asList(ts);}
    }
"""
for method,value in [('getMode','7'),('getAvailableModes','modes'),('getApIfaceNames','ap'),
                     ('getStaIfaceNames','sta'),('getP2pIfaceNames','p2p'),('getNanIfaceNames','nan')]:
    chip += f"""
    public interface {method}Callback {{void onValues(IWifi.Status status,Object value);}}
    public void {method}({method}Callback cb){{
        IWifi.Status s=new IWifi.Status();
        if(fail && "{method}".equals("getNanIfaceNames"))s.code=1;
        cb.onValues(s,{value});
    }}
"""
chip += '}'
test = """
package dev.univ.nyanplay;
import static android.hardware.wifi.V1_0.IWifiChip.*;
import static java.util.Arrays.asList;
public class ProbeTest {
    public static void main(String[] args)throws Exception {
        ap=asList("ap0");sta=p2p=nan=asList();
        Combo either=new Combo(new Limit(1,0,1));
        Combo both=new Combo(new Limit(1,0),new Limit(1,1));
        modes=asList(new Mode(7,either),new Mode(8,both));
        WifiHal.Result r=WifiHal.inspect();
        assert r.available && !r.pair && !r.ready();
        modes=asList(new Mode(7,new Combo(new Limit(1,0)),new Combo(new Limit(1,1))));
        assert !WifiHal.inspect().available;
        modes=asList(new Mode(7,both));
        assert WifiHal.inspect().ready();
        sta=asList("wlan0");
        assert WifiHal.inspect().ready();
        p2p=asList("p2p0");
        assert !WifiHal.inspect().ready();
        modes=asList(new Mode(7,new Combo(new Limit(2,0,1),new Limit(1,0,2))));
        assert WifiHal.inspect().ready();
        nan=asList("nan0");
        assert !WifiHal.inspect().ready();
        nan=asList();ap=asList();
        assert !WifiHal.inspect().ready();
        fail=true;
        try {WifiHal.inspect();throw new AssertionError();}
        catch(IllegalStateException expected){assert expected.getMessage().equals("getNanIfaceNames");}
    }
}
"""
with TemporaryDirectory() as tmp:
    files = []
    for name,src in [('IWifi',wifi),('IWifiChip',chip),('ProbeTest',test)]:
        path = Path(tmp)/(name+'.java')
        path.write_text(src)
        files.append(path)
    subprocess.run(['javac','--release','8','-d',tmp,root/'WifiHal.java',*files],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'dev.univ.nyanplay.ProbeTest'],check=True)
