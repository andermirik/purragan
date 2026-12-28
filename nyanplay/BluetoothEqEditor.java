package dev.univ.nyanplay;

import dev.univ.nyanui.NyanHome;

final class BluetoothEqEditor extends EqPage {
    private final ProEq.Profile[] presets=ProEq.Profile.values();
    private ProEq selected,previous,previousCustom;
    private String last,lastRace;
    private boolean lastBluetooth,lastOn,lastPlaying,lastDeferred;
    private Runnable action;
    void action(Runnable next){action=next;}
    private String spectrumHint="";
    private boolean lastSignal;
    void spectrumHint(String hint){
        if(spectrumHint.equals(hint) && lastSignal==curve.hasSpectrum())return;
        spectrumHint=hint;
        render();
    }

    BluetoothEqEditor(PlaySettings host,NyanHome screen){
        super(host,screen);
        String[] names=new String[presets.length+1];
        for(int i=0;i<presets.length;i++)names[i]=presets[i].label;
        names[presets.length]="Свой";
        editor(true,names,i->{
            if(i<presets.length)choose(presets[i].eq);
            else choose(BluetoothEqService.custom(host));
        },(band,n)->{
            int[] steps=selected.steps();
            steps[band]=n;
            choose(new ProEq(selected.mode==null?ProEq.Mode.STEREO:selected.mode,steps));
        },()->choose(previous,previousCustom),()->{if(action!=null)action.run();});
        curve.onCompare=this::render;
        selected=BluetoothEqService.saved(host);
        if(selected==null)selected=ProEq.Profile.PURR.eq;
        show();
    }

    void turnOn(){
        BluetoothEqService.apply(host,selected);
        show();
    }

    private void choose(ProEq next){choose(next,null);}
    private void choose(ProEq next,ProEq restoreCustom){
        if(next==null || selected.sameChoice(next))return;
        previous=selected;
        previousCustom=next.preset()==null?BluetoothEqService.custom(host):null;
        selected=next;
        BluetoothEqService.apply(host,next,restoreCustom);
        show();
    }

    private void show(){
        curve.levels(selected.steps(),true);
        for(int i=0;i<presets.length;i++)select(i,selected.preset()==presets[i],true);
        boolean custom=BluetoothEqService.custom(host)!=null;
        select(presets.length,selected.preset()==null,custom);
        host.allowRaceCustom(custom);
        enable(undo,previous!=null);
        render();
    }

    private void render(){
        lastOn=BluetoothEqService.enabled(host);
        last=BluetoothEqService.label(host);
        lastBluetooth=BluetoothEqService.bluetooth(host);
        lastRace=BluetoothEqService.override();
        lastPlaying=BluetoothEqService.confirmed(host);
        lastDeferred=BluetoothEqService.delayedByRace();
        boolean race=!lastRace.isEmpty();
        boolean different=race && !lastRace.equals(selected.name());
        curve.context(lastDeferred,different && !lastDeferred,selected.highBoost());
        String current="10 полос включены  ·  "+selected.name();
        if(different)current="Сейчас · "+lastRace+"    После Super Race · "+selected.name();
        else if(race)current="Super Race  ·  "+lastRace;
        active.setText(!lastBluetooth?"10 полос сохранены для Bluetooth":lastPlaying?current:last);
        String hint=lastPlaying?"Музыка по Bluetooth":"Выбран профиль «"+selected.name()+"»";
        if(lastPlaying && !spectrumHint.isEmpty())hint=spectrumHint;
        lastSignal=curve.hasSpectrum();
        boolean live=lastPlaying && lastSignal && spectrumHint.isEmpty();
        legend(live,curve.comparing(),race);
        if(!lastBluetooth)hint="Для CarPlay по Wi-Fi доступны 3 полосы";
        status.setText(hint);
    }

    void refresh(){
        if(lastOn!=BluetoothEqService.enabled(host) || lastBluetooth!=BluetoothEqService.bluetooth(host)
                || lastPlaying!=BluetoothEqService.confirmed(host) || lastDeferred!=BluetoothEqService.delayedByRace()
                || !BluetoothEqService.override().equals(lastRace) || !BluetoothEqService.label(host).equals(last))render();
    }
}
