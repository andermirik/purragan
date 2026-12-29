package dev.univ.nyanplay;

/** Behavioural regressions for independent results, sparse rest and prerequisite loss. */
public final class SprintStabilityTest {
    private static long ns(double time){return 1_000_000_000L+Math.round(time*1e9);}
    private static void sample(Sprint sprint,double time,double speed){sprint.sample(ns(time),ns(time),speed);}
    private static void near(double actual,double expected,String message){
        if(!Double.isFinite(actual) || Math.abs(actual-expected)>1e-6)
            throw new AssertionError(message+": "+actual+" != "+expected);
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static Sprint ready(){
        Sprint sprint=new Sprint(()->{});
        sprint.gear(3);sprint.validity(true);
        sample(sprint,-.4,0);sample(sprint,0,0);
        check(sprint.ready(),"Fixture must begin at a fresh permitted standstill");
        return sprint;
    }
    private static Sprint hundred(){
        Sprint sprint=ready();
        for(int i=1;i<=110;i++)sample(sprint,i*.1,i);
        near(sprint.hundred,10,"Fixture 0-100");
        return sprint;
    }

    private static void finishedRecross(){
        Sprint sprint=ready();
        for(int i=1;i<=200;i++)sample(sprint,i*.1,Math.min(i,120));
        check(sprint.phase==Sprint.Phase.FINISHED,"Fixture must finish 400m");
        int attempt=sprint.attempt;
        double hundred=sprint.hundred,metres=sprint.metres,elapsed=sprint.elapsed,exit=sprint.exitKmh;
        sample(sprint,20.1,99);sample(sprint,20.21,99);sample(sprint,20.3,101);
        check(sprint.attempt==attempt,"Rolling restart must retain standing attempt");
        check(sprint.phase==Sprint.Phase.FINISHED,"Rolling restart must retain standing finish");
        near(sprint.hundred,hundred,"Rolling restart must retain 0-100");
        near(sprint.metres,metres,"Rolling restart must retain 400m distance");
        near(sprint.elapsed,elapsed,"Rolling restart must retain 400m time");
        near(sprint.exitKmh,exit,"Rolling restart must retain finish speed");
        check(sprint.rolling(),"Fresh recross should independently restart 100-200");
    }

    private static void gapRecross(){
        Sprint sprint=hundred();
        int attempt=sprint.attempt;
        double hundred=sprint.hundred,metres=sprint.metres,elapsed=sprint.elapsed;
        sprint.expire(ns(11.6));
        check(sprint.recovering() && Double.isNaN(sprint.kmh),"Freeze until the second boundary arrives");
        near(sprint.metres,metres,"Silence cannot add distance");
        near(sprint.elapsed,elapsed,"Silence cannot add time");
        sample(sprint,11.7,90);sample(sprint,11.8,101);
        check(sprint.phase==Sprint.Phase.STOPPED,"Do not bridge a large change or a threshold");
        check(sprint.attempt==attempt,"Rolling recross after gap must retain standing attempt");
        near(sprint.hundred,hundred,"Rolling recross after gap must retain 0-100");
        near(sprint.metres,metres,"No standing distance may be invented across speed gap");
        near(sprint.elapsed,elapsed,"Stopped standing clock must not resume across speed gap");
        check(sprint.rolling(),"Two fresh samples should allow a new independent rolling start");
    }

    private static void sparseStart(double first,double next){
        Sprint sprint=ready();
        sprint.expire(ns(5));
        check(sprint.quietZero,"Fixture must have only an old parked zero");
        sample(sprint,5.1,first);
        check(sprint.phase==Sprint.Phase.RUNNING && sprint.estimated,
                "First fresh positive sample must start an explicitly estimated run at "+first);
        near(sprint.elapsed,0,"No elapsed time may be invented before first fresh motion");
        near(sprint.metres,0,"No distance may be invented from the old zero");
        sample(sprint,5.2,next);
        near(sprint.elapsed,.1,"Estimated clock must start at first fresh positive sample");
        near(sprint.metres,(first+next)*.1/7.2,"Only the observed fresh interval may add distance");
        check(sprint.attempt==1 && sprint.estimated,"Estimated start should remain one attempt");
    }

    private static void prerequisiteLoss(boolean gear){
        Sprint sprint=hundred();
        int attempt=sprint.attempt;
        double hundred=sprint.hundred,metres=sprint.metres,elapsed=sprint.elapsed;
        if(gear)sprint.gear(-1);else sprint.validity(false);
        check(sprint.phase==Sprint.Phase.STOPPED,"Explicit invalid prerequisites stop measurement immediately");
        for(int i=1;i<=6;i++){
            double time=11+i*.1;
            sample(sprint,time,110+i);
            sprint.expire(ns(time));
            near(sprint.kmh,110+i,"Fresh speed HUD must survive missing "+(gear?"GEAR":"VALID"));
            check(sprint.phase==Sprint.Phase.STOPPED,
                    "Fresh HUD cannot restart a measurement through known-invalid prerequisites");
        }
        check(sprint.phase==Sprint.Phase.STOPPED,"Missing prerequisite must keep measurement interrupted");
        check(sprint.attempt==attempt,"Prerequisite failure must retain standing attempt");
        near(sprint.hundred,hundred,"Prerequisite failure must retain completed 0-100");
        near(sprint.metres,metres,"Invalid measurement interval must not invent distance");
        near(sprint.elapsed,elapsed,"Invalid measurement interval must not advance standing clock");
        check(!sprint.blocked().isEmpty(),"Prerequisite failure must remain visible alongside fresh HUD");
    }

    private static void sparseHigh(){
        Sprint sprint=ready();
        sprint.expire(ns(5));
        sample(sprint,5.1,120);
        check(sprint.estimated && sprint.measuring(),"An observed moving start is explicitly approximate");
        check(!sprint.hundredEligible,"An already passed 0-100 cannot be reconstructed");
        sample(sprint,5.2,90);sample(sprint,5.3,101);
        near(sprint.hundred,0,"Recrossing 100 cannot reconstruct the missed standing split");
        check(sprint.rolling(),"A fresh rolling crossing is still measurable");
    }

    private static void independentRolling(){
        Sprint sprint=ready();
        for(int i=1;i<=200;i++)sample(sprint,i*.1,i*1.1);
        check(sprint.twoHundred>0,"Fixture completes rolling split");
        double completed=sprint.twoHundred;
        sample(sprint,20.1,0);sample(sprint,20.21,0);sample(sprint,20.32,0);
        sample(sprint,20.42,10);
        check(sprint.attempt==2 && sprint.phase==Sprint.Phase.RUNNING,"A new standing start replaces only standing");
        near(sprint.twoHundred,completed,"Completed rolling persists until the next rolling start");
        int standing=sprint.attempt,rolling=sprint.rollingAttempt;
        sample(sprint,20.52,110);
        check(sprint.rollingAttempt==rolling+1 && sprint.attempt==standing,"Rolling has its own lifecycle");
        near(sprint.twoHundred,0,"Only a new rolling attempt clears its previous result");
    }

    private static void hudBoundary(){
        for(boolean gear:new boolean[]{false,true}){
            Sprint sprint=hundred();
            if(gear)sprint.gear(-1);else sprint.validity(false);
            sample(sprint,11.5,120);sprint.expire(ns(11.5));
            check(sprint.phase==Sprint.Phase.STOPPED,"Known invalidity never gets speed-only grace");
            sprint.missed("one malformed speed",ns(11.501));
            check(sprint.phase==Sprint.Phase.STOPPED,"Malformed speed cannot resume interrupted measurement");
            near(sprint.kmh,120,"A malformed event cannot hide a still fresh accepted speed");
            sprint.expire(ns(12.001));
            check(Double.isNaN(sprint.kmh),"HUD also expires when its own fresh samples stop");
        }
        Sprint speedOnly=hundred();
        speedOnly.expire(ns(11.5));
        check(speedOnly.phase==Sprint.Phase.RUNNING,"500ms inclusive remains allowed for missing speed alone");
        speedOnly.expire(ns(11.500000001));
        check(speedOnly.recovering() && Double.isNaN(speedOnly.kmh),"HUD expires strictly beyond 500ms");
        speedOnly.expire(ns(12.000000001));
        check(speedOnly.phase==Sprint.Phase.STOPPED && !speedOnly.recovering(),"No indefinite waiting for speed");
    }

    private static void missedStart(){
        Sprint sprint=new Sprint(()->{});
        sprint.resetFeed("wait","valid");
        sprint.sample(ns(0),ns(5),0);
        sample(sprint,5.1,4);
        sprint.gear(3);sprint.validity(true);sample(sprint,5.2,8);
        check(!sprint.measuring() && sprint.attempt==0,"Missing prerequisites cannot reconstruct motion start");
        near(sprint.kmh,8,"Missed start does not hide live speed");
        check(sprint.reason.contains("Начало движения пропущено"),"Missed start needs an actionable explanation");
        sample(sprint,5.3,0);sample(sprint,5.41,0);sample(sprint,5.5,4);
        check(sprint.measuring() && !sprint.estimated,"A fresh confirmed stop permits an exact new attempt");
        check(sprint.reason.isEmpty(),"New start clears the old missed-start explanation");
    }

    private static void run(String name){
        switch(name){
            case "finishedRecross":finishedRecross();break;
            case "gapRecross":gapRecross();break;
            case "sparse4":sparseStart(4,8);break;
            case "sparse30":sparseStart(30,40);break;
            case "missingGear":prerequisiteLoss(true);break;
            case "missingValid":prerequisiteLoss(false);break;
            case "sparseHigh":sparseHigh();break;
            case "independentRolling":independentRolling();break;
            case "hudBoundary":hudBoundary();break;
            case "missedStart":missedStart();break;
            default:throw new IllegalArgumentException("Unknown regression: "+name);
        }
        System.out.println("OK "+name);
    }
    public static void main(String[] args){
        if(args.length==0 || "all".equals(args[0])){
            for(String name:new String[]{"finishedRecross","gapRecross","sparse4","sparse30","missingGear","missingValid",
                    "sparseHigh","independentRolling","hudBoundary","missedStart"})run(name);
        }else run(args[0]);
    }
}
