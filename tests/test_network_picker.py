"""Run production scan aggregation with Android results containing only fixture data."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]
java=Path('/opt/homebrew/opt/openjdk/bin')
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'android/net/wifi/ScanResult.java'
 p.parent.mkdir(parents=True)
 p.write_text("""package android.net.wifi;
public class ScanResult {
 public String SSID;
 public int level,frequency;
 public ScanResult(String s,int l,int f){SSID=s;level=l;frequency=f;}
}""")
 t=Path(d)/'PickerTest.java'
 t.write_text("""package dev.fio.livi;
import android.net.wifi.ScanResult;
import java.util.*;
public class PickerTest {
 public static void main(String[] args) {
  List<ScanResult> scans=Arrays.asList(
   new ScanResult("iPhone Алекс",-70,2412),new ScanResult("iPhone Алекс",-40,5180),
   new ScanResult("O'Phone",-40,5200),new ScanResult("phone",-80,2412),
   new ScanResult("",-20,2412),new ScanResult(null,-20,2412),null,
   new ScanResult("Phone",-90,2412));
  List<WifiNetworkPicker.Network> rows=WifiNetworkPicker.networks(scans);
  assert rows.size()==4;
  assert WifiNetworkPicker.nearby(scans,null).size()==4;
  assert WifiNetworkPicker.nearby(scans,"phone").size()==3;
  assert WifiNetworkPicker.nearby(scans,"phone").get(2).ssid.equals("Phone");
  assert WifiNetworkPicker.nearby(scans,"iPhone Алекс").size()==3;
  assert WifiNetworkPicker.nearby(scans,"missing").size()==4;
  assert WifiNetworkPicker.nearby(null,"phone").isEmpty();
  assert rows.get(0).ssid.equals("O'Phone");
  assert rows.get(1).ssid.equals("iPhone Алекс");
  assert rows.get(1).level==-40 && rows.get(1).low && rows.get(1).high;
  assert rows.get(1).label().endsWith("2,4 / 5 ГГц");
  assert rows.get(2).ssid.equals("phone") && rows.get(3).ssid.equals("Phone");
  assert WifiNetworkPicker.networks(null).isEmpty();
  assert WifiNetworkPicker.networks(Collections.emptyList()).isEmpty();
  System.out.println("OK scan list: merge bands, strongest signal, deterministic order, exact Unicode SSID, hidden entries, empty results");
 }
}""")
 jar=root/'toolchain/android/platforms/android-36/android.jar'
 src=root/'LIVI-main/android/app/src/main/java/dev/fio/livi/WifiNetworkPicker.java'
 subprocess.run([java/'javac','-cp',jar,'-d',d,p,t,src,root/'shared/NyanHome.java',root/'shared/NyanDialog.java',root/'nyanplay/Glass.java'],check=True)
 subprocess.run([java/'java','-ea','-cp',d+':'+str(jar),'dev.fio.livi.PickerTest'],check=True)
