package dev.univ.nyanplay;

import android.os.Handler;
import android.os.Looper;
import static dev.univ.nyanui.NyanHome.*;

public final class BluetoothEqActivity extends EqPage {
    private final ProEq.Profile[] presets=ProEq.Profile.values();
    private final Handler ui=new Handler(Looper.getMainLooper());
    private ProEq draft;
    private ProEq saved;
    private String last;

    @Override protected String title(){return "Bluetooth EQ";}

    @Override protected void content(){
        String[] names=new String[presets.length];
        for(int i=0;i<names.length;i++)names[i]=presets[i].label;
        editor(true,names,i->show(presets[i].eq),(band,n)->{
            int[] steps=draft.steps();
            if(n!=steps[band]){steps[band]=n;show(new ProEq(steps));}
        },()->{
            BluetoothEqService.apply(this,draft);
            saved=draft;
            render();
        },()->{
            BluetoothEqService.disable(this);
            render();
        },()->show(saved!=null?saved:ProEq.Profile.PURR.eq));
        reload.setContentDescription("Отменить правки");
        saved=BluetoothEqService.saved(this);
        show(saved!=null?saved:ProEq.Profile.PURR.eq);
    }

    private void show(ProEq value){
        draft=value;
        curve.levels(value.steps(),true);
        for(int i=0;i<presets.length;i++)select(i,value.same(presets[i].eq),true);
        render();
    }

    private void render(){
        boolean on=BluetoothEqService.enabled(this);
        boolean changed=!draft.same(saved);
        boolean confirmed=BluetoothEqService.confirmed(this);
        last=BluetoothEqService.label(this);
        active.setText(last);
        active.setTextColor(confirmed?MINT:WHITE);
        String hint=draft.name()+"  ·  Вход "+ProEq.db(draft.input())+" дБ  ·  ";
        if(!BluetoothEqService.bluetooth(this))hint+="Выбран CarPlay по Wi-Fi";
        else if(changed && on)hint+="Есть изменения";
        else if(!on)hint+="Начните с ровного штатного EQ";
        else hint+=confirmed?"Лимитер включён":"Профиль сохранён";
        status.setText(hint);
        enable(undo,on);
        enable(reload,!draft.same(saved!=null?saved:ProEq.Profile.PURR.eq));
        boolean bt=BluetoothEqService.bluetooth(this);
        apply.setText(!bt?"Сохранить":!on?"Включить":changed?"Применить":confirmed?"Проверить":"Повторить");
        enable(apply,bt || changed || !on);
    }

    private final Runnable refresh=new Runnable(){
        public void run(){
            if(!BluetoothEqService.label(BluetoothEqActivity.this).equals(last))render();
            ui.postDelayed(this,450);
        }
    };
    @Override protected void onResume(){
        super.onResume();
        if(BluetoothEqService.enabled(this))BluetoothEqService.sync(this,true);
        render();
        ui.postDelayed(refresh,450);
    }
    @Override protected void onPause(){ui.removeCallbacks(refresh);super.onPause();}
}
