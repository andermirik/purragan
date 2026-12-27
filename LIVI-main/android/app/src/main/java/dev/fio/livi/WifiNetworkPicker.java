// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.*;
import android.content.*;
import android.net.wifi.*;
import android.os.Handler;
import android.widget.*;
import java.util.*;

final class WifiNetworkPicker {
    static final class Network {
        final String ssid;
        int level;
        boolean low,high;
        Network(ScanResult scan) { ssid=scan.SSID;level=scan.level;add(scan); }
        void add(ScanResult scan) {
            level=Math.max(level,scan.level);
            low|=scan.frequency>=2400 && scan.frequency<2500;
            high|=scan.frequency>=4900 && scan.frequency<5900;
        }
        String label() {
            return ssid+(low && high?" · 2,4 / 5 ГГц":high?" · 5 ГГц":low?" · 2,4 ГГц":"");
        }
    }

    static List<Network> networks(List<ScanResult> scans) {
        Map<String,Network> unique=new HashMap<>();
        if(scans!=null) for(ScanResult scan:scans) {
            if(scan==null || scan.SSID==null || scan.SSID.isEmpty()) continue;
            Network network=unique.get(scan.SSID);
            if(network==null) unique.put(scan.SSID,new Network(scan));
            else network.add(scan);
        }
        List<Network> result=new ArrayList<>(unique.values());
        result.sort(Comparator.comparingInt((Network n)->n.level).reversed().thenComparing(n->n.ssid));
        return result;
    }

    private final Activity host;
    private final WifiManager wifi;
    private final EditText name;
    private final Handler handler=new Handler();
    private AlertDialog dialog;
    private TextView status;
    private ArrayAdapter<String> adapter;
    private List<Network> entries=Collections.emptyList();
    private boolean registered;
    private final Runnable timeout=()->refresh("Новых результатов пока нет. Показаны последние доступные сети.");

    WifiNetworkPicker(Activity host,WifiManager wifi,EditText name) {
        this.host=host;this.wifi=wifi;this.name=name;
    }

    void show() {
        LinearLayout content=new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding=(int)(20*host.getResources().getDisplayMetrics().density);
        content.setPadding(padding,0,padding,0);
        status=new TextView(host);
        content.addView(status);
        ListView list=new ListView(host);
        adapter=new ArrayAdapter<>(host,android.R.layout.simple_list_item_1,new ArrayList<>());
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent,view,position,id)->{
            if(position<0 || position>=entries.size())return;
            name.setText(entries.get(position).ssid);
            name.setSelection(name.length());
            dialog.dismiss();
        });
        content.addView(list,new LinearLayout.LayoutParams(-1,(int)(260*host.getResources().getDisplayMetrics().density)));
        dialog=new AlertDialog.Builder(host).setTitle("Доступные сети Wi-Fi").setView(content)
                .setPositiveButton("Ввести вручную",(d,w)->name.requestFocus())
                .setNegativeButton("Закрыть",null).setNeutralButton("Обновить",null).create();
        dialog.setOnDismissListener(d->close());
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->scan());
        try {
            host.registerReceiver(receiver,new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
            registered=true;
            scan();
        } catch(SecurityException denied) {
            status.setText("Android запретил сканирование. Проверьте разрешение на геопозицию.");
        }
    }

    private void scan() {
        handler.removeCallbacks(timeout);
        try {
            refresh("Последние доступные сети. Ищем обновления…");
            if(wifi.startScan()) handler.postDelayed(timeout,12000);
            else refresh("Android не запустил новое сканирование. Показаны последние доступные сети.");
        } catch(SecurityException denied) {
            status.setText("Android запретил сканирование. Проверьте разрешение на геопозицию.");
        }
    }

    private void refresh(String message) {
        if(dialog==null || !dialog.isShowing())return;
        try {
            entries=networks(wifi.getScanResults());
            adapter.clear();
            for(Network n:entries)adapter.add(n.label());
            adapter.notifyDataSetChanged();
            status.setText(entries.isEmpty()?"Сетей с именем пока нет. Включите режим модема на iPhone и обновите список. Скрытую сеть можно ввести вручную.":message);
        } catch(SecurityException denied) {
            status.setText("Android запретил чтение списка сетей. Проверьте разрешения.");
        }
    }

    private final BroadcastReceiver receiver=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent intent) {
            if(!WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(intent.getAction()))return;
            handler.removeCallbacks(timeout);
            refresh(intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED,false)?
                    "Нажмите на сеть. Пароль вводится в основной форме.":
                    "Сканирование не обновилось. Показаны последние доступные сети.");
        }
    };

    void close() {
        handler.removeCallbacks(timeout);
        if(registered) {
            host.unregisterReceiver(receiver);
            registered=false;
        }
        if(dialog!=null) {AlertDialog old=dialog;dialog=null;old.dismiss();}
    }
}
