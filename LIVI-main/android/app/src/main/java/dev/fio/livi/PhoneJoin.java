// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.wifi.*;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;
import android.net.Network;
import dev.univ.nyanui.NyanDialog;
import dev.univ.nyanui.NyanHome;
import java.nio.charset.StandardCharsets;


public final class PhoneJoin extends Activity {
    private final Handler timer=new Handler();
    private NyanHome home;
    private WifiManager wifi;
    private NyanDialog dialog;
    private boolean active, loading, asked;
    private String[] profile;
    private int tick;
    private int setupTicks;
    private long nextRequest;
    private boolean edit, auto;
    private PhoneWifi selector;
    private boolean internet,probing;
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

    @Override protected void onResume() {
        super.onResume();
        dev.univ.nyanui.NyanHome.foreground(this,true);
        active=true;
        if(pendingNetworkName!=null && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED) {
            EditText field=pendingNetworkName;
            pendingNetworkName=null;
            chooseNetwork(field);
        } else begin();
    }

    @Override protected void onPause() {
        active=false;
        probeGeneration++;
        probing=false;
        checkedNetwork=null;
        if(picker!=null) picker.close();
        timer.removeCallbacksAndMessages(null);
        dev.univ.nyanui.NyanHome.foreground(this,false);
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
        if(!edit && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            if(!asked) {
                asked=true;
                requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},10);
            } else {
                status("Разрешите доступ к геопозиции для определения сети Wi-Fi");
                primary("Разрешения",()->startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+getPackageName()))));
            }
            return;
        }
        if(!edit && auto && (CarHotspot.present() || wifi==null || !wifi.isWifiEnabled())) {
            if(setupTicks++>=20) {
                status("Wi-Fi не включился. Проверьте точку ГУ и настройки Wi-Fi");
                primary("Открыть Wi-Fi",()->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
                return;
            }
            if(CarHotspot.present()) status("Ждём отключения точки ГУ…");
            else if(wifi!=null) {
                status("Включаем Wi-Fi для подключения к iPhone…");
                try {wifi.setWifiEnabled(true);}
                catch(SecurityException denied) {
                    status("Android запретил включение Wi-Fi");
                    primary("Открыть Wi-Fi",()->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
                    return;
                }
            }
            timer.postDelayed(this::begin,1000);
            return;
        }
        loading=true;
        new Thread(()->{
            String[] saved=CarNetwork.PHONE.read(getApplicationContext());
            runOnUiThread(()->{
                loading=false;
                if(!active || isDestroyed() || isFinishing()) return;
                profile=saved;
                if(edit || saved==null || internet && PhoneNetwork.internetNetwork(this,saved[0])==null) form();
                else retry();
            });
        },"nyan-read").start();
    }

    private void internetLayout() {
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(home.px(56),home.px(36),home.px(56),home.px(28));
        home.addView(content,new android.widget.FrameLayout.LayoutParams(-1,-1));
        TextView title=home.label("Интернет через iPhone",38,NyanHome.WHITE);
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        content.addView(title,new LinearLayout.LayoutParams(-1,home.px(72)));
        TextView description=home.label("CarPlay приостановлен. Можно пользоваться интернетом и проверять GitHub.",23,NyanHome.DIM);
        description.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        content.addView(description,new LinearLayout.LayoutParams(-1,home.px(76)));
        internetStatus=home.label("",27,NyanHome.WHITE);
        internetStatus.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        content.addView(internetStatus,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout actions=new LinearLayout(this);
        internetAction=home.button("Подключиться",true,this::begin);
        actions.addView(internetAction,new LinearLayout.LayoutParams(0,home.px(76),1));
        TextView choose=home.button("Другая сеть",false,()->{timer.removeCallbacksAndMessages(null);probeGeneration++;checkedNetwork=null;probing=false;form();});
        LinearLayout.LayoutParams other=new LinearLayout.LayoutParams(0,home.px(76),1);other.leftMargin=home.px(20);
        actions.addView(choose,other);
        LinearLayout.LayoutParams release=new LinearLayout.LayoutParams(0,home.px(76),1);release.leftMargin=home.px(20);
        actions.addView(home.button("Релизы GitHub",false,()->{
            try {startActivity(new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.UpdateActivity"));}
            catch(RuntimeException missing){status("Откройте раздел «Обновления» в Purragan");}
        }),release);
        content.addView(actions);
        TextView back=home.button("Вернуться в CarPlay",false,()->{
            active=false;probeGeneration++;timer.removeCallbacksAndMessages(null);
            try {
                startForegroundService(new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.LocalWifiService")
                        .putExtra(NyanHome.INTERNET_ACTION,"exit").putExtra(NyanHome.INTERNET_RETURN,true));
                finish();
            } catch(RuntimeException denied){active=true;status("Не удалось вернуть CarPlay. Повторите ещё раз.");}
        });
        LinearLayout.LayoutParams bottom=new LinearLayout.LayoutParams(-1,home.px(72));bottom.topMargin=home.px(22);
        content.addView(back,bottom);
    }

    private void status(String text){if(internet)internetStatus.setText(text);else home.status(text);}
    private void primary(String text,Runnable action){
        if(internet){internetAction.setText(text);internetAction.setOnClickListener(v->action.run());}
        else home.primary(text,action);
    }

    private void probe(Network network) {
        if(probing || !active)return;
        probing=true;
        int generation=++probeGeneration;
        status("Wi-Fi подключён · Проверяем HTTPS и GitHub…");
        primary("Проверяем…",()->{});
        new Thread(()->{
            InternetProbe.Result result=InternetProbe.check(network);
            runOnUiThread(()->{
                if(generation!=probeGeneration || !active || isDestroyed() || isFinishing())return;
                probing=false;
                if(profile==null || !network.equals(PhoneNetwork.internetNetwork(this,profile[0])))return;
                status(result.message()+"\nСеть: "+profile[0]);
                primary("Проверить ещё раз",()->probe(network));
            });
        },"nyan-internet-check").start();
    }

    @Override public void onBackPressed(){
        if(!internet){super.onBackPressed();return;}
        startActivity(NyanHome.settingsIntent().putExtra("updates",true));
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
        if(wifi==null || !wifi.isWifiEnabled() || location==null || !location.isLocationEnabled()) {
            new android.app.AlertDialog.Builder(this).setTitle("Поиск сетей")
                .setMessage(wifi==null || !wifi.isWifiEnabled()?
                    "Для поиска сетей включите Wi-Fi на ГУ. Если ГУ раздаёт точку, сначала выключите её.":
                    "Для сканирования Wi-Fi Android требует включённую геопозицию.")
                .setPositiveButton("Настройки",(d,w)->startActivity(new Intent(wifi==null || !wifi.isWifiEnabled()?
                    Settings.ACTION_WIFI_SETTINGS:Settings.ACTION_LOCATION_SOURCE_SETTINGS)))
                .setNegativeButton("Закрыть",null).show();
            return;
        }
        if(picker!=null)picker.close();
        picker=new WifiNetworkPicker(this,wifi,name);
        picker.show();
    }

    private void form() {
        dialog=new NyanDialog(this,internet?"Подключить интернет":"Точка iPhone",
            "Выберите сеть iPhone из списка или введите имя, затем пароль режима модема. Purragan сохранит их на ГУ.");
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        EditText name=CarHotspot.field(this,"Имя iPhone",false);
        if(profile!=null) name.setText(profile[0]);
        EditText pass=CarHotspot.field(this,"Пароль точки доступа",true);
        dialog.field(name);
        if(profile!=null){pass.setText(profile[1]);pass.setHint("Сохранённый пароль iPhone");}
        dialog.field(pass);
        dialog.setOnCancelListener(d->{if(internet)onBackPressed();else finish();});
        dialog.setOnDismissListener(d->pass.getText().clear());
        dialog.action("Отмена",false,dialog::cancel);
        dialog.action("Выбрать сеть",false,()->chooseNetwork(name));
        if(edit && profile!=null) dialog.action("Забыть",false,()->store(null));
        dialog.action("Сохранить",true,()->{
            String ssid=name.getText().toString();
            String key=pass.getText().toString();
            if(key.isEmpty() && profile!=null && ssid.equals(profile[0]))key=profile[1];
            if(ssid.isEmpty() || ssid.getBytes(StandardCharsets.UTF_8).length>32) {
                name.setError("Проверьте имя сети");
            } else if(key.length()<8 || key.length()>63) {
                pass.setError("Нужно от 8 до 63 символов");
            } else store(new String[]{ssid,key});
        });
        dialog.show();
        if(internet)chooseNetwork(name);
    }

    private void store(String[] pair) {
        if(loading) return;
        loading=true;
        dialog.dismiss();
        dialog=null;
        status("Сохраняем настройки…");
        new Thread(()->{
            boolean ok=pair==null ? CarNetwork.PHONE.forget(this) : CarNetwork.PHONE.save(this,pair[0],pair[1]);
            if(ok) getSharedPreferences("phone_wifi",MODE_PRIVATE).edit().putBoolean("changed",true).apply();
            runOnUiThread(()->{
                loading=false;
                if(isDestroyed() || isFinishing()) return;
                if(!ok) {
                    status("Не удалось сохранить профиль в защищённом хранилище");
                    primary("Повторить",this::form);
                } else if(edit) finish();
                else if(active) {
                    profile=pair;
                    retry();
                }
            });
        },"nyan-save").start();
    }

    private void retry() {
        timer.removeCallbacksAndMessages(null);
        if(profile==null){form();return;}
        probeGeneration++;probing=false;checkedNetwork=null;
        selector=new PhoneWifi(wifi,getSharedPreferences("phone_wifi",MODE_PRIVATE));
        tick=0;
        nextRequest=0;
        check();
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
                if(checkedNetwork!=null){checkedNetwork=null;probeGeneration++;probing=false;tick=0;nextRequest=0;}
            }
            if(!internet && PhoneNetwork.ready(this,profile[0])) {
                startActivity(new Intent(this,LiviActivity.class)
                    .putExtra("iphone_hotspot_test",true)
                    .putExtra("auto_wifi",auto)
                    .putExtra("system_tether",false)
                    .putExtra("dock",getIntent().getIntExtra("dock",0))
                    .putExtra("fps",getIntent().getIntExtra("fps",0))
                    .putExtra("skip_race_tone",getIntent().getBooleanExtra("skip_race_tone",false))
                    .putExtra("bt_on_open",getIntent().getBooleanExtra("bt_on_open",false))
                    .putExtra("audio_route",getIntent().getStringExtra("audio_route")));
                finish();
                return;
            }
            if(tick>=45) {
                if(auto && !edit && !internet) {
                    try {
                        startActivity(NyanHome.settingsIntent().putExtra("connection_failure","phone"));
                        finish();
                        return;
                    } catch(android.content.ActivityNotFoundException | SecurityException unavailable) {
                        android.util.Log.w("Purragan","Network settings unavailable");
                    }
                }
                status(internet?"Не удалось подключиться. Откройте режим модема на iPhone и проверьте пароль.":"Нет сети 5 ГГц. Проверьте режим модема и пароль в настройках Wi-Fi");
                primary("Повторить",this::retry);
                return;
            }
            primary("Открыть Wi-Fi",()->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
            if(CarHotspot.present()) status("Выключите точку доступа ГУ");
            else if(!auto) status(internet?"Подключите ГУ к точке iPhone":"Подключите ГУ к точке iPhone на 5 ГГц");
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
                    status(selector.select(profile[0],profile[1])?"Подключаемся к iPhone…":"Выберите точку iPhone в настройках Wi-Fi");
                }
            }
            tick++;
            timer.postDelayed(this::check,1000);
        } catch(SecurityException denied) {
            status("Android не разрешил подключение. Проверьте доступ к Wi-Fi");
            primary("Открыть Wi-Fi",()->startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        }
    }

}
