package dev.univ.nyanplay;

/** Independent standing-start and rolling clocks, both on the vehicle sample time base. */
final class Sprint {
    enum Phase { IDLE, RUNNING, STOPPED, FINISHED }
    static final long GAP=500_000_000L;
    // One extra sample window is for near-constant motion only. It never
    // extends HUD freshness, a parking indication or permission to write LC.
    private static final long RECOVERY_LIMIT=2*GAP;
    private static final double STEADY_DELTA_KMH=3;
    private static final double FINISH_EPSILON_M=1e-9;
    private static final long CONFIRM_REST=100_000_000L;
    private static final int START_KMH=3;
    static final int ROLLING_DISPLAY_KMH=102;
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
    // A selector crossing R/N can lose the last zero. Remember only evidence
    // of parking, never a timestamp, speed or permission to operate LC.
    private boolean inPark,parkedDeparture;
    private void noteParking(){
        if(inPark && !gearMissing && validIssue.isEmpty() && speedIssue.isEmpty()
                && (quietZero || (zeroSince!=0 && kmh==0)))parkedDeparture=true;
    }
    boolean quietZero,estimated,hundredEligible=true;
    boolean lateStart,rollingEstimated,missedStart,gapRecovered;
    String missedReason="";
    private boolean exactHundred,lostAnchor,badSpeed;
    private long pendingGap,candidateGap;
    long maxGapMs;
    int gaps;
    boolean fromRoll,standaloneRolling,rollingPending;
    double rollingPeak;
    String rollingReason="";
    int attempt,rollingAttempt,launchSwitch,switchReading;
    private int candidateSwitch;
    private final Runnable changed;
    Sprint(Runnable changed){this.changed=changed;}


    boolean retry(){return (!quietZero && !recovering() && Double.isNaN(kmh)) || !validIssue.isEmpty() || gearMissing;}
    boolean recovering(){return pendingGap!=0;}
    boolean hundredEstimated(){return estimated && !exactHundred;}
    boolean rolling(){return rollingStart>0;}
    boolean measuring(){return phase==Phase.RUNNING || rolling();}
    boolean stationary(){
        return zeroSince!=0 && (!moved || last-zeroSince>=CONFIRM_REST) && blocked().isEmpty();
    }
    boolean ready(){return kmh==0 && stationary();}
    // Stable presentation while the OEM feed is quiet or confirming a new zero.
    // Never used for timing, eligibility or the automatic LC switch.
    boolean atRestDisplay(){return blocked().isEmpty() && (quietZero || zeroSince!=0 || starting());}
    boolean starting(){return candidate!=0;}
    private boolean tentative(){return starting() || rollingPending;}
    void resetFeed(String why,String waiting){
        zeroExpiry=0;launchBlocked=true;
        unavailable(why);
        if(!gearMissing)departure++;
        gearMissing=true;reverse=false;gearIssue="Нет данных о передаче";
        validIssue=waiting;
        inPark=parkedDeparture=false;
        invalid=moved=lostAnchor=false;
        initialSpeed=true;
        speedTime=last=0;
    }
    String blocked(){
        if(!speedIssue.isEmpty())return speedIssue;
        if(!validIssue.isEmpty())return validIssue;
        return gearIssue;
    }

    void stop(String why){
        if(recovering() && measuring() && !rollingPending)recordGap(pendingGap);
        pendingGap=0;
        if(!measuring() && (quietZero || zeroSince!=0 || starting()))lostAnchor=true;
        if(measuring() && !rollingPending){
            if(rolling())rollingReason=why;
            if(phase==Phase.RUNNING || fromRoll)reason=why;
            if(phase==Phase.RUNNING)phase=Phase.STOPPED;
        }
        zeroSince=candidate=0;
        initialSpeed=quietZero=estimatedCandidate=false;
        previous=Double.NaN;
        rollingStart=0;
        rollingPending=false;
        rollingTime=twoHundred;
    }

    void unavailable(String why){
        parkedDeparture=false;
        zeroExpiry=0;
        stop(why);
        speedIssue=why;
        kmh=Double.NaN;
    }

    // A bad event must never move last forward. Only a fresh, accepted pair
    // can bridge a hole. expire() also runs when the source goes silent.
    void missed(String why,long now){
        parkedDeparture=false;
        zeroExpiry=0;departure++;
        if(measuring() || starting()){
            // Malformed packets may still be skipped between two normal
            // samples. Never grant the extra window across an actual error.
            badSpeed=true;
            expire(now);
        }
        if(!measuring() && (zeroSince!=0 || starting()) && now-last<=GAP){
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
        if((measuring() || starting()) && now-last>GAP){
            kmh=Double.NaN;
            pendingGap=now-last;
            boolean firstGap=tentative()?candidateGap<=GAP:gaps==0;
            if(pendingGap<=RECOVERY_LIMIT && !badSpeed && firstGap && blocked().isEmpty())return;
            boolean parkedCrawl=parkedDeparture && starting() && !badSpeed && previous>0 && previous<START_KMH;
            unavailable("Нет свежих данных скорости");
            parkedDeparture=parkedCrawl;
            return;
        }
        if(now-speedTime<=GAP || (Double.isNaN(kmh) && zeroSince==0 && !starting()))return;
        if(zeroSince!=0 && kmh==0 && !measuring()){
            // An on-change feed may stop after the very first zero, including
            // after motion or before the initial GEAR/VALID callbacks. Preserve
            // only the anchor. It is not a current speed or an exact start.
            quietZero=true;
            previous=kmh=Double.NaN;
            zeroSince=0;
            return;
        }
        // An on-change source may stay silent through R/N. Never carry
        // this evidence across an explicit error or an actual reverse move.
        boolean parked=parkedDeparture;
        unavailable("Нет свежих данных скорости");
        parkedDeparture=parked;
    }

    void gear(int code){
        // C281 gear-shift vector, not the Android GEAR_SELECTION bitmask.
        inPark=code==0;
        reverse=code==1;
        gearMissing=code<0 || code>=14;
        if(gearMissing)parkedDeparture=false;
        noteParking();
        updateBlock();
        if(reverse||gearMissing){zeroExpiry=0;departure++;}
        gearIssue=code==1?"Задний ход":gearMissing?"Нет данных о передаче":
                code<3?"Нет передней передачи":"";
        if(!gearIssue.isEmpty()){
            if(!reverse && !gearMissing && (zeroSince!=0 || quietZero) && !measuring())return;
            boolean opening=initialSpeed;
            stop(gearIssue);
            initialSpeed=opening;
        }
    }

    void validity(boolean valid){
        invalid=!valid;
        validIssue=valid?"":"ГУ не подтверждает скорость";
        updateBlock();
        if(valid)noteParking();
        if(!valid){
            parkedDeparture=false;
            zeroExpiry=0;departure++;
            boolean opening=initialSpeed;
            stop(validIssue);
            initialSpeed=opening;
        }
    }

    private void begin(double firstSpeed){
        attempt++;
        fromRoll=standaloneRolling=false;
        lateStart=estimated=estimatedCandidate;
        exactHundred=false;
        commitCandidateGap();
        estimated|=gapRecovered;
        missedStart=false;
        missedReason="";
        hundredEligible=!estimated || firstSpeed<100;
        phase=Phase.RUNNING;
        launchSwitch=candidateSwitch;
        elapsed=metres=hundred=exitKmh=0;
        reason="";
    }

    private void beginRolling(){
        rollingAttempt++;
        fromRoll=attempt==0;
        standaloneRolling=phase!=Phase.RUNNING;
        rollingPeak=0;
        rollingReason="";
        rollingEstimated=false;
        if(standaloneRolling){
            commitCandidateGap();
            rollingEstimated=gapRecovered;
            missedStart=false;
            missedReason="";
            if(fromRoll)reason="";
        }
        rollingTime=twoHundred=0;
    }

    private void commitCandidateGap(){
        gapRecovered=candidateGap>GAP;
        gaps=gapRecovered?1:0;
        maxGapMs=candidateGap/1_000_000L;
    }

    private void recordGap(long nanos){
        pendingGap=0;
        gaps++;
        maxGapMs=Math.max(maxGapMs,nanos/1_000_000L);
    }

    private static boolean crosses(double a,double b,int split){
        return (a<split)!=(b<split);
    }

    private void resumeGap(long interval,double speed){
        // A delayed but in-order event can still be within the exact interval.
        if(interval<=GAP){pendingGap=0;return;}
        if(tentative())pendingGap=0;
        else recordGap(interval);
        if(speed<=0 || Math.abs(speed-previous)>STEADY_DELTA_KMH
                || crosses(previous,speed,100) || crosses(previous,speed,200)){
            stop("Разрыв данных скорости");
            return;
        }
        // Keep a tentative start's gap separate from the previous result
        // until accept() commits the new attempt.
        if(tentative())return;
        gapRecovered=true;
        if(phase==Phase.RUNNING)estimated=true;
        if(rolling())rollingEstimated=true;
    }

    private void missedStart(String why){
        missedStart=true;
        missedReason=why;
        if(phase==Phase.IDLE)reason=why;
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
            noteParking();
            return;
        }
        // HAL may change the validity of the last value without advancing its timestamp.
        boolean validSpeed=Double.isFinite(speed) && speed>=0 && speed<=320;
        if(time>0 && (time<speedTime || (time==speedTime && validSpeed)))return;
        if(time<=0 || time>now || now-time>GAP){missed("Нет свежих данных скорости",now);return;}
        if(!validSpeed){missed("Некорректная скорость",now);return;}
        initialSpeed=false;
        if(time-last>GAP && last!=0 && !quietZero)expire(time);
        if(recovering())resumeGap(time-last,speed);
        badSpeed=false;
        zeroExpiry=speed==0?time+GAP:0;
        if(speed>0)departure++;
        speedTime=time;
        kmh=speed;
        speedIssue="";
        if(lostAnchor && speed>0)missedStart("Начало движения пропущено · нужен новый ноль");
        lostAnchor=false;
        // Preserve the original low-speed allowance. Beyond it, reject an
        // unconfirmed zero if the rebound exceeds 1 g plus quantization.
        boolean single=zeroSince!=0 && !stationary();
        boolean departing=parkedDeparture && !reverse && speed>0 && speed<=START_KMH+1
                && blocked().isEmpty() && !measuring() && !starting() && zeroSince==0 && !quietZero;
        if(speed>=START_KMH || (reverse && speed>0))parkedDeparture=false;
        if(departing || quietZero || (speed>0 && single)){
            long since=time-(single?zeroSince:last);
            boolean plausible=since>=CONFIRM_REST && speed<=Math.max(START_KMH,1+9.80665*3.6*(time-last)*1e-9);
            quietZero=false;
            // A second zero after silence confirms rest at the new timestamp.
            if(speed==0)moved=false;
            if(speed>0 && (departing || plausible) && blocked().isEmpty()){
                zeroSince=0;
                candidate=time;
                candidateGap=0;
                estimatedCandidate=true;
                candidateSwitch=switchReading;
                creep=0;
                last=time;
                previous=kmh=speed;
                moved=true;
                if(speed>=START_KMH){
                    begin(speed);
                    start=candidate;
                    candidate=0;
                    changed.run();
                }
                return;
            }
            if(speed>0){
                missedStart(!plausible?"Остановка не подтверждена":"Начало движения пропущено · нужна остановка");
                zeroSince=0;
                previous=Double.NaN; // A rejected zero cannot anchor a 100–200 crossing.
            }
        }
        // Available boundary samples are evidence, not presumed glitches.
        // Integrate the final valid interval before ending the affected clock.
        accept(time,speed);
        if(speed==0)noteParking();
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
            // A nudge from confirmed rest never reached the start threshold.
            if(candidate!=0 && !estimatedCandidate)moved=false;
            if(zeroSince==0)zeroSince=time;
            candidate=0;
            previous=0;
        }else{
            zeroSince=0;
            if(speed>0)moved=true;
            previous=speed;
        }
        if(!blocked().isEmpty()){
            if(speed>0 && hadStart && !measuring())missedStart("Начало движения пропущено · нужна остановка");
            if(zeroSince==0)previous=Double.NaN;
            return;
        }
        if(Double.isNaN(prev))return;
        double dt=(time-prevTime)*1e-9;
        double interval=(prev+speed)*dt/7.2;
        if(prev==0 && speed>0 && wasStill){
            candidate=prevTime;
            candidateGap=0;
            estimatedCandidate=false;
            candidateSwitch=switchReading;
            creep=0;
        }
        if(candidate!=0){
            candidateGap=Math.max(candidateGap,time-prevTime);
            // Preserve the last result during a small nudge. Count all motion from zero.
            if(speed<START_KMH){
                creep+=interval;
                if(creep>=400){candidate=0;parkedDeparture=false;}
                return;
            }
            begin(prev);
            start=candidate;
            candidate=0;
            metres=creep;
        }

        // Do not truncate this interval at 400 m. A rolling split can outlive that finish.
        if(prev<100 && speed>=100){
            rollingStart=prevTime*1e-9+dt*(100-prev)/(speed-prev);
            rollingPending=phase!=Phase.RUNNING;
            if(rollingPending)candidateGap=0;
            else beginRolling();
        }
        // Keep the crossing timestamp, but don't replace the preceding
        // results and diagnostics while cruising on the 100 km/h boundary.
        if(rollingPending){
            if(speed<100){
                rollingPending=false;
                rollingStart=0;
                rollingTime=twoHundred;
                return;
            }
            candidateGap=Math.max(candidateGap,time-prevTime);
            if(speed<ROLLING_DISPLAY_KMH){
                rollingTime=time*1e-9-rollingStart;
                return;
            }
            rollingPending=false;
            beginRolling();
        }
        if(measuring())maxGapMs=Math.max(maxGapMs,(time-prevTime)/1_000_000L);
        if(rolling()){
            rollingPeak=Math.max(rollingPeak,speed);
            if(speed<100){
                rollingTime=rollingStart=0;
                rollingReason="Скорость ниже 100 км/ч";
                if(fromRoll)reason=rollingReason;
            }else if(speed>=200){
                twoHundred=prevTime*1e-9+dt*(200-prev)/(speed-prev)-rollingStart;
                rollingTime=twoHundred;
                rollingStart=0;
            }else rollingTime=time*1e-9-rollingStart;
        }
        if(phase!=Phase.RUNNING){changed.run();return;}
        double from=(prevTime-start)*1e-9;
        double portion=1;
        boolean finish=metres+interval>=400-FINISH_EPSILON_M;
        if(finish && metres+interval>400){
            // Exact distance crossing with linear velocity between the two samples.
            double remaining=(400-metres)*3.6/dt;
            portion=2*remaining/(prev+Math.sqrt(Math.max(0,prev*prev+2*(speed-prev)*remaining)));
            portion=Math.min(1,portion);
        }
        if(hundredEligible && hundred==0 && prev<100 && speed>=100){
            double crossing=(100-prev)/(speed-prev);
            if(crossing<=portion){
                hundred=from+dt*crossing;
                exactHundred=!estimated;
            }
        }
        elapsed=from+dt*portion;
        metres+=interval;
        if(finish){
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
