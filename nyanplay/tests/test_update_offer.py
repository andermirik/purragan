"""Exercise the actual network choice, prompt and click without networking or Android."""
from pathlib import Path
import tempfile
import subprocess

panel = Path('UpdateActivity.java').read_text()
settings = Path('PlaySettings.java').read_text()
methods = panel[panel.index('    private static class Problem'):panel.index('    private ReleaseDownload.Route route()')]
action = settings[settings.index('    void connectForUpdates()'):settings.index('    private void internet()')]
assert 'connectionOffer(e,fallback!=null)' in panel
assert 'connectionOffer(e,catalog!=null)' in panel
source = """
package dev.univ.nyanplay;
import java.io.*;
class Offer extends ReleaseDownloadTest {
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
        volatile Network[] networks={};
        Network[] getAllNetworks(){return networks;}
        NetworkCapabilities getNetworkCapabilities(Network n){return n;}
    }
    ConnectivityManager cm=new ConnectivityManager();
    ConnectivityManager getSystemService(Class<ConnectivityManager> id){return cm;}
    Network wifi()throws Problem{return wifi(this);}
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
""" + methods.replace('android.content.Context context','Offer context') + action + """
    void transferLost(boolean duringRead)throws Exception {
        folder=java.nio.file.Files.createTempDirectory("update-offer").toFile();
        part=new File(folder,"out");
        payload=new byte[1024*1024];
        preparePayload();
        cm.networks=duringRead?new Network[]{new Network(1)}:new Network[0];
        java.util.concurrent.atomic.AtomicInteger selections=new java.util.concurrent.atomic.AtomicInteger();
        Server server=new Server("disconnected"){
            public void check()throws IOException{wifi();}
            void afterRead()throws IOException{
                if(delivered.get()>payload.length/2){
                    cm.networks=new Network[0];
                    throw new java.net.SocketException("test");
                }
            }
        };
        ReleaseDownload transfer=new ReleaseDownload(folder,URL,payload.length,digest,"test",()->{
            selections.incrementAndGet();
            wifi();
            return server;
        },(n,s)->{});
        click=null;held=duringRead;
        try{transfer.download(part);throw new AssertionError();}
        catch(IOException e){
            assert e instanceof NoWifi && offerConnection(e):e.getClass();
            connectionOffer(e,true);
        }
        assert selections.get()==1 && click!=null && message.startsWith("Нет Wi-Fi");
        assert title.startsWith(duringRead?"Переподключиться":"Подключиться");
        File parts=new File(folder,"release-parts");
        long saved=0;
        for(File piece:parts.listFiles())saved+=piece.length();
        assert duringRead?(saved>0 && saved<payload.length):(saved==0 && server.ranges.isEmpty());
        Server resume=new Server("resume");
        run(resume,digest);
        assert resume.delivered.get()==payload.length-saved;
        java.nio.file.Files.delete(part.toPath());
        java.nio.file.Files.delete(parts.toPath());
        java.nio.file.Files.delete(folder.toPath());
    }
    void dns(boolean persistent)throws Exception {
        folder=java.nio.file.Files.createTempDirectory("update-dns").toFile();
        part=new File(folder,"out");
        payload=new byte[1024*1024];
        preparePayload();
        cm.networks=new Network[]{new Network(1)};
        Server server=new Server("dns");
        java.util.concurrent.atomic.AtomicInteger attempts=new java.util.concurrent.atomic.AtomicInteger();
        ReleaseDownload.Route route=new ReleaseDownload.Route(){
            public void check()throws IOException{wifi();}
            public javax.net.ssl.HttpsURLConnection open(java.net.URL url)throws IOException{
                if(attempts.incrementAndGet()==1 || persistent)throw new java.net.UnknownHostException();
                return server.open(url);
            }
        };
        ReleaseDownload transfer=new ReleaseDownload(folder,URL,payload.length,digest,"test",()->route,(n,s)->{});
        click=null;held=true;
        try{
            assert transfer.download(part).equals(digest);
            assert !persistent && attempts.get()==5 && server.delivered.get()==payload.length;
        }catch(IOException e){
            assert persistent && attempts.get()>1 && attempts.get()<=8:attempts.get();
            assert server.ranges.isEmpty() && offerConnection(e):e.getClass();
            connectionOffer(e,true);
            assert click!=null && title.startsWith("Переподключиться") && message.startsWith("Нет связи с GitHub");
        }
        java.nio.file.Files.deleteIfExists(part.toPath());
        java.nio.file.Files.delete(new File(folder,"release-parts").toPath());
        java.nio.file.Files.delete(folder.toPath());
    }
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
        transferLost(false);
        transferLost(true);
        dns(false);
        dns(true);
    }
    public static void main(String[] args)throws Exception {new Offer().run();}
}
"""
with tempfile.TemporaryDirectory() as work:
    Path(work, 'Offer.java').write_text(source)
    subprocess.run(['javac', '-d', work, 'Offer.java', str(Path('ReleaseDownload.java').resolve()),
                    str(Path('tests/ReleaseDownloadTest.java').resolve())], cwd=work, check=True)
    subprocess.run(['java', '-ea', 'dev.univ.nyanplay.Offer'], cwd=work, check=True, timeout=10)
print("OK updates: explicit hotspot connection, cached/offline, reconnect before and during download, preserved parts, transient and persistent DNS errors, busy, Wi-Fi route and API errors")
