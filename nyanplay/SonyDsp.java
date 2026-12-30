package dev.univ.nyanplay;

import java.util.Arrays;

/** C281 Sony MCU property areas. These are already MCU IDs, not CarAudioManager band IDs. */
final class SonyDsp {
    static final int EFFECT=0, EQ=1, HIGH=2, MID=3, LOW=4;
    private static final int NEUTRAL=8;
    static final int PROPERTY=692076556, CONFIG=561049603;

    static boolean supported(byte[] config){
        // ProductConfig.isCD569HI and MenuManager.getSurgingSound on C281RU.
        return config!=null && config.length>33 && (config[8]&128)!=0 && (config[33]&16)!=0;
    }

    interface Reader {int read(int area)throws Exception;}
    interface Port extends Reader {
        void write(int area,int value)throws Exception;
        void waitForCallback()throws Exception;
        void remember(String state)throws Exception;
    }
    static final class NotReady extends Exception {}
    static final class Unconfirmed extends Exception {}

    private static boolean valid(int area,int value){
        if(area==EFFECT)return value>=2 && value<=4;
        if(area==EQ)return value>=1 && value<=SoundEq.CUSTOM;
        return value>=1 && value<=15;
    }
    static int[] read(Reader port)throws Exception{
        int[] values=new int[5];
        for(int i=0;i<values.length;i++){
            values[i]=port.read(i);
            if(!valid(i,values[i]))throw new NotReady();
        }
        return values;
    }
    static String describe(int[] state,ProEq target,int manualMode){
        String effect="";
        for(ProEq.Mode mode:ProEq.Mode.values())if(mode.code==state[EFFECT])effect=mode.label;
        boolean manual=state[EQ]==SoundEq.CUSTOM;
        boolean managed=target!=null && target.mode!=null;
        int expected=manualMode!=0?manualMode:managed?target.mode.code:0;
        boolean match=expected==state[EFFECT] && (!managed || (manual
                && state[LOW]==NEUTRAL && state[MID]==NEUTRAL && state[HIGH]==NEUTRAL));
        String bands=manual?"Бас / середина / верх   "+(state[LOW]-NEUTRAL)+" / "+
                (state[MID]-NEUTRAL)+" / "+(state[HIGH]-NEUTRAL):"Штатный пресет № "+state[EQ];
        return "Sony DSP  ·  "+effect+(expected!=0?(match?"  ·  совпадает":"  ·  отличается"):"")+"\n"+bands;
    }

    // The EQ setter may have succeeded before its readback was lost. Until
    // we see the loaded curve we cannot attribute custom levels to our writes.
    private static final String SWITCHING=",switching";
    private static int[] decode(String text){
        String[] parts=text.split(",",-1);
        if(parts.length!=7 && parts.length!=10)throw new IllegalArgumentException();
        int[] values=new int[parts.length];
        for(int i=0;i<values.length;i++){
            values[i]=Integer.parseInt(parts[i]);
            if(!valid(i==5 || i==6?EFFECT:i,values[i]))throw new IllegalArgumentException();
        }
        return values;
    }

    /** Persist the old state and target before the first write, including a partial application. */
    private static String snapshot(int[] base,int target,int previous){
        return base[0]+","+base[1]+","+base[2]+","+base[3]+","+base[4]+","+target+","+previous;
    }

    // A preset can load a different custom curve on switching modes. Keep
    // those three values only until all writes have been verified.
    private static String withCustom(String state,int[] custom,int offset){
        return state+","+custom[offset]+","+custom[offset+1]+","+custom[offset+2];
    }

    // A manual listening mode owns only area 0. Only an attached ten-band EQ owns areas 1..4.
    static void apply(Port port,int profile,int manual,String backup,boolean keepStock)throws Exception{
        int effect=manual==0?profile:manual;
        if(effect!=0 && !valid(EFFECT,effect))throw new IllegalArgumentException();
        boolean switching=backup!=null && backup.endsWith(SWITCHING);
        int[] old=backup==null?null:decode(switching?backup.substring(0,backup.length()-SWITCHING.length()):backup);
        if(profile==0 && old==null){
            if(manual==0)return;
            int before=port.read(EFFECT);
            if(!valid(EFFECT,before))throw new NotReady();
            if(before!=manual)set(port,EFFECT,before,manual);
            return;
        }
        int[] now=read(port);
        int[] target={effect,SoundEq.CUSTOM,NEUTRAL,NEUTRAL,NEUTRAL};
        boolean restoring=profile==0;
        boolean ownedEffect=old!=null && (now[EFFECT]==old[5] || now[EFFECT]==old[6]);
        String committed=null,pending=null;
        if(restoring){
            if(switching && !keepStock && now[EQ]==SoundEq.CUSTOM)throw new Unconfirmed();
            // Treat the three OEM bands as one unit. A manual OEM edit wins.
            target[EFFECT]=manual!=0?manual:ownedEffect?old[EFFECT]:now[EFFECT];
            boolean owned=!keepStock && now[EQ]==SoundEq.CUSTOM;
            for(int i=HIGH;i<=LOW;i++)owned &= now[i]==NEUTRAL || now[i]==old[i]
                    || (old.length==10 && now[i]==old[i+5]);
            for(int i=EQ;i<=LOW;i++)target[i]=owned?old[i]:now[i];
        }else if(!Arrays.equals(now,target) || old!=null){
            int[] base=old==null?now:old;
            if(keepStock)System.arraycopy(now,EQ,base,EQ,4);
            pending=snapshot(base,effect,ownedEffect?now[EFFECT]:effect);
            if(old!=null && old.length==10 && !keepStock && now[EQ]==SoundEq.CUSTOM)
                pending=withCustom(pending,old,7);
            if(now[EQ]!=SoundEq.CUSTOM)pending+=SWITCHING;
            else if(switching && !keepStock)pending=withCustom(pending,now,HIGH);
            if(keepStock || !pending.equals(backup))port.remember(pending);
            committed=snapshot(base,effect,effect);
        }
        if(!Arrays.equals(now,target)){
            // The EQ mode switch can load new levels. Read them back before adjusting bands.
            if(now[EQ]!=target[EQ] && target[EQ]==SoundEq.CUSTOM){
                int[] targetBase=old==null?now:old;
                set(port,EQ,now[EQ],target[EQ]);
                now=read(port);
                if(now[EQ]!=target[EQ])throw new Unconfirmed();
                pending=pending.substring(0,pending.length()-SWITCHING.length());
                for(int i=HIGH;i<=LOW;i++)if(now[i]!=NEUTRAL && now[i]!=targetBase[i]){
                    pending=withCustom(pending,now,HIGH);
                    break;
                }
                port.remember(pending);
            }
            if(now[EQ]==SoundEq.CUSTOM){
                for(int i=HIGH;i<=LOW;i++)if(now[i]!=target[i])set(port,i,now[i],target[i]);
            }
            if(now[EQ]!=target[EQ])set(port,EQ,now[EQ],target[EQ]);
            if(now[EFFECT]!=target[EFFECT])set(port,EFFECT,now[EFFECT],target[EFFECT]);
            int[] check=read(port);
            if(check[EFFECT]!=target[EFFECT] || check[EQ]!=target[EQ] ||
                    (target[EQ]==SoundEq.CUSTOM && !Arrays.equals(check,target)))throw new Unconfirmed();
        }
        if(restoring)port.remember(null);
        else if(committed!=null && !committed.equals(pending))port.remember(committed);
    }

    private static void set(Port port,int area,int before,int value)throws Exception{
        if(port.read(area)!=before)throw new Unconfirmed();
        port.write(area,value);
        for(int i=0;i<10;i++){
            if(i!=0)port.waitForCallback();
            if(port.read(area)==value)return;
        }
        throw new Unconfirmed();
    }
}
