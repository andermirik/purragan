package dev.univ.nyanplay;

import java.util.Arrays;

/** Octave centres on the graph. Android's EqBand expects upper edges, not centres. */
final class ProEq {
    static final int COUNT=10, LIMIT=24; // half dB
    static final String[] LABELS={"31","63","125","250","500","1к","2к","4к","8к","16к"};
    static final int[] UPPER_HZ={44,89,177,354,707,1414,2828,5657,11314,24000};
    static final int FRAME_MS=32;

    enum Profile {
        PURR("Purragan",0,4,2,-2,-1,0,1,1,2,0),
        FLAT("Ровно",0,0,0,0,0,0,0,0,0,0),
        WARM("Тепло",0,3,3,0,0,0,0,-1,-2,-2),
        VOICE("Вокал",-4,-2,-1,-2,0,2,3,1,0,0);
        final String label;
        final ProEq eq;
        Profile(String label,int... halfDb){this.label=label;eq=new ProEq(halfDb);}
    }

    private final int[] steps;
    ProEq(int... steps){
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
        for(Profile profile:Profile.values())if(same(profile.eq))return profile.label;
        return "Свой";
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
