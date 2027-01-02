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
    private static Sprint singleStop(){
        Sprint run=new Sprint(()->{});
        run.resetFeed("opening","waiting");run.gear(3);run.validity(true);
        sample(run,-.1,5);sample(run,0,0);
        assert !run.ready() && !run.quietZero;
        return run;
    }
    private static void sparseStop(){
        for(boolean tick:new boolean[]{false,true}){
            Sprint run=singleStop();
            if(tick){
                for(int i=1;i<=30;i++)run.expire(ns(.5+i*.1));
                assert run.quietZero && !run.retry() && !run.ready() && Double.isNaN(run.kmh):
                        "one accepted stop followed by silence must preserve only a parked anchor";
            }
            assert !run.launchStopped(ns(4));
            sample(run,4,4);
            assert run.attempt==1 && run.measuring() && run.estimated:"start from first fresh motion";
            near(run.elapsed,0);near(run.metres,0);
            // 4 -> 40 km/h in 3.6 s adds 22 m. Another 34.02 s at 40 km/h adds 378 m.
            for(int i=1;i<=380;i++)sample(run,4+i*.1,Math.min(4+i,40));
            assert run.phase==Sprint.Phase.FINISHED && run.attempt==1;
            near(run.elapsed,37.62);near(run.metres,400);near(run.exitKmh,40);
        }
    }
    private static void spacedZeros(){
        Sprint run=singleStop();
        for(int i=1;i<=5;i++){
            run.expire(ns(i-.2));
            assert run.quietZero && !run.ready() && !run.retry() && !run.launchStopped(ns(i-.2)):
                    "one zero per second must not cycle through reconnect";
            sample(run,i,0);
            assert run.ready() && !run.quietZero:"a new fresh zero should confirm the stop";
        }
        for(int i=1;i<=180;i++)sample(run,5+i*.1,i);
        assert run.phase==Sprint.Phase.FINISHED && run.attempt==1 && !run.estimated;
        near(run.hundred,10);near(run.metres,400);near(run.elapsed,Math.sqrt(288));
    }
    private static void sparseStopBlockers(){
        Sprint broken=singleStop();
        sample(broken,.1,Double.NaN);sample(broken,1,4);
        assert broken.attempt==0:"a bad event then silence cannot confirm a single zero";
        broken=singleStop();
        sample(broken,.1,Double.NaN);sample(broken,.2,0);sample(broken,.3,4);
        assert broken.attempt==1 && !broken.estimated:"two fresh zeros can bridge a single bad event";
        for(int i=0;i<6;i++){
            Sprint run=singleStop();run.expire(ns(1));
            assert run.quietZero;
            if(i==0)run.validity(false);
            if(i==1)run.gear(-1);
            if(i==2)run.gear(1);
            if(i==3)run.resetFeed("disconnect","waiting");
            if(i==4)run.unavailable("lost speed");
            if(i==5)run.missed("invalid",ns(1.1));
            run.gear(3);run.validity(true);
            sample(run,2,2);sample(run,2.1,5);
            assert run.attempt==0 && !run.measuring() && !run.launchStopped(ns(2.1)):
                    "a discarded anchor cannot start a measurement after fault "+i;
        }
        for(int gear:new int[]{0,2}){
            Sprint run=singleStop();
            run.gear(gear);run.expire(ns(1));run.gear(gear);
            assert run.quietZero && !run.ready() && !run.launchStopped(ns(1));
            run.gear(3);sample(run,2,5);
            assert run.attempt==1 && run.estimated;
        }
    }
    private static void shortStop(){
        for(double delay:new double[]{.1,.2,.5}){
            for(double speed:new double[]{1,3}){
                Sprint run=singleStop();sample(run,delay,speed);sample(run,delay+.1,4);
                assert run.attempt==1 && run.estimated:"one zero and low-speed departure at "+delay;
                near(run.elapsed,.1);near(run.metres,(speed+4)*.1/7.2);
            }
            Sprint run=singleStop();sample(run,delay,35);sample(run,delay+.1,36);
            assert run.attempt==0:"a single zero between high speeds cannot rearm";
        }
        Sprint run=singleStop();sample(run,.099,1);sample(run,.2,4);
        assert run.attempt==0:"a sub-100ms pulse cannot rearm";
        run=ready();sample(run,.1,1);sample(run,.2,0);
        assert run.ready() && run.attempt==0:"a nudge before launch must not disarm the next start";
        sample(run,.3,4);
        assert run.attempt==1 && !run.estimated;near(run.elapsed,.1);
    }
    private static void latePrerequisites(){
        for(boolean gear:new boolean[]{false,true}){
            for(boolean earlyMotion:new boolean[]{false,true}){
                Sprint run=new Sprint(()->{});run.resetFeed("opening","waiting");
                if(gear)run.validity(true);else run.gear(3);
                sample(run,0,0);run.expire(ns(1));
                assert run.retry() && !run.ready() && !run.launchStopped(ns(1));
                if(earlyMotion)sample(run,1.1,2);
                if(gear)run.gear(3);else run.validity(true);
                assert !run.launchStopped(ns(1.2));
                sample(run,1.2,4);
                if(earlyMotion)assert !run.measuring():"motion before prerequisites cannot be recovered";
                else assert run.measuring() && run.estimated:"initial zero before late prerequisite lost";
            }
        }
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
    private static void firstPositive(){
        for(double delay:new double[]{.1,.5,.501,.6}){
            Sprint spike=new Sprint(()->{});
            spike.gear(3);spike.validity(true);sample(spike,-.1,120);sample(spike,0,0);
            sample(spike,delay,120);sample(spike,delay+.1,121);
            assert !spike.rolling() && spike.rollingAttempt==0 && spike.attempt==0:"spurious 100 crossing";
        }
        Sprint crawl=ready();sample(crawl,.1,1);crawl.expire(ns(.7));sample(crawl,.7,4);sample(crawl,.8,5);
        assert crawl.measuring() && crawl.estimated && crawl.gapRecovered && crawl.gaps==1 && !crawl.lateStart;
        near(crawl.elapsed,.8);near(crawl.metres,(.1+.6*5+.1*9)/7.2);
        Sprint blocked=ready();sample(blocked,.1,1);blocked.missed("invalid",ns(.2));sample(blocked,.7,4);
        assert blocked.attempt==0 && !blocked.measuring();
        Sprint repeated=ready();sample(repeated,.1,1);sample(repeated,.7,2);sample(repeated,1.3,4);
        assert repeated.attempt==0 && !repeated.measuring();
        Sprint again=hundred();sample(again,11.6,111);
        for(int i=1;i<=90;i++)sample(again,11.6+i*.1,111+i);
        assert again.gapRecovered && again.rollingEstimated && again.phase==Sprint.Phase.FINISHED;
        sample(again,21,99);sample(again,21.1,103);sample(again,21.7,104);
        assert again.rolling() && again.gaps==1 && again.gapRecovered && again.rollingEstimated;
        Sprint restarted=singleStop();sample(restarted,.2,78);assert restarted.missedStart;
        sample(restarted,.3,102);assert restarted.rolling() && !restarted.missedStart;
        Sprint brief=singleStop();sample(brief,.05,0);sample(brief,.1,3);sample(brief,.2,5);
        assert brief.measuring() && brief.estimated:"two short zeros lost the previous 3 km/h allowance";
        for(boolean tick:new boolean[]{false,true})for(double delay:new double[]{.3,.4,.499,.5,.501,.6}){
            for(double first:new double[]{4,5}){
                Sprint run=ready();
                sample(run,1,1);sample(run,1.1,0);
                if(tick)run.expire(ns(1.1+delay));
                sample(run,1.1+delay,first);
                assert run.measuring() && run.estimated:"missed 0→1→0→"+first+" after "+delay;
                near(run.elapsed,0);near(run.metres,0);
                for(int i=1;i<=200;i++)sample(run,1.1+delay+i*.1,Math.min(first+i,100));
                assert run.attempt==1 && run.phase==Sprint.Phase.FINISHED;
            }
            Sprint single=new Sprint(()->{});
            single.gear(3);single.validity(true);sample(single,-.1,1);sample(single,0,0);
            if(tick)single.expire(ns(delay));
            sample(single,delay,4);
            assert single.measuring() && single.lateStart && single.estimated && !single.missedStart;
            near(single.elapsed,0);near(single.metres,0);
            Sprint pulse=new Sprint(()->{});
            pulse.gear(3);pulse.validity(true);sample(pulse,-.1,78);sample(pulse,0,0);
            if(tick)pulse.expire(ns(delay));
            sample(pulse,delay,78);
            assert !pulse.measuring() && pulse.attempt==0:"false restart at 78 after "+delay;
            assert pulse.missedStart && !pulse.reason.isEmpty() && pulse.missedReason.equals(pulse.reason);
        }
    }
    private static void preciseFinish(){
        for(double scale:new double[]{1,.999999}){
            Sprint run=ready();
            for(int i=1;i<=244;i++)sample(run,i*.1,Math.min(100,Math.min(i,244-i))*scale);
            if(scale<1){
                assert run.phase==Sprint.Phase.STOPPED:"sub-millimetre shortfall is real";
            }else{
                assert run.phase==Sprint.Phase.FINISHED:"double precision prevented finish at "+run.metres;
                near(run.metres,400);near(run.elapsed,24.4);near(run.exitKmh,0);
            }
        }
    }
    private static void shortGap(){
        for(boolean tick:new boolean[]{false,true}){
            Sprint run=ready();
            for(int i=1;i<=60;i++)sample(run,i*.1,i);
            double metres=run.metres;
            if(tick)run.expire(ns(6.6));
            near(run.metres,metres);near(run.elapsed,6);
            sample(run,6.6,61);
            assert run.measuring() && run.estimated:"600 ms near-steady speed must retain an approximate attempt";
            near(run.metres,metres+.6*121/7.2);
            near(run.elapsed,6.6);
            for(int i=1;i<=40;i++)sample(run,6.6+i*.1,61+i);
            assert run.hundred>0 && run.hundredEstimated() && run.rolling() && !run.rollingEstimated;
        }
    }
    private static void splitQuality(){
        Sprint run=hundred();
        double metres=run.metres;
        for(double time:new double[]{11.501,11.55,11.6}){
            run.expire(ns(time));
            assert run.recovering() && !run.retry() && !run.launchStopped(ns(time)) && Double.isNaN(run.kmh);
            near(run.elapsed,11);near(run.metres,metres);
        }
        sample(run,11.6,111);
        assert run.estimated && !run.lateStart && run.rollingEstimated && !run.hundredEstimated();
        assert !run.recovering() && run.gapRecovered && run.gaps==1 && run.maxGapMs==600;
        for(int i=1;i<=95;i++)sample(run,11.6+i*.1,111+i);
        assert run.phase==Sprint.Phase.FINISHED && run.twoHundred>0;
        assert run.estimated && run.rollingEstimated && !run.hundredEstimated();
        near(run.hundred,10);near(run.metres,400);
        sample(run,21.2,0);sample(run,21.3,0);sample(run,21.4,4);
        assert run.attempt==2 && !run.estimated && !run.gapRecovered && run.gaps==0 && run.maxGapMs==100;
        assert run.twoHundred>0 && run.rollingEstimated:"old rolling result retains its own quality";
        sample(run,21.5,0);
        assert run.phase==Sprint.Phase.STOPPED && run.rollingEstimated && !run.gapRecovered && run.gaps==0;
    }
    private static void gapBoundaries(){
        for(double delay:new double[]{.5,.501,.6,1,1.001}){
            Sprint run=hundred();sample(run,11+delay,111);
            assert run.gaps==(delay>.5?1:0) && run.maxGapMs==Math.round(delay*1000);
            assert run.measuring()==(delay<=1) && run.estimated==(delay>.5 && delay<=1);
        }
        Sprint delayed=hundred();delayed.expire(ns(11.6));delayed.sample(ns(11.45),ns(11.6),111);
        assert delayed.measuring() && !delayed.recovering() && !delayed.estimated;
        assert delayed.maxGapMs==450 && delayed.gaps==0;
        for(int[] speeds:new int[][]{{99,101},{100,99},{199,201},{60,64},{3,0}}){
            Sprint run=ready();sample(run,.1,speeds[0]);
            double metres=run.metres;sample(run,.7,speeds[1]);
            assert !run.measuring() && run.phase==Sprint.Phase.STOPPED && run.gaps==1 && !run.gapRecovered;
            near(run.metres,metres);near(run.elapsed,.1);
        }
        Sprint repeated=hundred();sample(repeated,11.6,111);sample(repeated,12.3,111);
        assert !repeated.measuring() && repeated.gaps==2 && repeated.maxGapMs==700;
        near(repeated.elapsed,11.6);
    }
    private static void gapBlockers(){
        for(int fault=0;fault<6;fault++){
            Sprint run=hundred();
            if(fault==5)run.missed("invalid",ns(11.1));
            run.expire(ns(11.55));
            if(fault==0)run.gear(-1);
            if(fault==1)run.validity(false);
            if(fault==2)run.resetFeed("disconnect","waiting");
            if(fault==3)run.unavailable("lost speed");
            if(fault==4)run.missed("invalid",ns(11.56));
            assert !run.measuring() && !run.recovering():"recovered across fault "+fault;
            run.gear(3);run.validity(true);sample(run,11.6,111);
            assert run.phase==Sprint.Phase.STOPPED && !run.measuring() && run.gaps==1;
            near(run.elapsed,11);near(run.hundred,10);
            String reason=run.reason;long gap=run.maxGapMs;
            sample(run,11.7,0);run.validity(false);run.validity(true);sample(run,12,4);
            assert run.missedStart && !run.missedReason.isEmpty() && reason.equals(run.reason);
            assert run.maxGapMs==gap && run.attempt==1 && !run.measuring();
        }
    }
    private static void parkingDeparture(){
        for(int fault=0;fault<8;fault++){
            Sprint run=new Sprint(()->{});
            run.gear(0);run.validity(true);sample(run,0,0);
            run.gear(1);
            if(fault==1)sample(run,.1,1);
            if(fault==2)run.validity(false);
            if(fault==3)run.gear(-1);
            if(fault==4)run.resetFeed("lost","waiting");
            if(fault==5)run.missed("invalid",ns(.1));
            if(fault==6)run.unavailable("lost speed");
            run.gear(2);
            if(fault==7)sample(run,.2,6);
            run.gear(3);run.validity(true);sample(run,.3,4);
            assert run.measuring()==(fault==0):fault;
            assert !run.launchStopped(ns(.3));
        }
        for(int crawl=0;crawl<3;crawl++){
            Sprint quiet=new Sprint(()->{});
            quiet.gear(0);quiet.validity(true);sample(quiet,0,0);
            quiet.gear(1);quiet.gear(2);
            if(crawl!=0)sample(quiet,.1,crawl);
            quiet.expire(ns(1));quiet.gear(3);sample(quiet,1.1,4);
            assert quiet.measuring() && quiet.estimated && quiet.lateStart;
            assert !quiet.launchStopped(ns(1.1));
        }
        Sprint run=new Sprint(()->{});
        run.gear(0);run.validity(true);sample(run,0,0);run.gear(3);sample(run,.1,1);
        run.expire(ns(2));sample(run,2.1,4);
        assert run.measuring() && run.lateStart && run.estimated;
        near(run.metres,0);near(run.elapsed,0);
    }
    public static void main(String[] args){
        parkingDeparture();
        if(!SprintIntegrityTest.class.desiredAssertionStatus())throw new AssertionError("Run with -ea");
        String[] names={"rollingDip","invalidVALID","unknownGEAR","initialRejected","stopAndRearm","finishInsideStop",
                "sparseStop","spacedZeros","sparseStopBlockers","shortStop","latePrerequisites",
                "firstPositive","preciseFinish","shortGap","splitQuality","gapBoundaries","gapBlockers"};
        Runnable[] scenarios={SprintIntegrityTest::rollingDip,()->auxiliary(true),()->auxiliary(false),
                SprintIntegrityTest::initialRejected,SprintIntegrityTest::stopAndRearm,SprintIntegrityTest::finishInsideStop,
                SprintIntegrityTest::sparseStop,SprintIntegrityTest::spacedZeros,SprintIntegrityTest::sparseStopBlockers,
                SprintIntegrityTest::shortStop,SprintIntegrityTest::latePrerequisites,
                SprintIntegrityTest::firstPositive,SprintIntegrityTest::preciseFinish,SprintIntegrityTest::shortGap,
                SprintIntegrityTest::splitQuality,SprintIntegrityTest::gapBoundaries,SprintIntegrityTest::gapBlockers};
        int failures=0;
        for(int i=0;i<scenarios.length;i++)try{scenarios[i].run();System.out.println("PASS "+names[i]);}
            catch(AssertionError failure){failures++;System.out.println("FAIL "+names[i]+": "+failure.getMessage());}
        if(failures!=0)throw new AssertionError(failures+" integrity scenarios failed");
        System.out.println("OK exact boundary samples, explicit-invalid isolation, startup acceptance, confirmed rearm and deceleration finish");
    }
}
