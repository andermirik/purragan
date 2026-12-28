package dev.univ.nyanplay;

/** Policy regressions exercise the real model; no synthetic timestamps or samples in production. */
public final class SprintIntegrityTest {
    private static long ns(double seconds){return 1_000_000_000L+Math.round(seconds*1e9);}
    private static void sample(Sprint run,double seconds,double speed){run.sample(ns(seconds),ns(seconds),speed);}
    private static void near(double actual,double expected){
        if(!Double.isFinite(actual) || Math.abs(actual-expected)>1e-6)
            throw new AssertionError(actual+" != "+expected);
    }
    private static Sprint ready(){
        Sprint run=new Sprint(()->{});
        run.resetFeed("opening","waiting");run.gear(3);run.validity(true);
        sample(run,-.2,0);sample(run,0,0);
        assert run.ready();return run;
    }
    private static Sprint hundred(){
        Sprint run=ready();
        for(int i=1;i<=110;i++)sample(run,i*.1,i);
        assert run.hundred>0 && run.phase==Sprint.Phase.RUNNING;
        return run;
    }
    private static void rollingDip(){
        Sprint run=ready();sample(run,.1,99);sample(run,.2,100.1);
        assert run.rolling();int attempt=run.rollingAttempt;
        sample(run,.25,99.9);
        assert !run.rolling():"available sub-100 sample must cancel rolling immediately";
        assert run.phase==Sprint.Phase.RUNNING:"rolling cancellation must retain standing discipline";
        sample(run,.3,100.1);
        assert run.rolling() && run.rollingAttempt==attempt+1;
        for(int i=1;i<=100;i++)sample(run,.3+i*.1,100.1+i);
        // New 100 crossing is .275; the later 200 crossing is 10.29.
        near(run.twoHundred,10.015);
    }
    private static void auxiliary(boolean validSignal){
        Sprint run=hundred();double hundred=run.hundred,metres=run.metres,elapsed=run.elapsed;
        int attempt=run.attempt;
        if(validSignal)run.validity(false);else run.gear(-1);
        assert !run.measuring() && run.phase==Sprint.Phase.STOPPED:
                "explicit invalid auxiliary signal must stop before any next speed sample";
        assert !run.reason.isEmpty();near(run.hundred,hundred);near(run.metres,metres);near(run.elapsed,elapsed);
        for(int i=111;i<=116;i++){sample(run,i*.1,i);near(run.kmh,i);}
        assert run.attempt==attempt;near(run.hundred,hundred);near(run.metres,metres);
        if(validSignal)run.validity(true);else run.gear(3);
        sample(run,11.7,90);sample(run,11.8,101);
        assert run.rolling();assert run.attempt==attempt;near(run.hundred,hundred);near(run.metres,metres);

        run=ready();sample(run,.1,10);
        if(validSignal)run.validity(false);else run.gear(-1);
        sample(run,.2,50);near(run.kmh,50);
        if(validSignal)run.validity(true);else run.gear(3);
        sample(run,.3,110);
        assert run.hundred==0 && run.phase==Sprint.Phase.STOPPED:
                "known-invalid interval cannot produce an exact standing split";
    }
    private static void initialRejected(){
        StringBuilder rejectedSeeds=new StringBuilder();
        for(int first=0;first<6;first++){
            Sprint run=new Sprint(()->{});run.resetFeed("opening","waiting");run.gear(3);run.validity(true);
            // SDK STATUS_UNAVAILABLE reaches the model as NaN. Bad timestamp,
            // future and stale moving samples also are not accepted measurements.
            if(first==0)run.sample(ns(0),ns(5),Double.NaN);
            if(first==1)run.sample(0,ns(5),0);
            if(first==2)run.sample(ns(6),ns(5),0);
            if(first==3)run.sample(ns(0),ns(5),12);
            if(first==4){run.gear(-1);run.gear(3);}
            if(first==5){run.validity(false);run.validity(true);}
            run.sample(ns(0),ns(5),0);
            if(!run.quietZero){rejectedSeeds.append(first).append(' ');continue;}
            sample(run,5.1,4);sample(run,5.2,5);
            assert run.attempt==1 && run.measuring() && run.estimated:
                    "first recognized movement should retain honest estimated start";
            assert run.hundred==0;
        }
        // Once a SPEED value was accepted, auxiliary errors cannot resurrect
        // startup privilege and reuse an older parked value as a new anchor.
        for(boolean gear:new boolean[]{false,true}){
            Sprint run=new Sprint(()->{});run.resetFeed("opening","waiting");run.gear(3);run.validity(true);
            sample(run,4.9,30);
            if(gear){run.gear(-1);run.gear(3);}else{run.validity(false);run.validity(true);}
            run.sample(ns(0),ns(5),0);sample(run,5.1,4);sample(run,5.2,5);
            assert run.attempt==0 && !run.quietZero:"accepted moving sample must consume startup privilege";
        }
        if(rejectedSeeds.length()>0)throw new AssertionError("rejected initial callbacks consumed parked seed: "+rejectedSeeds);
    }
    private static void stopAndRearm(){
        Sprint run=ready();sample(run,.1,10);sample(run,.2,0);
        assert run.phase==Sprint.Phase.STOPPED && !run.measuring():"available zero must stop immediately";
        near(run.elapsed,.2);near(run.metres,10*.2/7.2);near(run.kmh,0);
        int attempt=run.attempt;
        sample(run,.25,0);assert !run.ready():"50ms zero must not rearm after motion";
        sample(run,.3,0);assert run.ready():"100ms confirmed rest should rearm";
        sample(run,.4,3);assert run.attempt==attempt+1 && run.phase==Sprint.Phase.RUNNING;
    }
    private static void finishInsideStop(){
        Sprint run=ready();sample(run,.1,320);
        for(int i=1;i<=44;i++)sample(run,.1+i*.1,320);
        sample(run,4.52,320);double before=run.metres;
        assert before<400 && before+320*.1/7.2>400;
        double portion=1-Math.sqrt(1-(400-before)/(320*.1/7.2));
        sample(run,4.62,0);
        assert run.phase==Sprint.Phase.FINISHED:"400m crossing precedes final zero and must remain a finish";
        near(run.metres,400);near(run.elapsed,4.52+.1*portion);near(run.exitKmh,320*(1-portion));
        near(run.kmh,0);
    }
    public static void main(String[] args){
        if(!SprintIntegrityTest.class.desiredAssertionStatus())throw new AssertionError("Run with -ea");
        String[] names={"rollingDip","invalidVALID","unknownGEAR","initialRejected","stopAndRearm","finishInsideStop"};
        Runnable[] scenarios={SprintIntegrityTest::rollingDip,()->auxiliary(true),()->auxiliary(false),
                SprintIntegrityTest::initialRejected,SprintIntegrityTest::stopAndRearm,SprintIntegrityTest::finishInsideStop};
        int failures=0;
        for(int i=0;i<scenarios.length;i++)try{scenarios[i].run();System.out.println("PASS "+names[i]);}
            catch(AssertionError failure){failures++;System.out.println("FAIL "+names[i]+": "+failure.getMessage());}
        if(failures!=0)throw new AssertionError(failures+" integrity scenarios failed");
        System.out.println("OK exact boundary samples, explicit-invalid isolation, startup acceptance, confirmed rearm and deceleration finish");
    }
}
