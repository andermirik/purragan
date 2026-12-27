// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.app.Activity;
import dev.univ.nyanui.NyanDialog;
import android.os.Bundle;
import android.widget.Toast;

// Android's "Manage space" entry opens this screen without a second launcher icon.
public final class CarNetworkSettings extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        NyanDialog prompt=new NyanDialog(this,"Забыть сеть автомобиля?",
            "При следующем подключении понадобится пароль Wi-Fi. Сопряжение iPhone и настройки звука сохранятся.");
        prompt.setOnCancelListener(d->finish());
        prompt.action("Настройки", true, () -> {
            try {
                startActivity(new android.content.Intent().setClassName(
                        "dev.univ.nyanplay", "dev.univ.nyanplay.PlaySettings"));
                finish();
            } catch (android.content.ActivityNotFoundException unavailable) {
                Toast.makeText(this, "Настройки Purragan недоступны", Toast.LENGTH_SHORT).show();
            }
        });
        prompt.action("Отмена", false, prompt::cancel);
        prompt.action("Забыть сеть",false,()->{
                prompt.dismiss();
                new Thread(() -> {
                    boolean done = CarNetwork.CAR.forget(getApplicationContext());
                    if (done) CarHotspot.forgetSession();
                    runOnUiThread(() -> {
                        Toast.makeText(getApplicationContext(), done ? "Сеть удалена" : "Не удалось удалить сеть", Toast.LENGTH_LONG).show();
                        finish();
                    });
                }).start();
        });
        prompt.show();
    }
}
