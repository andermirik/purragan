package dev.univ.nyanplay;

import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

final class BluetoothEqEditor extends EqPage {
    private final ProEq.Profile[] presets=ProEq.Profile.values();
    private ProEq draft,saved,manual;
    private String last,lastDsp,lastRace;
    private boolean lastBluetooth,lastOn;

    BluetoothEqEditor(PlaySettings host,NyanHome screen){
        super(host,screen);
        String[] names=new String[presets.length+1];
        for(int i=0;i<presets.length;i++)names[i]=presets[i].label;
        names[presets.length]="Свой";
        editor(true,names,i->{
            if(i<presets.length)show(presets[i].eq);
            else show(manual!=null?manual:new ProEq(mode(),draft.steps()));
        },(band,n)->{
            int[] steps=draft.steps();
            if(n!=steps[band]){steps[band]=n;show(new ProEq(mode(),steps));}
        },()->{
            BluetoothEqService.apply(host,draft);
            saved=draft;
            render();
        },()->{
            BluetoothEqService.disable(host);
            host.showStockEq();
            render();
        },this::reset);
        modeSelector(choice->{
            if(draft.mode!=choice)show(new ProEq(choice,draft.steps()));
        });
        reload.setContentDescription("Отменить правки");
        saved=BluetoothEqService.saved(host);
        reset();
    }

    private ProEq.Mode mode(){return draft.mode==null?ProEq.Mode.STEREO:draft.mode;}

    private void reset(){
        manual=BluetoothEqService.custom(host);
        show(saved!=null?saved:ProEq.Profile.PURR.eq);
    }

    private void show(ProEq value){
        draft=value;
        ProEq.Profile preset=value.preset();
        if(preset==null)manual=value.mode==null?new ProEq(ProEq.Mode.STEREO,value.steps()):value;
        curve.levels(value.steps(),true);
        for(int i=0;i<presets.length;i++)select(i,preset==presets[i],true);
        select(presets.length,preset==null,true);
        selectMode(value.mode);
        render();
    }

    private void render(){
        lastOn=BluetoothEqService.enabled(host);
        boolean changed=!draft.sameChoice(saved);
        boolean confirmed=BluetoothEqService.confirmed(host);
        last=BluetoothEqService.label(host);
        lastBluetooth=BluetoothEqService.bluetooth(host);
        lastDsp=ProfileDsp.label();
        lastRace=BluetoothEqService.override();
        active.setText(lastOn?last:"Сейчас · штатный эквалайзер");
        boolean ready=confirmed && ((lastRace.isEmpty() && draft.mode==null) || ProfileDsp.confirmed());
        active.setTextColor(ready && !changed?MINT:WHITE);
        String hint;
        if(!lastBluetooth)hint=lastDsp.isEmpty()?"Профиль для музыки по Bluetooth":lastDsp;
        else if(!lastRace.isEmpty())hint="Super Race · "+lastRace+"   /   "+(!ProfileDsp.confirmed()?lastDsp:
                changed?"Основной профиль не сохранён":"После выхода · "+saved.name());
        else if(changed && lastOn)hint=draft.name()+"  ·  Изменения не применены";
        else if(!lastOn)hint=lastDsp.isEmpty()?"Нажми «Включить», чтобы услышать профиль":lastDsp;
        else if(draft.mode==null)hint="Выбери режим салона для управления DSP";
        else hint=draft.name()+"  ·  "+(lastDsp.isEmpty()?"DSP не проверен":lastDsp);
        status.setText(hint);
        undo.setVisibility(lastOn?android.view.View.VISIBLE:android.view.View.GONE);
        enable(reload,!draft.sameChoice(saved!=null?saved:ProEq.Profile.PURR.eq));
        apply.setText(!lastBluetooth?"Сохранить":!lastOn?"Включить":changed?"Применить":ready?"Применить снова":"Повторить");
        enable(apply,lastBluetooth || changed || !lastOn);
    }

    void refresh(){
        if(lastOn!=BluetoothEqService.enabled(host) || lastBluetooth!=BluetoothEqService.bluetooth(host)
                || !BluetoothEqService.override().equals(lastRace)
                || !BluetoothEqService.label(host).equals(last) || !ProfileDsp.label().equals(lastDsp))render();
    }
}
