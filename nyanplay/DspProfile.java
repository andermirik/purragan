package dev.univ.nyanplay;

// XF6020 has ONE parameter. Either a function or a beam can be selected.
// XF6010's changeEnvironmentMode/changeFuncMode do not work on this module.
final class DspProfile {
    interface Codec { int call(int operation,int value) throws Exception; }
    interface Save { void store(int snapshot); }
    static final int SET_MODE=60, GET_FUNC=64, GET_BEAM=65, SET_BYPASS=73, GET_BYPASS=74;
    static final int ECHO=4, BEAM_RECORD=9, BEAM=16, BYPASS=32;

    static int read(Codec codec) throws Exception {
        int f=codec.call(GET_FUNC,0);
        // The OEM maps some directional selections to REC_BEAM/REC_OFF and
        // represents dual beams as an unmapped function. Preserve the exact beam.
        if(f==9 || f==11 || f==-2002) {
            int b=codec.call(GET_BEAM,0);
            if(b>=4 && b<=13)return BEAM|b;
            if(b!=-2002)throw new IllegalStateException();
        }
        if(f<4 || f>13)throw new IllegalStateException();
        return f;
    }
    private static int bypass(Codec codec) throws Exception {
        int value=codec.call(GET_BYPASS,0);
        if(value!=0 && value!=1)throw new IllegalStateException();
        return value;
    }
    private static void write(Codec codec,int op,int value) throws Exception {
        if(codec.call(op,value)<0)throw new IllegalStateException();
        int actual=op==SET_MODE?read(codec):bypass(codec);
        if(actual!=value)throw new IllegalStateException();
    }

    // Store before writes. Return the bypass switch first, so an interrupted
    // restore can be retried while the mode still identifies our session.
    static void restore(Codec codec,int snapshot,Save save) throws Exception {
        int previous=snapshot>>8, ours=snapshot&255;
        if(read(codec)==ours) {
            if((previous&BYPASS)!=0 && bypass(codec)==0)write(codec,SET_BYPASS,1);
            int mode=previous&~BYPASS;
            if(mode!=ours && read(codec)==ours)write(codec,SET_MODE,mode);
        }
        save.store(0);
    }
    static void apply(Codec codec,int snapshot,int target,Save save) throws Exception {
        if(snapshot!=0) {
            if(target!=0 && target==(snapshot&255) && read(codec)==target){
                if(bypass(codec)==0)return;
                // Handoff between SET_MODE and SET_BYPASS. Complete the same
                // profile in place, keeping the original recovery snapshot.
                if(((snapshot>>8)&BYPASS)!=0 && read(codec)==target){
                    write(codec,SET_BYPASS,0);
                    return;
                }
            }
            restore(codec,snapshot,save);
        }
        if(target==0)return;
        if(target!=ECHO && target!=BEAM_RECORD)throw new IllegalArgumentException();
        int previous=read(codec), bypass=bypass(codec);
        if(previous==target && bypass==0)return;
        int pending=((previous|bypass*BYPASS)<<8)|target;
        save.store(pending);
        try {
            if(read(codec)!=previous || bypass(codec)!=bypass)throw new IllegalStateException();
            if(previous!=target)write(codec,SET_MODE,target);
            if(bypass==1 && read(codec)==target)write(codec,SET_BYPASS,0);
            if(read(codec)!=target || bypass(codec)!=0)throw new IllegalStateException();
        } catch(java.util.concurrent.CancellationException superseded) {
            throw superseded; // A stale owner must not roll back the new owner's profile.
        } catch(Exception failure) {
            restore(codec,pending,save);
            throw failure;
        }
    }
}
