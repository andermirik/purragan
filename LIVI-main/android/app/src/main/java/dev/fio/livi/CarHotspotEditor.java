// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import dev.univ.nyanui.NyanDialog;
import java.util.concurrent.CompletableFuture;

// Android edits the system AP. The receiver can use its SSID for Bluetooth.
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
        refresh(state!=null && state.getBoolean("returned"));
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
