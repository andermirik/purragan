// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import dev.univ.nyanui.NyanDialog;
import java.util.concurrent.CompletableFuture;

// The receiver owns the AP profile. Credentials never cross the activity boundary.
public final class CarHotspotEditor extends Activity {
    private static final int EDIT=1;
    private boolean outside,returned;
    private CompletableFuture<String[]> manual;
    private NyanDialog choices;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        CarHotspot.editing(this,true);
        if(state!=null && state.getBoolean("outside")) {
            outside=true;
            return;
        }
        if(getIntent().getBooleanExtra("rename_car",false) && (state==null || !state.getBoolean("returned"))){
            new Thread(()->{
                String[] pair=CarHotspot.systemNetwork(this);
                runOnUiThread(()->{
                    if(!CarHotspot.currentEditor(this))return;
                    if(pair==null)systemEditor();
                    else nameDialog(pair);
                });
            },"read-car-name").start();
        }else refresh(state!=null && state.getBoolean("returned"));
    }

    private void nameDialog(String[] pair){
        choices=new NyanDialog(this,"Имя машины","Изменится имя Wi-Fi и Bluetooth. После смены имени может потребоваться переподключение.");
        android.widget.EditText field=new android.widget.EditText(this);
        field.setSingleLine(true);
        field.setText(pair[0]);
        field.selectAll();
        choices.field(field);
        choices.setOnCancelListener(d->finish());
        choices.action("Отмена",false,choices::cancel);
        choices.action("Применить",true,()->{
            String name=field.getText().toString().trim();
            if(name.isEmpty() || name.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>32){
                field.setError("Имя сети должно занимать от 1 до 32 байт");
                return;
            }
            choices.dismiss();
            new Thread(()->rename(pair,name),"apply-car-name").start();
        });
        choices.show();
    }

    private void systemEditor(){
        if(!CarHotspot.currentEditor(this))return;
        choices=new NyanDialog(this,"Имя машины","ГУ не подтвердило изменение имени. Проверьте название в настройках точки доступа Android.");
        choices.setOnCancelListener(d->finish());
        choices.action("Закрыть",false,choices::cancel);
        choices.action("Открыть Wi-Fi",true,()->{choices.dismiss();edit();});
        choices.show();
    }

    private void rename(String[] before,String name){
        String[] confirmed;
        synchronized(CarNetwork.CAR){
            if(!CarHotspot.currentEditor(this))return;
            try{
                android.net.wifi.WifiManager wifi=getSystemService(android.net.wifi.WifiManager.class);
                Class<?> manager=android.net.wifi.WifiManager.class;
                android.net.wifi.WifiConfiguration config=(android.net.wifi.WifiConfiguration)
                        manager.getMethod("getWifiApConfiguration").invoke(wifi);
                if(config==null || !before[0].equals(config.SSID) || !before[1].equals(config.preSharedKey)){
                    runOnUiThread(()->done("Параметры Wi-Fi изменились. Откройте имя машины заново."));
                    return;
                }
                if(!name.equals(config.SSID)){
                    config.SSID=name;
                    if(!CarHotspot.currentEditor(this))return;
                    manager.getMethod("setWifiApConfiguration",android.net.wifi.WifiConfiguration.class).invoke(wifi,config);
                }
                confirmed=CarHotspot.systemNetwork(this);
                if(confirmed==null || !name.equals(confirmed[0]) || !before[1].equals(confirmed[1])){
                    runOnUiThread(this::systemEditor);
                    return;
                }
            }catch(ReflectiveOperationException | RuntimeException unavailable){
                runOnUiThread(this::systemEditor);
                return;
            }
        }
        if(!CarHotspot.currentEditor(this))return;
        if(!LiviHotspot.updateCarProfile(this,confirmed) || !CarName.link(this,name,true)){
            runOnUiThread(()->done("Wi-Fi изменён, но профиль CarPlay не подтверждён. Повторите настройку."));
            return;
        }
        CarName.State result=CarName.apply(this,null);
        runOnUiThread(()->done(result==CarName.State.MATCH?"Имя машины обновлено":
                result==CarName.State.OFF?"Wi-Fi обновлён. Имя Bluetooth применится при включении.":
                "Wi-Fi обновлён. ГУ не подтвердило имя Bluetooth."));
    }

    private void edit() {
        try {
            outside=true;
            startActivityForResult(new Intent("com.android.settings.WIFI_TETHER_SETTINGS")
                    .setPackage("com.android.settings"),EDIT);
        } catch(ActivityNotFoundException | SecurityException unavailable) {
            done("Настройки точки ГУ недоступны на этой прошивке.");
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("outside",outside);
        state.putBoolean("returned",returned);
    }

    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        // Settings can return RESULT_CANCELED after saving a field.
        if(request==EDIT) {
            outside=false;
            refresh(true);
        }
    }

    private void refresh(boolean afterEdit) {
        returned=afterEdit;
        android.widget.TextView status=new android.widget.TextView(this);
        status.setText("Проверяем данные точки Wi-Fi для CarPlay…");
        status.setGravity(android.view.Gravity.CENTER);
        status.setTextSize(24);
        status.setBackgroundColor(android.graphics.Color.BLACK);
        status.setTextColor(android.graphics.Color.WHITE);
        setContentView(status);
        new Thread(()->{
            String[] pair=CarHotspot.systemNetwork(this);
            if(!CarHotspot.currentEditor(this))return;
            if(pair!=null)sync(pair,true);
            else if(!afterEdit) {
                String[] saved=CarNetwork.CAR.read(this);
                if(saved!=null)showName(saved[0],false);
                else runOnUiThread(()->{if(CarHotspot.currentEditor(this))edit();});
            } else runOnUiThread(()->{
                if(!CarHotspot.currentEditor(this))return;
                manual=new CompletableFuture<>();
                manual.thenAccept(values->{
                    if(values==null)finish();
                    else new Thread(()->sync(values,false),"car-wifi-save").start();
                });
                CarHotspot.prompt(this,manual,true);
            });
        },"car-wifi-read").start();
    }

    private void sync(String[] pair,boolean system) {
        if(!LiviHotspot.updateCarProfile(this,pair)) {
            runOnUiThread(()->done("Не удалось сохранить данные Wi-Fi для CarPlay. Откройте настройки точки ещё раз."));
            return;
        }
        showName(pair[0],system);
    }

    private void showName(String ssid,boolean system) {
        CarName.State state;
        synchronized(CarNetwork.CAR) {
            if(!CarHotspot.currentEditor(this))return;
            state=CarName.apply(this,null);
        }
        runOnUiThread(()->{
            if(!CarHotspot.currentEditor(this))return;
            returned=false;
            boolean linked=state!=CarName.State.SEPARATE;
            String detail=state==CarName.State.MATCH?"Имя Bluetooth совпадает с именем Wi-Fi.":
                    state==CarName.State.OFF?"Связь сохранена. Имя применится при следующем запуске приёмника с включённым Bluetooth.":
                    state==CarName.State.FAILED?"Связь сохранена, но ГУ не подтвердило имя Bluetooth. Проверьте Bluetooth и откройте этот экран ещё раз.":
                    "Нажмите «Связать», чтобы использовать имя сети и в Bluetooth.";
            choices=new NyanDialog(this,"Имя машины",
                    (system?"Сеть ГУ":"Сохранённая сеть ГУ")+" «"+ssid+"». "+detail
                    +"\nИмя и пароль сети меняются в настройках Wi-Fi магнитолы.");
            choices.setOnCancelListener(d->finish());
            choices.action("Закрыть",false,()->{choices.dismiss();finish();});
            choices.action(linked?"Отвязать":"Связать",!linked,()->{
                choices.dismiss();
                new Thread(()->{
                    boolean saved;
                    synchronized(CarNetwork.CAR) {
                        if(!CarHotspot.currentEditor(this))return;
                        saved=CarName.link(this,ssid,!linked);
                    }
                    if(!saved) {
                        runOnUiThread(()->done("Не удалось изменить связь имён. Проверьте сохранённую сеть ГУ."));
                    } else if(linked) {
                        runOnUiThread(()->done("При следующем запуске приёмник вернёт своё имя Bluetooth."));
                    } else showName(ssid,system);
                },"car-name").start();
            });
            choices.action("Изменить Wi-Fi",linked,()->{choices.dismiss();edit();});
            choices.show();
        });
    }

    private void done(String message) {
        if(!CarHotspot.currentEditor(this))return;
        Toast.makeText(this,message,Toast.LENGTH_LONG).show();
        finish();
    }

    @Override protected void onDestroy() {
        CarHotspot.editing(this,false);
        if(choices!=null)choices.dismiss();
        if(manual!=null)manual.complete(null);
        super.onDestroy();
    }
}
