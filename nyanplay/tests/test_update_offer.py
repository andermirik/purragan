"""Exercise the actual network choice, prompt and click without networking or Android."""
from pathlib import Path
import tempfile
import subprocess

panel = Path('UpdateActivity.java').read_text()
settings = Path('PlaySettings.java').read_text()
methods = panel[panel.index('    private static class Problem'):panel.index('    private void check(Network n)')]
action = settings[settings.index('    void connectForUpdates()'):settings.index('    private void internet()')]
assert 'connectionOffer(e,fallback!=null)' in panel
assert 'connectionOffer(e,catalog!=null)' in panel
source = """
import java.io.*;
class Offer {
    static boolean held,switching;
    int page=5,connects;
    boolean installingInternet,installing;
    Offer releases=this,host=this,screen=this,status=this;
    static final int INTERNET=0,CONNECTIVITY_SERVICE=0;
    class Tab {void performClick(){page=INTERNET;}}
    Tab[] tabs={new Tab()};
    boolean updatesVisible(){return page==5;}
    void connectInternet(){connects++;}
    static class LocalWifiService {static boolean internetSwitching(){return switching;}}
    static class NetworkCapabilities {
        static final int TRANSPORT_WIFI=1,TRANSPORT_VPN=2;
        int transports;
        boolean hasTransport(int t){return (transports&t)!=0;}
    }
    static class Network extends NetworkCapabilities {Network(int v){transports=v;}}
    static class ConnectivityManager {
        Network[] networks={};
        Network[] getAllNetworks(){return networks;}
        NetworkCapabilities getNetworkCapabilities(Network n){return n;}
    }
    ConnectivityManager cm=new ConnectivityManager();
    ConnectivityManager getSystemService(int id){return cm;}
    static class NyanHome {static int WHITE;}
    static class Glass {
        static Object button(Offer screen,String label,boolean primary,Runnable action){
            return screen.button(label,primary,action);
        }
    }
    static class InternetSession {static boolean active(Offer host){return held;}}
    static class LinearLayout {
        static class LayoutParams {LayoutParams(int w,int h){} int topMargin;}
        static final int VERTICAL=1;
        LinearLayout(Offer host){}
        void setOrientation(int i){}
        void addView(Object v,int pos,LayoutParams lp){assert pos==0;}
        void addView(Object v,LayoutParams lp){}
    }
    LinearLayout rows=new LinearLayout(this);
    int px(int v){return v;}
    Runnable click;
    String title,message;
    Object button(String t,boolean primary,Runnable cb){title=t;click=cb;return null;}
    void line(LinearLayout view,String s,int size,int color,int gap){}
    void setText(String s){message=s;}
""" + methods + action + """
    void run() throws Exception {
        connectionOffer(new Problem("HTTP 403"),true);
        connectionOffer(new IOException("catalog"),false);
        assert click==null;
        cm.networks=new Network[]{new Network(3),new Network(0)};
        try {wifi();throw new AssertionError();}
        catch(NoWifi e){connectionOffer(e,true);}
        assert message.contains("сохранён") && title.startsWith("Подключиться");
        assert connects==0 && page==5;
        click.run();click.run();assert page==INTERNET && connects==1;
        page=5;held=true;connectionOffer(new java.net.UnknownHostException(),false);
        assert title.startsWith("Переподключиться") && !message.contains("сохранён");
        installing=true;click.run();assert connects==1;
        installing=false;click.run();assert connects==2;
        Network wifi=new Network(1);
        cm.networks=new Network[]{new Network(0),wifi};assert wifi()==wifi;
        switching=true;
        try {wifi();throw new AssertionError();}catch(Problem e){assert !offerConnection(e);}
        switching=false;cm.networks=new Network[]{wifi,new Network(1)};
        try {wifi();throw new AssertionError();}catch(Problem e){assert !offerConnection(e);}
    }
    public static void main(String[] args)throws Exception {new Offer().run();}
}
"""
with tempfile.TemporaryDirectory() as work:
    Path(work, 'Offer.java').write_text(source)
    subprocess.run(['javac', 'Offer.java'], cwd=work, check=True)
    subprocess.run(['java', '-ea', 'Offer'], cwd=work, check=True)
print("OK updates: explicit hotspot connection, cached/offline, reconnect, busy, Wi-Fi route and API errors")
