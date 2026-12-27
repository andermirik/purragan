package dev.univ.nyanplay;

import java.util.Arrays;

/** Octave centres on the graph. Android's EqBand expects upper edges, not centres. */
final class ProEq {
    static final int COUNT=10, LIMIT=24; // half dB
    // Listening cues for the whole mix. A band cannot isolate an instrument.
    enum Band {
        DEPTH("Глубина","31,5 Гц","глубже бас","меньше рокота"),
        KICK("Удар","63 Гц","сильнее удар барабана","мягче удар"),
        BASS("Бас","125 Гц","плотнее бас","меньше гула"),
        WARMTH("Тепло","250 Гц","теплее звук","меньше гулкости"),
        TONE("Тембр","500 Гц","насыщеннее голос","меньше гнусавости"),
        VOICE("Голос","1 кГц","голос ближе","голос мягче"),
        WORDS("Слова","2 кГц","разборчивее слова","мягче согласные"),
        DETAIL("Детали","4 кГц","чётче струны и удары","меньше резкости"),
        RING("Звон","8 кГц","ярче тарелки","меньше свиста на «с»"),
        AIR("Воздух","16 кГц","больше воздуха","меньше шороха");

        final String name,frequency,hint;
        Band(String name,String frequency,String more,String less){
            this.name=name;
            this.frequency=frequency;
            hint="↑ "+more+"      ↓ "+less;
        }
    }
    static final int[] UPPER_HZ={44,89,177,354,707,1414,2828,5657,11314,24000};
    static final int FRAME_MS=32;

    enum Mode {
        STEREO(2,"Стерео"), SURROUND(3,"Окружающий"), SURGE(4,"Резонанс");
        final int code;
        final String label;
        Mode(int code,String label){this.code=code;this.label=label;}
    }
    enum Profile {
        PURR("На каждый день",Mode.STEREO,0,5,2,-3,-1,0,2,1,1,1),
        GALLOP("Драйв",Mode.SURGE,0,2,1,-2,0,0,1,0,0,0),
        CONCERT("Концерт",Mode.SURROUND,0,2,1,-1,0,0,1,1,0,1),
        EVENING("Вечер",Mode.STEREO,0,3,2,0,0,0,0,-1,-2,-2);
        final String label;
        final ProEq eq;
        Profile(String label,Mode mode,int... halfDb){this.label=label;eq=new ProEq(mode,halfDb);}
    }

    static ProEq race(String choice,ProEq custom){
        if("CUSTOM".equals(choice))return custom;
        for(Profile profile:Profile.values())if(profile.name().equals(choice))return profile.eq;
        return null;
    }

    // Only the canonical objects are presets. A hand edited curve can have the same values.
    final Mode mode;
    Profile preset(){
        for(Profile profile:Profile.values())if(this==profile.eq)return profile;
        return null;
    }
    String key(){
        Profile preset=preset();
        return preset==null?mode.name():preset.name();
    }
    static ProEq restore(String key,String encoded){
        ProEq curve=decode(encoded);
        if(curve==null)return null;
        if(key==null)return curve; // Previous releases only managed Bluetooth.
        for(Profile preset:Profile.values())
            if(preset.name().equals(key))return curve.same(preset.eq)?preset.eq:new ProEq(preset.eq.mode,curve.steps);
        for(Mode mode:Mode.values())if(mode.name().equals(key))return new ProEq(mode,curve.steps);
        return null;
    }
    boolean sameChoice(ProEq other){
        return same(other) && mode==other.mode && preset()==other.preset();
    }
    private final int[] steps;
    ProEq(int... steps){this(null,steps);}
    ProEq(Mode mode,int... steps){
        this.mode=mode;
        if(steps.length!=COUNT)throw new IllegalArgumentException();
        this.steps=steps.clone();
        for(int s:steps)if(s < -LIMIT || s>LIMIT)throw new IllegalArgumentException();
    }

    int[] steps(){return steps.clone();}
    float gain(int i){return steps[i]*.5f;}
    float input(){
        int max=0;
        for(int step:steps)max=Math.max(max,step);
        return -1-max*.5f;
    }
    boolean same(ProEq other){return other!=null && Arrays.equals(steps,other.steps);}
    String name(){
        Profile profile=preset();
        return profile==null?"Свой":profile.label;
    }
    static String db(float gain){
        return (gain>0?"+":"")+(gain==(int)gain?Integer.toString((int)gain):Float.toString(gain).replace('.',','));
    }
    String encode(){
        StringBuilder text=new StringBuilder();
        for(int step:steps){
            if(text.length()>0)text.append(',');
            text.append(step);
        }
        return text.toString();
    }
    static ProEq decode(String text){
        if(text==null)return null;
        String[] parts=text.split(",",-1);
        if(parts.length!=COUNT)return null;
        try{
            int[] values=new int[COUNT];
            for(int i=0;i<COUNT;i++)values[i]=Integer.parseInt(parts[i]);
            return new ProEq(values);
        }catch(IllegalArgumentException invalid){return null;}
    }

    interface Writer {
        void input(float value);
        void band(int i,float value);
    }
    void update(ProEq previous,Writer out){
        // Lower the input before adding boost. Raise it only after removing boost.
        if(input()<previous.input())out.input(input());
        for(int i=0;i<COUNT;i++)if(steps[i]!=previous.steps[i])out.band(i,gain(i));
        if(input()>previous.input())out.input(input());
    }
}
