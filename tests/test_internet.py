"""Run production InternetProbe and PhoneNetwork.internetNetwork with deterministic transports."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root=Path(__file__).resolve().parents[1]
src=root/'LIVI-main/android/app/src/main/java/dev/fio/livi'
jdk=Path('/opt/homebrew/opt/openjdk/bin')
s=(src/'PhoneNetwork.java').read_text()
a=s.index('    static Network internetNetwork(')
b=s.index('    static void detach()',a)
method=s[a:b]
network='''package android.net;
public class Network {
 public Fake last;
 public java.net.URLConnection openConnection(java.net.URL url)throws Exception {return last=new Fake(url);}
 public static class Fake extends javax.net.ssl.HttpsURLConnection {
  public boolean closed;
  Fake(java.net.URL url){super(url);}
  public int getResponseCode(){return 200;}
  public void disconnect(){closed=true;}
  public boolean usingProxy(){return false;}
  public void connect(){}
  public String getCipherSuite(){return "TLS";}
  public java.security.cert.Certificate[] getLocalCertificates(){return null;}
  public java.security.cert.Certificate[] getServerCertificates(){return null;}
 }
}'''
fixture='''package dev.fio.livi;
import android.net.Network;
import java.net.*;
import java.util.*;
class PhoneNetwork {
'''+method+'''}
class Context {
 final WifiManager wifi=new WifiManager(); final ConnectivityManager cm=new ConnectivityManager();
 <T>T getSystemService(Class<T> type){return type.cast(type==WifiManager.class?wifi:cm);}
}
class WifiInfo {
 String ssid="\\"phone\\""; int frequency=2412;
 String getSSID(){return ssid;} int getNetworkId(){return 7;}
}
class WifiManager {final WifiInfo info=new WifiInfo();WifiInfo getConnectionInfo(){return info;}}
class PhoneWifi {
 static boolean secure=true;
 static String quoted(String x){return "\\""+x+"\\"";}
 static boolean protectedNetwork(WifiManager w,int id,String s){return secure;}
}
class CarHotspot {static boolean ap; static boolean present(){return ap;}}
class ConnectivityManager {
 Network[] networks={new Network()}; final NetworkCapabilities caps=new NetworkCapabilities();
 final LinkProperties props=new LinkProperties();
 Network[] getAllNetworks(){return networks;}
 NetworkCapabilities getNetworkCapabilities(Network n){return caps;}
 LinkProperties getLinkProperties(Network n){return props;}
}
class NetworkCapabilities {
 static final int TRANSPORT_WIFI=1,TRANSPORT_VPN=4;
 boolean wifi=true,vpn;
 boolean hasTransport(int t){return t==1?wifi:vpn;}
}
class LinkProperties {
 List<LinkAddress> addresses=new ArrayList<>();
 List<LinkAddress> getLinkAddresses(){return addresses;}
}
class LinkAddress {
 final InetAddress address;
 LinkAddress(String s)throws Exception{address=InetAddress.getByName(s);}
 InetAddress getAddress(){return address;}
}
public class InternetTest {
 public static void main(String[] args)throws Exception {
  Context c=new Context();
  c.cm.props.addresses.add(new LinkAddress("172.20.10.2"));
  assert PhoneNetwork.internetNetwork(c,"phone")==c.cm.networks[0]; // 2.4 GHz accepted
  c.wifi.info.frequency=5180;
  assert PhoneNetwork.internetNetwork(c,"phone")==c.cm.networks[0];
  c.cm.props.addresses.clear();c.cm.props.addresses.add(new LinkAddress("2001:db8::2"));
  assert PhoneNetwork.internetNetwork(c,"phone")==c.cm.networks[0]; // IPv6 accepted
  assert PhoneNetwork.internetNetwork(c,"other")==null;
  CarHotspot.ap=true;assert PhoneNetwork.internetNetwork(c,"phone")==null;CarHotspot.ap=false;
  PhoneWifi.secure=false;assert PhoneNetwork.internetNetwork(c,"phone")==null;PhoneWifi.secure=true;
  c.cm.caps.vpn=true;assert PhoneNetwork.internetNetwork(c,"phone")==null;c.cm.caps.vpn=false;
  c.cm.props.addresses.clear();c.cm.props.addresses.add(new LinkAddress("fe80::1"));
  assert PhoneNetwork.internetNetwork(c,"phone")==null;
  c.cm.props.addresses.clear();assert PhoneNetwork.internetNetwork(c,"phone")==null;
  c.cm.props.addresses.add(new LinkAddress("172.20.10.2"));
  c.cm.networks=new Network[]{new Network(),new Network()};assert PhoneNetwork.internetNetwork(c,"phone")==null;
  List<String> calls=new ArrayList<>();
  InternetProbe.Result ok=InternetProbe.check(url->{calls.add(url);return 200;});
  assert ok.internet() && ok.github() && calls.size()==1 && calls.get(0).equals("https://github.com/");
  calls.clear();
  InternetProbe.Result fallback=InternetProbe.check(url->{calls.add(url);if(calls.size()==1)throw new java.io.IOException();return 204;});
  assert fallback.internet() && !fallback.github() && calls.size()==2;
  InternetProbe.Result denied=InternetProbe.check(url->403);
  assert denied.internet() && !denied.github() && denied.message().contains("403");
  InternetProbe.Result offline=InternetProbe.check(url->{throw new java.io.IOException();});
  assert !offline.internet() && !offline.github();
  Network bound=new Network();InternetProbe.check(bound);
  assert bound.last.getRequestMethod().equals("HEAD") && bound.last.getConnectTimeout()==6000
    && bound.last.getReadTimeout()==6000 && !bound.last.getInstanceFollowRedirects() && bound.last.closed;
  assert bound.last.getSSLSocketFactory()==javax.net.ssl.HttpsURLConnection.getDefaultSSLSocketFactory();
  assert bound.last.getHostnameVerifier()==javax.net.ssl.HttpsURLConnection.getDefaultHostnameVerifier();
  System.out.println("OK internet: 2.4/5 GHz, IPv6, exact protected SSID, no AP/VPN/ambiguous networks; network-bound HEAD/TLS/timeouts/fallback");
 }
}'''
with TemporaryDirectory() as d:
    tmp=Path(d)
    files={'android/net/Network.java':network,'dev/fio/livi/InternetTest.java':fixture,
           'dev/fio/livi/InternetProbe.java':(src/'InternetProbe.java').read_text()}
    for name,value in files.items():
        path=tmp/name;path.parent.mkdir(parents=True,exist_ok=True);path.write_text(value)
    subprocess.run([jdk/'javac','-d',d,*[str(tmp/p) for p in files]],check=True)
    subprocess.run([jdk/'java','-ea','-cp',d,'dev.fio.livi.InternetTest'],check=True)
