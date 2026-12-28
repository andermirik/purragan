package dev.univ.nyanplay;

/** Independent standing-start and rolling clocks, both on the vehicle sample time base. */
final class Sprint {
    enum Phase { IDLE, RUNNING, STOPPED, FINISHED }
    static final long GAP=500_000_000L;
    private static final long CONFIRM_REST=100_000_000L;
    Phase phase=Phase.IDLE;
    double kmh=Double.NaN,elapsed,metres,hundred,exitKmh,rollingTime,twoHundred;
    String reason="",speedIssue="Ждём скорость ГУ",gearIssue="Нет данных о передаче",validIssue="Ждём подтверждения скорости";
    // HUD freshness and measurement continuity are different: a missing gear
    // must not hide an otherwise fresh speed or extend a valid measurement.
    private long speedTime,last,zeroSince,start,candidate;
    // Separate from the HUD hold and the standing-start timer. A quiet zero or
    // an untrusted sample must never authorize an automatic switch request.
    private volatile long zeroExpiry;
    private volatile boolean launchBlocked=true;
    private volatile int departure;
    int departure(){return departure;}
    boolean launchStopped(long now){
        long limit=zeroExpiry;
        return !launchBlocked && limit>0 && now>=limit-GAP && now<=limit;
    }
    private void updateBlock(){
        launchBlocked=gearMissing||reverse||invalid||!validIssue.isEmpty();
    }
    private double previous=Double.NaN,creep,rollingStart;
    private boolean gearMissing=true,reverse,invalid,moved,estimatedCandidate;
    private boolean initialSpeed;
    boolean quietZero,estimated,hundredEligible=true;
    boolean fromRoll;
    int attempt,rollingAttempt,launchSwitch,switchReading;
    private int candidateSwitch;
    private final Runnable changed;
    Sprint(Runnable changed){this.changed=changed;}


    boolean retry(){return (!quietZero && Double.isNaN(kmh)) || !validIssue.isEmpty() || gearMissing;}
    boolean rolling(){return rollingStart>0;}
    boolean measuring(){return phase==Phase.RUNNING || rolling();}
    boolean stationary(){
        return zeroSince!=0 && (!moved || last-zeroSince>=CONFIRM_REST) && blocked().isEmpty();
    }
    boolean ready(){return kmh==0 && stationary();}
    boolean starting(){return candidate!=0;}
    void resetFeed(String why,String waiting){
        zeroExpiry=0;launchBlocked=true;
        unavailable(why);
        if(!gearMissing)departure++;
        gearMissing=true;reverse=false;gearIssue="Нет данных о передаче";
        validIssue=waiting;
        invalid=moved=false;
        initialSpeed=true;
        speedTime=last=0;
    }
    String blocked(){
        if(!speedIssue.isEmpty())return speedIssue;
        if(!validIssue.isEmpty())return validIssue;
        return gearIssue;
    }

    void stop(String why){
        if(measuring()){
            if(phase==Phase.RUNNING)phase=Phase.STOPPED;
            reason=why;
        }
        zeroSince=candidate=0;
        initialSpeed=quietZero=estimatedCandidate=false;
        previous=Double.NaN;
        rollingStart=0;
        if(twoHundred==0)rollingTime=0;
    }

    void unavailable(String why){
        zeroExpiry=0;
        stop(why);
        speedIssue=why;
        kmh=Double.NaN;
    }

    // A bad event must never move last forward. Only a fresh, accepted pair
    // can bridge a hole. expire() also runs when the source goes silent.
    void missed(String why,long now){
        zeroExpiry=0;departure++;
        if(measuring())expire(now);
        if(!measuring() && (stationary() || starting()) && now-last<=GAP){
            kmh=Double.NaN;
            return;
        }
        if(Double.isFinite(kmh) && now-speedTime<=GAP)return;
        // An error callback is not the first usable property value.
        boolean opening=initialSpeed;
        unavailable(why);
        initialSpeed=opening;
    }

    void expire(long now){
        if(measuring() && now-last>GAP){
            String why=!validIssue.isEmpty()?validIssue:!gearIssue.isEmpty()?gearIssue:"Нет свежих данных скорости";
            stop(why);
        }
        if(now-speedTime<=GAP || (Double.isNaN(kmh) && zeroSince==0 && !starting()))return;
        if(ready() && !measuring()){
            // Some feeds only send changes at rest. Do not claim a fresh speed
            // or count the time since that zero towards the next sprint.
            quietZero=true;
            previous=kmh=Double.NaN;
            zeroSince=0;
            return;
        }
        unavailable("Нет свежих данных скорости");
    }

    void gear(int code){
        // C281 gear-shift vector, not the Android GEAR_SELECTION bitmask.
        reverse=code==1;
        gearMissing=code<0 || code>=14;
        updateBlock();
        if(reverse||gearMissing){zeroExpiry=0;departure++;}
        gearIssue=code==1?"Задний ход":gearMissing?"Нет данных о передаче":
                code<3?"Нет передней передачи":"";
        if(!gearIssue.isEmpty()){
            if(!reverse && !gearMissing && zeroSince!=0 && !measuring())return;
            boolean opening=initialSpeed;
            stop(gearIssue);
            initialSpeed=opening;
        }
    }

    void validity(boolean valid){
        invalid=!valid;
        validIssue=valid?"":"ГУ не подтверждает скорость";
        updateBlock();
        if(!valid){
            zeroExpiry=0;departure++;
            boolean opening=initialSpeed;
            stop(validIssue);
            initialSpeed=opening;
        }
    }

    private void begin(double firstSpeed){
        attempt++;
        fromRoll=false;
        estimated=estimatedCandidate;
        hundredEligible=!estimated || firstSpeed<100;
        phase=Phase.RUNNING;
        launchSwitch=candidateSwitch;
        elapsed=metres=hundred=exitKmh=0;
        reason="";
    }

    private void beginRolling(){
        rollingAttempt++;
        fromRoll=attempt==0;
        rollingTime=twoHundred=0;
    }

    // C281 consumers use the raw 0..320 scale. Keep OEM units at the input boundary.
    void sample(long time,long now,double speed){
        // An on-change property can deliver an old parked value once at
        // subscription. It is never a measured start or a current speed.
        boolean first=initialSpeed;
        if(first && time>0 && now-time>GAP && speed==0 && !reverse && !invalid){
            initialSpeed=false;
            speedTime=last=time;
            speedIssue="";
            quietZero=true;
            return;
        }
        if(time>0 && time<=speedTime)return;
        if(time<=0 || time>now || now-time>GAP){missed("Нет свежих данных скорости",now);return;}
        if(!Double.isFinite(speed) || speed<0 || speed>320){missed("Некорректная скорость",now);return;}
        initialSpeed=false;
        if(time-last>GAP && last!=0 && !quietZero)expire(time);
        zeroExpiry=speed==0?time+GAP:0;
        if(speed>0)departure++;
        speedTime=time;
        kmh=speed;
        speedIssue="";
        if(quietZero){
            quietZero=false;
            if(speed>0 && blocked().isEmpty()){
                candidate=time;
                estimatedCandidate=true;
                candidateSwitch=switchReading;
                creep=0;
                last=time;
                previous=kmh=speed;
                moved=true;
                if(speed>=3){
                    begin(speed);
                    start=candidate;
                    candidate=0;
                    changed.run();
                }
                return;
            }
            if(speed>0)reason="Начало движения пропущено · нужна остановка";
        }
        // Available boundary samples are evidence, not presumed glitches.
        // Integrate the final valid interval before ending the affected clock.
        accept(time,speed);
    }

    private void accept(long time,double speed){
        long prevTime=last;
        double prev=previous;
        boolean wasStill=stationary();
        boolean hadStart=zeroSince!=0 || candidate!=0;
        last=time;
        // The three initial properties can arrive in any order. Keep a fresh
        // zero while waiting, but require forward gear and VALID before motion.
        if(speed==0 && !reverse && !invalid){
            if(zeroSince==0)zeroSince=time;
            candidate=0;
            previous=0;
        }else{
            zeroSince=0;
            if(speed>0)moved=true;
            previous=speed;
        }
        if(!blocked().isEmpty()){
            if(speed>0 && hadStart && !measuring())reason="Начало движения пропущено · нужна остановка";
            if(zeroSince==0)previous=Double.NaN;
            return;
        }
        if(Double.isNaN(prev))return;
        double dt=(time-prevTime)*1e-9;
        double interval=(prev+speed)*dt/7.2;
        if(prev==0 && speed>0 && wasStill){
            candidate=prevTime;
            estimatedCandidate=false;
            candidateSwitch=switchReading;
            creep=0;
        }
        if(candidate!=0){
            // Preserve the last result during a small nudge. Count all motion from zero.
            if(speed<3){
                creep+=interval;
                if(creep>=400)candidate=0;
                return;
            }
            begin(prev);
            start=candidate;
            candidate=0;
            metres=creep;
        }

        // Do not truncate this interval at 400 m. A rolling split can outlive that finish.
        if(prev<100 && speed>=100){
            beginRolling();
            rollingStart=prevTime*1e-9+dt*(100-prev)/(speed-prev);
        }
        if(rolling()){
            if(speed<100){
                rollingTime=rollingStart=0;
                if(fromRoll)reason="Скорость ниже 100 км/ч";
            }else if(speed>=200){
                twoHundred=prevTime*1e-9+dt*(200-prev)/(speed-prev)-rollingStart;
                rollingTime=twoHundred;
                rollingStart=0;
            }else rollingTime=time*1e-9-rollingStart;
        }
        if(phase!=Phase.RUNNING){changed.run();return;}
        double from=(prevTime-start)*1e-9;
        double portion=1;
        if(metres+interval>=400){
            // Exact distance crossing with linear velocity between the two samples.
            double remaining=(400-metres)*3.6/dt;
            portion=2*remaining/(prev+Math.sqrt(Math.max(0,prev*prev+2*(speed-prev)*remaining)));
            portion=Math.min(1,portion);
        }
        if(hundredEligible && hundred==0 && prev<100 && speed>=100){
            double crossing=(100-prev)/(speed-prev);
            if(crossing<=portion)hundred=from+dt*crossing;
        }
        elapsed=from+dt*portion;
        metres+=interval;
        if(metres>=400){
            metres=400;
            exitKmh=prev+(speed-prev)*portion;
            phase=Phase.FINISHED;
        }else if(speed==0){
            phase=Phase.STOPPED;
            reason="Машина остановилась";
        }
        changed.run();
    }
}
