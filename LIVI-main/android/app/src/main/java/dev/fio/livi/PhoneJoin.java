// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.wifi.*;
import android.os.Bundle;
import android.os.Handler;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.net.Network;
import dev.univ.nyanui.NyanDialog;
import dev.univ.nyanui.NyanHome;
import dev.univ.nyanplay.Glass;
import java.nio.charset.StandardCharsets;


public final class PhoneJoin extends Activity {
    private final Handler timer=new Handler();
    private NyanHome home;
    private WifiManager wifi;
    private NyanDialog dialog;
    private boolean active, loading, asked;
    private String[] profile;
    private CarNetwork source;
    private int tick;
    private int setupTicks;
    private long nextRequest;
    private boolean edit, auto, joinOnce;
    private PhoneWifi selector;
    private boolean internet,probing,receiverStarted;
    private int probeGeneration;
    private Network checkedNetwork;
    private TextView internetStatus,internetAction;
    private WifiNetworkPicker picker;
    private EditText pendingNetworkName;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        internet=getIntent().getBooleanExtra(NyanHome.INTERNET_ONLY,false);
        home=new NyanHome(this,internet);
        if(internet)internetLayout();
        setContentView(home);
        wifi=getApplicationContext().getSystemService(WifiManager.class);
        edit=getIntent().getBooleanExtra("edit_profile",false);
        auto=getIntent().getBooleanExtra("auto_wifi",true);
        status("Проверяем сеть iPhone…");
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(active && focused)dev.univ.nyanui.OpeningResult.report(getIntent(),true);
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if(!receiverStarted)dev.univ.nyanui.OpeningResult.leave(getIntent());
    }

    @Override protected void onResume() {
        super.onResume();
        dev.univ.nyanui.NyanHome.foreground(this,true);
        active=true;
        if(hasWindowFocus())dev.univ.nyanui.OpeningResult.report(getIntent(),true);
        if(pendingNetworkName!=null && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED) {
            EditText field=pendingNetworkName;
            pendingNetworkName=null;
            chooseNetwork(field);
        } else begin();
    }

    @Override protected void onPause() {
        active=false;
        joinOnce=false;
        probeGeneration++;
        probing=false;
        checkedNetwork=null;
        if(picker!=null){picker.close();picker=null;}
        timer.removeCallbacksAndMessages(null);
        if(!receiverStarted)NyanHome.foreground(this,false);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if(dialog!=null) dialog.dismiss();
        profile=null;
        pendingNetworkName=null;
        super.onDestroy();
    }

    private void begin() {
        if(!active || loading || dialog!=null || isFinishing()) return;
        timer.removeCallbacksAndMessages(null);
        if(!edit && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            if(!asked) {
                asked=true;
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},10);
            } else {
                status("Разрешите геопозицию для Purragan в настройках приложений на ГУ");
                primary("Повторить",()->{asked=false;begin();});
            }
            return;
        }
        if(!edit && (auto || joinOnce) && (CarHotspot.present() || wifi==null || !wifi.isWifiEnabled())) {
            if(setupTicks++>=20) {
                status("Wi-Fi не включился. Проверьте точку ГУ и настройки Wi-Fi");
                primary("Повторить",this::restartWifi);
                return;
            }
            if(CarHotspot.present()) status("Ждём отключения точки ГУ…");
            else if(wifi!=null) {
                status("Включаем Wi-Fi для подключения к iPhone…");
                try {wifi.setWifiEnabled(true);}
                catch(SecurityException denied) {
                    status("Android запретил включение Wi-Fi");
                    primary("Повторить",this::restartWifi);
                    return;
                }
            }
            timer.postDelayed(this::begin,1000);
            return;
        }
        loading=true;
        new Thread(()->{
            CarNetwork store=CarNetwork.forJoin(getApplicationContext(),internet);
            String[] saved=store.read(getApplicationContext());
            runOnUiThread(()->{
                loading=false;
                if(!active || isDestroyed() || isFinishing()) return;
                source=store;
                profile=saved;
                if(internet){
                    displayNetworks();
                    if(saved==null){
                        status("Откройте на iPhone «Режим модема» и выберите сеть справа. Пароль понадобится только один раз.");
                        primary("Обновить список",this::refreshNetworks);
                    }else retry();
                }else if(edit || saved==null)form();
                else retry();
            });
        },"nyan-read").start();
    }

    private LinearLayout networks;
    private TextView savedTitle,editPassword,refreshList;
    private Signal signal;

    private final class Signal extends android.view.View {
        private final android.graphics.Paint ink=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private boolean online;
        Signal(){
            super(PhoneJoin.this);
            ink.setStrokeCap(android.graphics.Paint.Cap.ROUND);
            ink.setStrokeWidth(home.px(5));
        }
        void connected(boolean state){online=state;invalidate();}
        @Override protected void onDraw(android.graphics.Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f;
            ink.setStyle(android.graphics.Paint.Style.FILL);
            ink.setColor(online?NyanHome.WIFI_SIGNAL:0x18ffffff);
            if(online)ink.setAlpha(38);
            c.drawCircle(x,y,home.px(36),ink);
            ink.setColor(online?NyanHome.WIFI_SIGNAL:NyanHome.DIM);
            y+=home.px(13);
            c.drawCircle(x,y,home.px(3),ink);
            ink.setStyle(android.graphics.Paint.Style.STROKE);
            for(int i=1;i<=3;i++){
                float r=home.px(i*10);
                c.drawArc(x-r,y-r,x+r,y+r,230,80,false,ink);
            }
        }
    }

    private TextView left(String text,int size,int color){
        TextView v=home.label(text,size,color);
        v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        return v;
    }

    private void internetLayout() {
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int edge=home.px(10);
        root.setPadding(edge,edge,edge,edge);
        home.addView(root,new android.widget.FrameLayout.LayoutParams(-1,-1));

        LinearLayout bar=new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(new Glass(home,Glass.Style.HEADER));
        bar.setPadding(home.px(21),0,home.px(13),0);
        root.addView(bar,-1,home.px(84));
        bar.addView(home.artwork("purr_wifi",home.px(93),home.px(66)),home.px(93),home.px(66));
        TextView title=left("Wi-Fi iPhone",32,NyanHome.WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(home.px(18),0,0,0);
        bar.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        TextView paused=left("CarPlay на паузе",21,NyanHome.DIM);
        paused.setPadding(0,0,home.px(24),0);
        bar.addView(paused);
        bar.addView(Glass.button(home,"Вернуться в CarPlay",false,this::returnToCarPlay),-2,home.px(60));

        LinearLayout split=new LinearLayout(this);
        split.setPadding(0,home.px(8),0,0);
        root.addView(split,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout profilePanel=new LinearLayout(this);
        profilePanel.setOrientation(LinearLayout.VERTICAL);
        profilePanel.setBackground(new Glass(home,Glass.Style.MENU));
        int pad=home.px(28);
        profilePanel.setPadding(pad,pad,pad,pad);
        split.addView(profilePanel,new LinearLayout.LayoutParams(0,-1,0.43f));
        LinearLayout identity=new LinearLayout(this);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        signal=new Signal();
        identity.addView(signal,home.px(74),home.px(74));
        identity.addView(new android.widget.Space(this),new LinearLayout.LayoutParams(0,1,1));
        editPassword=Glass.button(home,"Изменить пароль",false,()->credentials(profile[0]));
        editPassword.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,home.px(19));
        editPassword.setVisibility(android.view.View.GONE);
        identity.addView(editPassword,-2,home.px(58));
        profilePanel.addView(identity);
        savedTitle=left("Точка доступа",33,NyanHome.WHITE);
        savedTitle.setSingleLine(true);
        savedTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        profilePanel.addView(savedTitle,-1,home.px(72));
        internetStatus=left("",22,NyanHome.DIM);
        internetStatus.setGravity(Gravity.TOP|Gravity.START);
        internetStatus.setLineSpacing(home.px(3),1f);
        profilePanel.addView(internetStatus,new LinearLayout.LayoutParams(-1,0,1));
        internetAction=Glass.button(home,"Подключиться",true,this::begin);
        profilePanel.addView(internetAction,-1,home.px(72));
        TextView updates=Glass.button(home,"К обновлениям",false,()->{
            try {startActivity(new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.UpdateActivity"));}
            catch(RuntimeException missing){status("Откройте раздел «Обновления» в Purragan");}
        });
        LinearLayout.LayoutParams below=new LinearLayout.LayoutParams(-1,home.px(64));
        below.topMargin=home.px(12);
        profilePanel.addView(updates,below);

        LinearLayout right=new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setBackground(new Glass(home,Glass.Style.PANEL));
        right.setPadding(pad,home.px(19),pad,pad);
        LinearLayout.LayoutParams rightSize=new LinearLayout.LayoutParams(0,-1,0.57f);
        rightSize.leftMargin=home.px(8);
        split.addView(right,rightSize);
        LinearLayout heading=new LinearLayout(this);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.addView(left("Доступные сети",29,NyanHome.WHITE),new LinearLayout.LayoutParams(0,-1,1));
        refreshList=Glass.button(home,"Обновить",false,this::refreshNetworks);
        refreshList.setVisibility(android.view.View.GONE);
        heading.addView(refreshList,-2,home.px(60));
        right.addView(heading,-1,home.px(68));
        networks=new LinearLayout(this);
        networks.setOrientation(LinearLayout.VERTICAL);
        right.addView(networks,new LinearLayout.LayoutParams(-1,0,1));
        right.addView(Glass.button(home,"Ввести имя сети",false,()->credentials("")),-1,home.px(64));
    }

    private void returnToCarPlay(){
        active=false;probeGeneration++;timer.removeCallbacksAndMessages(null);
        try {
            startForegroundService(new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.LocalWifiService")
                    .putExtra(NyanHome.INTERNET_ACTION,"exit").putExtra(NyanHome.INTERNET_RETURN,true));
            finish();
        } catch(RuntimeException denied) {
            active=true;
            status("Не удалось вернуть CarPlay. Повторите ещё раз.");
            primary("Переподключиться",this::begin);
        }
    }

    private void refreshNetworks(){
        if(picker!=null)picker.scan();else begin();
    }

    private void displayNetworks(){
        if(picker!=null){picker.close();picker=null;}
        networks.removeAllViews();
        signal.connected(false);
        savedTitle.setText(profile==null?"Режим модема":profile[0]);
        editPassword.setVisibility(profile==null?android.view.View.GONE:android.view.View.VISIBLE);
        refreshList.setVisibility(profile==null?android.view.View.GONE:android.view.View.VISIBLE);
        android.location.LocationManager location=getSystemService(android.location.LocationManager.class);
        if(location==null || !location.isLocationEnabled()){
            networks.addView(left("Для поиска сетей Android нужна геопозиция.",21,NyanHome.DIM),-1,home.px(94));
            networks.addView(Glass.button(home,"Ввести имя сети",false,()->credentials("")),-1,home.px(68));
        }else{
            picker=new WifiNetworkPicker(this,wifi,null);
            picker.attach(networks,profile==null?null:profile[0],this::credentials);
        }
    }

    private void credentials(String ssid){
        if(!active || loading || dialog!=null)return;
        timer.removeCallbacksAndMessages(null);
        probeGeneration++;
        checkedNetwork=null;
        probing=false;
        form(ssid);
    }

    private void reconnect(){
        if(!active || loading || dialog!=null || profile==null)return;
        setupTicks=0;
        if(wifi==null || !wifi.isWifiEnabled()){begin();return;}
        try{
            if(PhoneNetwork.internetNetwork(this,profile[0])!=null)wifi.reassociate();
            retry();
        }catch(SecurityException denied){status("Android запретил подключение к Wi-Fi.");}
    }

    private void status(String text){if(internet)internetStatus.setText(text);else home.status(text);}
    private void primary(String text,Runnable action){
        if(!internet){home.primary(text,action);return;}
        internetAction.setText(text);
        internetAction.setEnabled(action!=null);
        internetAction.setAlpha(action==null?.5f:1f);
        internetAction.setOnClickListener(action==null?null:v->action.run());
    }

    private void probe(Network network) {
        if(probing || !active)return;
        probing=true;
        int generation=++probeGeneration;
        status("Wi-Fi подключён · Проверяем HTTPS и GitHub…");
        primary("Проверяем…",null);
        new Thread(()->{
            InternetProbe.Result result=InternetProbe.check(network);
            runOnUiThread(()->{
                if(generation!=probeGeneration || !active || isDestroyed() || isFinishing())return;
                probing=false;
                primary("Переподключиться",this::reconnect);
                try {
                    if(profile!=null && network.equals(PhoneNetwork.internetNetwork(this,profile[0]))) {
                        status(result.github()?"Интернет подключён":result.message());
                        signal.connected(result.internet());
                        return;
                    }
                    status("Сеть изменилась. Проверяем подключение…");
                } catch(SecurityException denied) {
                    status("Android не разрешил проверить подключение к Wi-Fi.");
                }
                // A short outage can end before the next timer tick. Even
                // the same Network then needs a fresh probe.
                resetNetwork();
            });
        },"nyan-internet-check").start();
    }

    @Override public void onBackPressed(){
        dev.univ.nyanui.OpeningResult.report(getIntent(),false);
        if(!internet){super.onBackPressed();return;}
        startActivity(NyanHome.settingsIntent().putExtra(NyanHome.INTERNET_ONLY,true).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] results) {
        super.onRequestPermissionsResult(code,permissions,results);
        if(code==11) {
            EditText field=pendingNetworkName;
            if(results.length>0 && results[0]==PackageManager.PERMISSION_GRANTED && field!=null) {
                if(active) {
                    pendingNetworkName=null;
                    chooseNetwork(field);
                }
            } else {
                pendingNetworkName=null;
                android.widget.Toast.makeText(this,"Для списка сетей нужен доступ к геопозиции",android.widget.Toast.LENGTH_LONG).show();
            }
        } else begin();
    }

    private void chooseNetwork(EditText name) {
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            pendingNetworkName=name;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},11);
            return;
        }
        android.location.LocationManager location=getSystemService(android.location.LocationManager.class);
        boolean needsWifi=wifi==null || !wifi.isWifiEnabled();
        if(needsWifi || location==null || !location.isLocationEnabled()) {
            NyanDialog help=new NyanDialog(this,"Поиск сетей",needsWifi?
                    "Для поиска сетей включите Wi-Fi на ГУ. Если ГУ раздаёт точку, сначала выключите её.":
                    "Для сканирования Wi-Fi Android требует включённую геопозицию.");
            help.action("Закрыть",false,help::dismiss);
            if(needsWifi && wifi!=null && !CarHotspot.present())help.action("Включить Wi-Fi",true,()->{
                help.dismiss();
                try{wifi.setWifiEnabled(true);}
                catch(SecurityException denied){status("Не удалось включить Wi-Fi");}
            });
            help.show();
            return;
        }
        if(picker!=null)picker.close();
        picker=new WifiNetworkPicker(this,wifi,name);
        picker.show();
    }

    private void form(){form(profile==null?"":profile[0]);}
    private void form(String initial) {
        dialog=new NyanDialog(this,internet?"Подключение к Wi-Fi":"Точка iPhone",
            selector!=null && selector.androidPassword() && profile!=null && initial.equals(profile[0])?
            "Для этой сети действует пароль Android. Выберите другую сеть или измените пароль через диагностику.":
            internet?"Введите пароль точки доступа. Purragan запомнит сеть.":"Выберите сеть iPhone из списка или введите имя и пароль.");
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        EditText name=CarHotspot.field(this,"Имя iPhone",false);
        name.setText(initial);
        EditText pass=CarHotspot.field(this,"Пароль точки доступа",true);
        dialog.field(name);
        if(!internet && profile!=null)pass.setHint("Оставьте пустым, чтобы сохранить пароль");
        dialog.field(pass);
        dialog.setOnCancelListener(d->{
            joinOnce=false;
            dialog=null;
            if(!internet && (edit || profile==null))finish();
            else if(profile!=null)retry();
        });
        dialog.setOnDismissListener(d->pass.getText().clear());
        dialog.action("Отмена",false,dialog::cancel);
        if(!internet)dialog.action("Выбрать сеть",false,()->chooseNetwork(name));
        if(edit && profile!=null) dialog.action("Забыть",false,()->store(null));
        dialog.action(internet?"Подключиться":"Сохранить",true,()->{
            String ssid=name.getText().toString();
            String key=pass.getText().toString();
            if(!internet && key.isEmpty() && profile!=null && ssid.equals(profile[0]))key=profile[1];
            if(ssid.isEmpty() || ssid.getBytes(StandardCharsets.UTF_8).length>32) {
                name.setError("Проверьте имя сети");
            } else if(key.length()<8 || key.length()>63) {
                pass.setError("Нужно от 8 до 63 символов");
            } else store(new String[]{ssid,key});
        });
        dialog.show();

    }

    private void store(String[] pair) {
        if(loading) return;
        loading=true;
        dialog.dismiss();
        dialog=null;
        status("Сохраняем настройки…");
        CarNetwork store=internet?CarNetwork.INTERNET:CarNetwork.PHONE;
        boolean unchanged=pair!=null && source==store && java.util.Arrays.equals(profile,pair);
        new Thread(()->{
            boolean ok=unchanged || (pair==null ? store.forget(this) : store.save(this,pair[0],pair[1]));
            if(ok && !unchanged && pair!=null)PhoneWifi.changed(getSharedPreferences("phone_wifi",MODE_PRIVATE),pair[0]);
            runOnUiThread(()->{
                loading=false;
                if(isDestroyed() || isFinishing()) return;
                if(!ok) {
                    status("Не удалось сохранить профиль в защищённом хранилище");
                    primary("Повторить",this::form);
                } else if(edit) finish();
                else if(active) {
                    source=store;
                    profile=pair;
                    if(internet)displayNetworks();
                    else joinOnce=active;
                    if(active)retry();
                }
            });
        },"nyan-save").start();
    }

    private void retry() {
        timer.removeCallbacksAndMessages(null);
        if(profile==null){form();return;}
        if(wifi==null){
            joinOnce=false;
            status("Служба Wi-Fi недоступна");
            primary("Повторить",this::restartWifi);
            return;
        }
        probeGeneration++;probing=false;checkedNetwork=null;
        selector=new PhoneWifi(wifi,getSharedPreferences("phone_wifi",MODE_PRIVATE),source==CarNetwork.INTERNET);
        tick=0;
        nextRequest=0;
        check();
    }

    private void restartWifi(){
        setupTicks=0;
        begin();
    }

    private void choosePhone(){
        credentials(profile==null?"":profile[0]);
    }

    private void androidPassword() {
        status("Пароль этой сети хранится в Android. Проверьте режим модема или выберите другую сеть.");
        if(internet)primary("Переподключиться",this::reconnect);
        else primary("Выбрать сеть",this::choosePhone);
    }

    private void resetNetwork() {
        signal.connected(false);
        checkedNetwork=null;
        probeGeneration++;
        probing=false;
        tick=0;
        nextRequest=0;
    }

    private void check() {
        if(!active || isFinishing()) return;
        try {
            if(internet) {
                Network network=PhoneNetwork.internetNetwork(this,profile[0]);
                if(network!=null) {
                    if(!network.equals(checkedNetwork)) {
                        probeGeneration++;probing=false;
                        checkedNetwork=network;
                        probe(network);
                    }
                    timer.postDelayed(this::check,3000);
                    return;
                }
                if(checkedNetwork!=null)resetNetwork();
            }
            if(!internet && PhoneNetwork.ready(this,profile[0])) {
                startActivity(dev.univ.nyanui.OpeningResult.forward(getIntent(),new Intent(this,LiviActivity.class))
                    .putExtra("iphone_hotspot_test",true)
                    .putExtra("auto_wifi",auto)
                    .putExtra("system_tether",false)
                    .putExtra("dock",getIntent().getIntExtra("dock",0))
                    .putExtra("fps",getIntent().getIntExtra("fps",0))
                    .putExtra("skip_race_tone",getIntent().getBooleanExtra("skip_race_tone",false))
                    .putExtra("bt_on_open",getIntent().getBooleanExtra("bt_on_open",false))
                    .putExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,getIntent().getBooleanExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,false))
                    .putExtra("audio_route",getIntent().getStringExtra("audio_route")));
                receiverStarted=true;
                finish();
                return;
            }
            if(tick>=45) {
                joinOnce=false;
                if(selector.androidPassword()){androidPassword();return;}
                status("Нет подключения. Откройте «Режим модема» на iPhone и проверьте пароль.");
                if(internet)primary("Переподключиться",this::reconnect);
                else primary("Сеть и пароль",this::choosePhone);
                return;
            }
            if(internet)primary("Переподключиться",this::reconnect);
            else primary("Сеть и пароль",this::choosePhone);
            if(CarHotspot.present()) status("Выключите точку доступа ГУ");
            else if(!auto && !joinOnce) {
                status("Выберите точку iPhone на 5 ГГц");
                primary("Подключиться",()->{joinOnce=true;restartWifi();});
            }
            else if(!wifi.isWifiEnabled()) {
                status("Включаем Wi-Fi…");
                if(tick%8==0) wifi.setWifiEnabled(true);
            } else {
                WifiInfo current=wifi.getConnectionInfo();
                if(current!=null && PhoneWifi.quoted(profile[0]).equals(current.getSSID())
                        && PhoneWifi.protectedNetwork(wifi,current.getNetworkId(),profile[0])) {
                    status(!internet && current.getFrequency()>0 && current.getFrequency()<5000?
                        "Сеть 2,4 ГГц. Выключите «Максимальную совместимость» на iPhone":
                        "Получаем адрес в сети iPhone…");
                } else if(tick>=nextRequest) {
                    nextRequest=tick+10;
                    boolean selected=selector.select(profile[0],profile[1]);
                    if(selector.androidPassword()) {
                        androidPassword();
                        if(!selected)return;
                    } else status(selected?"Подключаемся к iPhone…":"Проверьте имя сети и пароль iPhone");
                } else if(selector.androidPassword())androidPassword();
            }
            tick++;
            timer.postDelayed(this::check,1000);
        } catch(SecurityException denied) {
            if(internet)resetNetwork();
            joinOnce=false;
            status("Android не разрешил подключение. Проверьте доступ к Wi-Fi");
            primary("Повторить",this::restartWifi);
        }
    }

}
