// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.*;
import android.content.*;
import android.net.wifi.*;
import android.os.Handler;
import android.widget.*;
import android.view.*;
import android.util.TypedValue;
import java.util.function.Consumer;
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
            return ssid+(band().isEmpty()?"":" · "+band());
        }
        String band(){
            return low && high?"2,4 / 5 ГГц":high?"5 ГГц":low?"2,4 ГГц":"";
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
    private BaseAdapter inline;
    private String saved;
    private boolean registered,scanning;
    private final Runnable secondPass=()->{if(registered && !scanning)scan();};
    private List<Network> entries=Collections.emptyList();
    private final Runnable timeout=()->{
        scanning=false;
        refresh(false);
    };

    WifiNetworkPicker(Activity host,WifiManager wifi,EditText name) {
        this.host=host;this.wifi=wifi;this.name=name;
    }

    private int px(int size){
        android.util.DisplayMetrics m=host.getResources().getDisplayMetrics();
        return Math.round(size*Math.min(m.widthPixels/1280f,m.heightPixels/640f));
    }

    private TextView label(String value,int size,int color){
        TextView v=new TextView(host);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    void attach(LinearLayout panel,String profile,Consumer<String> select){
        saved=profile;
        status=label("",19,0xffacbed0);
        panel.addView(status,-1,px(64));
        ListView list=new ListView(host);
        list.setDivider(new android.graphics.drawable.ColorDrawable(0x24ffffff));
        list.setDividerHeight(px(1));
        inline=new BaseAdapter(){
            public int getCount(){return entries.size();}
            public Network getItem(int position){return entries.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int position,View recycled,ViewGroup parent){
                Network n=getItem(position);
                LinearLayout row;
                if(recycled==null){
                    row=new LinearLayout(host);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(px(12),0,px(12),0);
                    row.setMinimumHeight(px(84));
                    TextView title=label("",24,0xfff6f9ff);
                    title.setSingleLine(true);
                    title.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
                    row.addView(label("",18,0xffacbed0));
                    LinearLayout meter=new LinearLayout(host);
                    meter.setGravity(Gravity.BOTTOM);
                    for(int i=0;i<4;i++){
                        View bar=new View(host);
                        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(5),px(7+5*i));
                        lp.leftMargin=px(i==0?18:4);
                        meter.addView(bar,lp);
                    }
                    row.addView(meter);
                }else row=(LinearLayout)recycled;
                ((TextView)row.getChildAt(0)).setText(n.ssid);
                ((TextView)row.getChildAt(1)).setText(n.band());
                LinearLayout meter=(LinearLayout)row.getChildAt(2);
                int bars=n.level>=-55?4:n.level>=-67?3:n.level>=-78?2:1;
                for(int i=0;i<4;i++)meter.getChildAt(i).setBackgroundColor(i<bars?0xff69efd5:0xff435767);
                row.setContentDescription(n.label()+", сигнал "+bars+" из 4");
                return row;
            }
        };
        list.setAdapter(inline);
        list.setOnItemClickListener((parent,view,position,id)->{
            if(position<entries.size())select.accept(entries.get(position).ssid);
        });
        panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        try{
            host.registerReceiver(receiver,new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
            registered=true;
            scan();
            handler.postDelayed(secondPass,15000);
        }catch(SecurityException denied){status.setText("Разрешите доступ к геопозиции для поиска сетей.");}
    }

    void show() {
        LinearLayout content=new LinearLayout(host);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding=px(26);
        content.setPadding(padding,0,padding,0);
        content.setLayoutParams(new LinearLayout.LayoutParams(-1,px(360)));
        dialog=new AlertDialog.Builder(host,android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Доступные сети").setView(content)
                .setPositiveButton("Ввести вручную",(d,w)->name.requestFocus())
                .setNegativeButton("Закрыть",null).setNeutralButton("Обновить",null).create();
        dialog.setOnDismissListener(d->close());
        dialog.show();
        dialog.getWindow().setLayout(px(830),px(540));
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->scan());
        attach(content,null,ssid->{
            name.setText(ssid);
            name.setSelection(name.length());
            dialog.dismiss();
        });
    }

    void scan() {
        if(scanning)return;
        handler.removeCallbacks(timeout);
        try {
            scanning=wifi.startScan();
            if(scanning){
                refresh(false);
                handler.postDelayed(timeout,12000);
            }
            else refresh(false);
        } catch(SecurityException denied) {
            scanning=false;
            status.setText("Android запретил сканирование. Проверьте разрешение на геопозицию.");
        }
    }

    static List<Network> nearby(List<ScanResult> scans,String saved){
        List<Network> all=networks(scans);
        all.removeIf(n->n.ssid.equals(saved));
        return all;
    }

    private void refresh(boolean fresh) {
        if(!registered)return;
        try {
            if(fresh || entries.isEmpty()){
                entries=nearby(wifi.getScanResults(),saved);
                inline.notifyDataSetChanged();
            }
            status.setText(scanning?"Ищем сети…":!fresh?
                    (entries.isEmpty()?"Поиск недоступен. Попробуйте позже.":"Показаны прошлые результаты."):
                    entries.isEmpty()?(saved==null?"Сетей не видно. Откройте «Режим модема» на iPhone.":"Других сетей не видно."):
                    "Выберите сеть для подключения");
        } catch(SecurityException denied) {
            status.setText("Android запретил чтение списка сетей. Проверьте разрешения.");
        }
    }

    private final BroadcastReceiver receiver=new BroadcastReceiver() {
        @Override public void onReceive(Context c,Intent intent) {
            if(!WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(intent.getAction()))return;
            handler.removeCallbacks(timeout);
            scanning=false;
            refresh(intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED,false));
        }
    };

    void close() {
        handler.removeCallbacks(secondPass);
        scanning=false;
        handler.removeCallbacks(timeout);
        if(registered) {
            host.unregisterReceiver(receiver);
            registered=false;
        }
        if(dialog!=null) {AlertDialog old=dialog;dialog=null;old.dismiss();}
    }
}
