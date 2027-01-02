package dev.univ.nyanplay;

import java.util.Arrays;

/** Input power is the Visualizer's relative scale, not a calibrated dB reading.
 * Preview ends at the EQ, before compression, limiter and the external amplifier. */
final class SpectrumPlot {
    private static final float FLOOR=-48, RANGE=54;
    private final float[] db=new float[ProEq.COUNT];
    private ProEq applied,forecast;
    private int lift,previewBand=-1,previewLevel;
    private boolean protect,override;
    boolean present,joined,signal;

    SpectrumPlot(){Arrays.fill(db,FLOOR);}

    boolean clear(){
        if(!present)return false;
        Arrays.fill(db,FLOOR);
        present=signal=false;
        return true;
    }

    boolean accept(SpectrumTap.Frame frame){
        boolean changed=!present || applied!=frame.applied || joined!=frame.joined
                || lift!=frame.lift || override!=frame.override || protect!=frame.protectedBands;
        if(changed)previewBand=-1;
        if(!present || joined!=frame.joined)Arrays.fill(db,FLOOR);
        joined=frame.joined;
        lift=frame.lift;
        applied=frame.applied;
        protect=frame.protectedBands;
        override=frame.override;
        signal=false;
        for(int i=0;i<db.length;i++){
            // 8-bit signed FFT, one fixed reference across frames. Visualizer normalises quiet input before quantisation.
            float power=frame.power[i];
            float target=power<=0?FLOOR:Math.max(FLOOR,(float)(10*Math.log10(power/16384)));
            float diff=target-db[i];
            float next=!present || Math.abs(diff)<.1f?target:db[i]+diff*(diff>0?.72f:.29f);
            if(next>FLOOR)signal=true;
            if(next!=db[i]){db[i]=next;changed=true;}
        }
        present=true;
        return changed;
    }

    private float scale(float value){return Math.max(0,Math.min(1,(value-FLOOR)/RANGE));}
    float input(int i){return scale(db[i]);}

    void prepare(int[] levels,int drag){
        if(!present)return;
        if(applied==null || drag<0 || override){
            forecast=applied;
            previewBand=-1;
        }else if(drag!=previewBand || levels[drag]!=previewLevel){
            previewBand=drag;
            previewLevel=levels[drag];
            forecast=new ProEq(levels).compensated(lift);
        }
    }
    boolean processed(){return applied!=null;}
    float marker(int i){return previewBand<0?input(i):level(i,applied);}
    float preview(int i){return level(i,forecast);}
    private float level(int i,ProEq eq){
        if(!present || db[i]<=FLOOR)return 0;
        if(eq==null)return input(i);
        float gain=eq.gain(i);
        if(joined && i==1)gain=(gain+eq.gain(0))*.5f;
        return scale(db[i]+gain+eq.input(protect));
    }
}
