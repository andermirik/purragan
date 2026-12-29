package dev.univ.nyanplay;

import static dev.univ.nyanplay.SprintTelemetry.*;

/** Raw OEM event fixtures. Time in monotonic ns, acceleration in hundredths of g. */
public class SprintTelemetryTest {
    public static void main(String[] args){
        SprintTelemetry t=new SprintTelemetry();
        long now=5_000_000_000L;
        assert !t.changed(now);
        t.accept(RPM,0,3500f,0,now);
        t.accept(TEMP,1,176,now,now);
        t.accept(ACCEL,0,new byte[]{127,2},now,now);
        t.accept(WING,1,50,now,now);
        assert t.rpm==-1 && t.coolant==UNKNOWN && t.longitudinal==UNKNOWN && t.spoiler==-1;
        t.accept(RPM,0,3456.75f,now,now);
        t.accept(TEMP,0,184,now-4_000_000_000L,now);
        t.accept(ACCEL,0,new byte[]{(byte)176,1,96},now,now);
        t.accept(WING,3,101,now,now);
        assert t.rpm==3457 && t.coolant==90 && t.lateral==50 && t.longitudinal==-51 && t.spoiler==100;
        assert t.changed(now);
        for(int i=1;i<=200;i++){
            t.accept(RPM,0,2500f,now-1,now);
            t.accept(RPM,0,3456.75f,now+i,now+i);
            t.accept(TEMP,0,184,now+i,now+i);
            t.accept(ACCEL,0,new byte[]{(byte)176,1,96},now+i,now+i);
            t.accept(WING,3,101,now+i,now+i);
            assert !t.changed(now+i):"unchanged frame forced a redraw";
        }
        now+=1_500_000_000L;
        assert t.changed(now) && !t.changed(now);
        assert t.rpm==3457 && t.lateral==50 && t.longitudinal==-51;
        assert t.rpmStale() && t.lateralStale() && t.longitudinalStale();
        assert t.coolant==90 && t.spoiler==100;
        t.accept(RPM,0,3456.75f,now,now);
        assert !t.rpmStale() && t.changed(now):"same RPM at a fresh timestamp must remove the stale label";
        t.accept(ACCEL,0,new byte[]{127,0,0},now,now);
        assert t.lateral==0 && !t.lateralStale() && t.longitudinal==-51 && t.longitudinalStale();
        t.accept(ACCEL,0,new byte[]{0,2,(byte)160},++now,now);
        assert t.lateral==0 && t.longitudinal==51 && !t.longitudinalStale();
        t.accept(ACCEL,0,new byte[]{-1,-1,-1},++now,now);
        t.accept(RPM,0,Float.NaN,now,now);
        t.accept(TEMP,0,255,now,now);
        t.accept(WING,3,0,now,now);
        assert t.longitudinal==51 && t.lateral==0 && t.coolant==UNKNOWN && t.rpm==3457 && t.spoiler==-1;
        now+=200_000_000L;
        assert t.changed(now);
        assert t.longitudinal==UNKNOWN && t.lateral==UNKNOWN && t.rpm==-1;
        t.accept(RPM,0,0f,++now,now);
        t.accept(TEMP,0,48,now,now);
        t.accept(WING,3,1,now,now);
        assert t.rpm==0 && t.coolant==-12 && t.spoiler==0;
        t.accept(WING,4,2,now,now);
        assert t.spoiler==0;
        t.accept(WING,3,43,++now,now);
        assert t.spoiler==42;
        t.accept(WING,3,null,++now,now);
        assert t.spoiler==-1;
        t.accept(WING,4,1,++now,now);
        t.accept(WING,3,1,++now,now);
        for(int i=1;i<=8;i++){
            now+=200_000_000L;
            t.accept(WING,4,2,now,now);
            t.changed(now);
        }
        assert t.spoiler==-1:"repeated motion must not refresh a lost position";
        t.accept(WING,4,1,++now,now);
        t.accept(WING,3,101,++now,now);
        t.accept(WING,4,3,++now,now);
        t.accept(WING,4,1,++now,now);
        assert t.spoiler==-1:"stale position survived an entire cycle of motion";
        t.reset();
        assert t.rpm==-1 && t.coolant==UNKNOWN && t.changed(now);
        dropouts();
        System.out.println("OK C281 RPM, coolant, independent ESP axes, wing areas, freshness and idle redraws");
    }

    static void dropouts(){
        SprintTelemetry t=new SprintTelemetry();
        long start=10_000_000_000L;
        byte[] zero={127,2,0};
        t.accept(ACCEL,0,zero,start,start);
        t.accept(RPM,0,1800f,start,start);
        assert t.changed(start);
        for(int ms:new int[]{40,80}){
            long now=start+ms*1_000_000L;
            t.accept(ACCEL,0,ms==40?new byte[3]:zero,now,now);
            t.accept(RPM,0,ms==40?null:1800f,now,now);
            assert t.rpm==1800 && t.lateral==0 && t.longitudinal==0;
            assert !t.changed(now):"one 40ms error changed the UI";
        }
        for(int ms:new int[]{100,150,200,299,300}){
            long now=start+ms*1_000_000L;
            t.accept(ACCEL,0,new byte[]{0,2,0},now,now);
            assert t.changed(now)==(ms==300):"a repeated invalid axis must not extend its grace period";
            assert t.lateral==(ms<300?0:UNKNOWN) && t.longitudinal==0;
        }
        t.accept(ACCEL,0,zero,start+400_000_000L,start+400_000_000L);
        assert t.changed(start+400_000_000L);
        assert t.changed(start+1_100_000_000L) && t.rpmStale() && !t.lateralStale();
        assert !t.changed(start+1_400_000_000L);
        assert t.changed(start+1_400_000_001L) && t.lateralStale() && t.longitudinalStale();
        assert !t.changed(start+5_000_000_000L):"quiet ON_CHANGE data caused repeated redraws";
        t.reset();
        assert !t.rpmStale() && !t.lateralStale() && !t.longitudinalStale();
        long now=start+5_000_000_000L;
        t.accept(ACCEL,0,zero,start,now);
        t.accept(RPM,0,1800f,start,now);
        assert t.rpmStale() && t.lateralStale() && t.longitudinalStale():"old initial data presented as live";
        t.reset();
        assert t.rpm==-1 && t.lateral==UNKNOWN && t.longitudinal==UNKNOWN;
    }
}
