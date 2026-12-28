package dev.univ.nyanplay;

import java.util.Arrays;

/** UNI-V OEM EQ. Values are steps relative to neutral, not calibrated dB. */
final class SoundEq {
    static final int CUSTOM=7, LIMIT=7;
    static final String[] MODES={"Стандарт","Поп","Рок","Джаз","Классика","Вокал"};

    enum Profile {
        PURR("Purragan",2,0,1), FLAT("Ровно",0,0,0), BASS("Бас",3,0,0), VOICE("Голос",-1,2,0);
        final String label;
        private final int[] levels;
        Profile(String label,int... levels){this.label=label;this.levels=levels;}
        int[] levels(){return levels.clone();}
        boolean matches(int[] draft){return Arrays.equals(levels,draft);}
    }

    interface Port {
        int part() throws Exception;
        int mode() throws Exception;
        float read(int band) throws Exception;
        void mode(int value) throws Exception;
        void write(int band,int value) throws Exception;
        void waitForCallback() throws Exception;
    }

    static final class State {
        final int part,mode;
        private final int[] levels;
        State(int part,int mode,int... levels){
            if((part!=0 && part!=1) || levels.length!=3 ||
                    (mode!=CUSTOM && (mode<1-part || mode>=1-part+MODES.length)))
                throw new IllegalArgumentException("Unknown EQ configuration");
            this.part=part;
            this.mode=mode;
            this.levels=levels.clone();
            for(int step:this.levels)if(step < -LIMIT || step>LIMIT)throw new IllegalArgumentException();
        }
        State factory(int index){return new State(part,index+1-part,levels);}
        State custom(int[] steps){return new State(part,CUSTOM,steps);}
        int[] levels(){return levels.clone();}
        String name(){return mode==CUSTOM?"Вручную":MODES[mode-1+part];}
        boolean same(State other){
            return other!=null && part==other.part && mode==other.mode && Arrays.equals(levels,other.levels);
        }
    }

    // ExAdapterUtils remaps logical 5/4/3 on write only. Getters use saved
    // MCU band IDs even when a factory preset is playing.
    private static int level(Port port,int part,int i)throws Exception {
        float raw=port.read(4+part-i);
        if(!Float.isFinite(raw) || raw!=Math.round(raw) || raw<1-part || raw>15-part)
            throw new IllegalStateException();
        return Math.round(raw)-(8-part);
    }

    static State read(Port port)throws Exception {
        int part=port.part();
        if(part!=0 && part!=1)throw new IllegalStateException();
        State state=new State(part,port.mode(),level(port,part,0),level(port,part,1),level(port,part,2));
        if(part!=port.part() || state.mode!=port.mode())throw new IllegalStateException();
        return state;
    }

    private static void select(Port port,int part,int mode)throws Exception {
        if(port.part()!=part)throw new IllegalStateException();
        port.mode(mode);
        for(int attempt=0;attempt<10;attempt++){
            if(attempt>0)port.waitForCallback();
            if(port.mode()==mode)return;
        }
        throw new IllegalStateException("Mode not confirmed");
    }

    static State apply(Port port,State expected,State target)throws Exception {
        if(expected.part!=target.part)throw new IllegalStateException();
        State current=read(port);
        if(!current.same(expected))throw new IllegalStateException("EQ changed");
        if(current.same(target))return current;
        int part=current.part;
        if(current.mode!=CUSTOM && (target.mode==CUSTOM || !Arrays.equals(current.levels,target.levels))){
            select(port,part,CUSTOM);
            current=read(port);
            if(current.mode!=CUSTOM)throw new IllegalStateException();
        }
        for(int i=0;i<3;i++){
            int step=target.levels[i];
            if(current.levels[i]==step)continue;
            if(port.part()!=part || port.mode()!=CUSTOM)throw new IllegalStateException();
            port.write(5-i,step+8-part);
            for(int attempt=0;level(port,part,i)!=step;attempt++){
                if(attempt>=9)throw new IllegalStateException("Band not confirmed");
                port.waitForCallback();
            }
        }
        if(current.mode!=target.mode){
            if(!read(port).same(new State(part,current.mode,target.levels)))throw new IllegalStateException();
            select(port,part,target.mode);
        }
        State result=read(port);
        if(!result.same(target))throw new IllegalStateException("EQ not confirmed");
        return result;
    }
}
