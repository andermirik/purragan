package dev.univ.nyanplay;

import java.util.Arrays;

/** Optional C281 instruments. Main thread only. No inputs to Sprint or LaunchSession. */
final class SprintTelemetry {
    static final int RPM=291504901, TEMP=557855232, ACCEL=561001538, WING=692121656;
    static final int UNKNOWN=Integer.MIN_VALUE;
    private static final long SECOND=1_000_000_000L;
    private static final long ERROR_HOLD=200_000_000L;
    private final long[] last=new long[5];
    private final Signal revs=new Signal(-1),sideG=new Signal(UNKNOWN),alongG=new Signal(UNKNOWN);
    int rpm=-1, coolant=UNKNOWN, longitudinal=UNKNOWN, lateral=UNKNOWN, spoiler=-1;
    private int motion;
    private long motionStart;
    private boolean dirty;

    // Silence is expected for an unchanged reading. An explicit error instead
    // starts one short grace period, independent for each acceleration axis.
    private final class Signal {
        final int missing;
        long lastGood,badSince=-1;
        boolean stale;
        Signal(int missing){this.missing=missing;}
        void reset(){lastGood=0;badSince=-1;stale=false;}
        int accept(int old,int value,long time,long now){
            if(value!=missing){
                lastGood=time;
                badSince=-1;
                dirty|=old!=value;
                old=value;
            }else if(badSince<0)badSince=now;
            return tick(old,now);
        }
        int tick(int value,long now){
            if(value!=missing && badSince>=0 && now-badSince>=ERROR_HOLD){
                value=missing;
                dirty=true;
            }
            boolean delayed=value!=missing && now-lastGood>SECOND;
            dirty|=stale!=delayed;
            stale=delayed;
            return value;
        }
    }

    boolean rpmStale(){return revs.stale;}
    boolean lateralStale(){return sideG.stale;}
    boolean longitudinalStale(){return alongG.stale;}

    static int index(int id,int area){
        if(id==WING)return area==3?3:area==4?4:-1;
        if(area!=0)return -1;
        return id==RPM?0:id==TEMP?1:id==ACCEL?2:-1;
    }

    void reset(){
        Arrays.fill(last,0L);
        revs.reset();sideG.reset();alongG.reset();
        rpm=spoiler=-1;
        motion=0;
        motionStart=0;
        coolant=longitudinal=lateral=UNKNOWN;
        dirty=true;
    }

    void accept(int id,int area,Object raw,long time,long now){
        int i=index(id,area);
        if(i<0 || time>now || (time>0 && time<last[i]))return;
        if(time<=0 && raw!=null)return; // initial unpopulated HAL cache
        if(time>0)last[i]=time;
        switch(id){
            case RPM:
                // ENGINE_RPM is already scaled to rpm in the C281 VHAL.
                float value=raw instanceof Float?(Float)raw:Float.NaN;
                int reading=value>=0 && value<16383.75f?Math.round(value):-1;
                rpm=revs.accept(rpm,reading,time,now);
                break;
            case TEMP:
                // SystemUI WarnInfoManager uses the vendor integer, not ENGINE_COOLANT_TEMP.
                int code=raw instanceof Integer?(Integer)raw:-1;
                int degrees=code>=0 && code<255?Math.round(code*.75f-48):UNKNOWN;
                dirty|=coolant!=degrees;
                coolant=degrees;
                break;
            case ACCEL:
                // IncallDvr.DvrManager decodes independent unsigned axes in m/s².
                byte[] b=raw instanceof byte[]?(byte[])raw:null;
                boolean valid=b!=null && b.length>=3;
                int side=valid?b[0]&255:0;
                int along=valid?((b[1]&255)<<8)|(b[2]&255):0;
                int x=side>0 && side<255?centiG(side*.1-12.7):UNKNOWN;
                int y=along>0 && along<1023?centiG(along*.03125-16):UNKNOWN;
                lateral=sideG.accept(lateral,x,time,now);
                longitudinal=alongG.accept(longitudinal,y,time,now);
                break;
            case WING:
                int n=raw instanceof Integer?(Integer)raw:0;
                if(area==4){
                    // Motion alone is never evidence of a particular height.
                    int direction=n==2 || n==3?n:0;
                    if(direction==motion)break;
                    if(inTransit() && (last[3]<motionStart || now-last[3]>SECOND)){
                        dirty=true;
                        spoiler=-1;
                    }
                    motion=direction;
                    motionStart=time;
                }else{
                    int position=n>=1 && n<=101?n-1:-1;
                    dirty|=spoiler!=position;
                    spoiler=position;
                }
                break;
        }
    }

    private static int centiG(double acceleration){
        return (int)Math.round(acceleration*100/9.80665);
    }

    private boolean inTransit(){
        return spoiler>=0 && (motion==2 && spoiler<100 || motion==3 && spoiler>0);
    }

    boolean changed(long now){
        rpm=revs.tick(rpm,now);
        lateral=sideG.tick(lateral,now);
        longitudinal=alongG.tick(longitudinal,now);
        if(inTransit() && now-Math.max(last[3],motionStart)>SECOND){
            spoiler=-1;
            dirty=true;
        }
        boolean update=dirty;
        dirty=false;
        return update;
    }
}
