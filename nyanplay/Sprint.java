package dev.univ.nyanplay;

/** Independent standing-start and rolling clocks, both on the vehicle sample time base. */
final class Sprint {
    enum Phase { IDLE, RUNNING, STOPPED, FINISHED }
    static final long GAP=500_000_000L;
    private static final long CONFIRM_DROP=100_000_000L;
    Phase phase=Phase.IDLE;
    double kmh=Double.NaN,elapsed,metres,hundred,exitKmh,rollingTime,twoHundred;
    String reason="",speedIssue="Ждём скорость ГУ",gearIssue="Нет данных о передаче",validIssue="Ждём подтверждения скорости";
    private long last,zeroSince,start,candidate;
    private long pendingDrop;
    private double dropSpeed;
    private double previous=Double.NaN,creep,rollingStart;
    private boolean gearMissing=true,reverse,invalid,moved,estimatedCandidate;
    private boolean initialSpeed;
    boolean quietZero,estimated;
    boolean fromRoll;
    int attempt,launchSwitch,switchReading;
    private int candidateSwitch;
    private final Runnable changed;
    Sprint(Runnable changed){this.changed=changed;}


    boolean retry(){return (!quietZero && Double.isNaN(kmh)) || !validIssue.isEmpty() || gearMissing;}
    boolean rolling(){return rollingStart>0;}
    boolean measuring(){return phase==Phase.RUNNING || rolling();}
    boolean stationary(){
        return zeroSince!=0 && (!moved || last-zeroSince>=CONFIRM_DROP) && blocked().isEmpty();
    }
    boolean ready(){return kmh==0 && stationary();}
    boolean starting(){return candidate!=0;}
    void resetFeed(String why,String waiting){
        unavailable(why);
        gear(-1);
        validIssue=waiting;
        invalid=moved=false;
        initialSpeed=true;
        last=0;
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
        zeroSince=candidate=pendingDrop=0;
        initialSpeed=quietZero=estimatedCandidate=false;
        previous=Double.NaN;
        rollingStart=0;
        if(twoHundred==0)rollingTime=0;
    }

    void unavailable(String why){
        stop(why);
        speedIssue=why;
        kmh=Double.NaN;
    }

    // A bad event must never move last forward. Only a fresh, accepted pair
    // can bridge a hole. expire() also runs when the source goes silent.
    void missed(String why,long now){
        if(!measuring() && (stationary() || starting()) && now-last<=GAP){
            kmh=Double.NaN;
            return;
        }
        if(!measuring() || now-last>GAP)unavailable(why);
    }

    void expire(long now){
        if(now-last<=GAP || (Double.isNaN(kmh) && zeroSince==0 && !starting()))return;
        if(ready() && !measuring()){
            // Some feeds only send changes at rest. Do not claim a fresh speed
            // or count the time since that zero towards the next sprint.
            quietZero=true;
            previous=kmh=Double.NaN;
            zeroSince=0;
            return;
        }
        unavailable("Пропал сигнал скорости");
    }

    void gear(int code){
        // C281 gear-shift vector, not the Android GEAR_SELECTION bitmask.
        reverse=code==1;
        gearMissing=code<0 || code>=14;
        gearIssue=code==1?"Задний ход":gearMissing?"Нет данных о передаче":
                code<3?"Нет передней передачи":"";
        if(!gearIssue.isEmpty() && !(gearMissing && measuring())){
            if(!reverse && !gearMissing && zeroSince!=0 && !measuring())return;
            stop(gearIssue);
        }
    }

    void validity(boolean valid){
        invalid=!valid;
        validIssue=valid?"":"ГУ не подтверждает скорость";
        if(!valid && !measuring())stop(validIssue);
    }

    private void begin(boolean rollingOnly){
        attempt++;
        fromRoll=rollingOnly;
        estimated=!rollingOnly && estimatedCandidate;
        phase=rollingOnly?Phase.IDLE:Phase.RUNNING;
        launchSwitch=rollingOnly?switchReading:candidateSwitch;
        elapsed=metres=hundred=exitKmh=rollingTime=twoHundred=rollingStart=0;
        reason="";
    }

    // C281 consumers use the raw 0..320 scale. Keep OEM units at the input boundary.
    void sample(long time,long now,double speed){
        // An on-change property can deliver an old parked value once at
        // subscription. It is never a measured start or a current speed.
        boolean first=initialSpeed;
        initialSpeed=false;
        if(first && time>0 && now-time>GAP && speed==0 && !reverse && !invalid){
            last=time;
            speedIssue="";
            quietZero=true;
            return;
        }
        if(time>0 && time<=Math.max(last,pendingDrop))return;
        if(time<=0 || time>now || now-time>GAP){missed("Нет свежих данных скорости",now);return;}
        if(!Double.isFinite(speed) || speed<0 || speed>320){missed("Некорректная скорость",now);return;}
        if(time-last>GAP && last!=0 && !quietZero)expire(time);
        if(quietZero){
            quietZero=false;
            if(speed>0 && speed<=3 && blocked().isEmpty()){
                candidate=time;
                estimatedCandidate=true;
                candidateSwitch=switchReading;
                creep=0;
                last=time;
                previous=kmh=speed;
                moved=true;
                if(speed>=3){
                    begin(false);
                    start=candidate;
                    candidate=0;
                    changed.run();
                }
                return;
            }
        }
        if(measuring() && (gearMissing || !validIssue.isEmpty()))return;

        // Confirm a drop over time, including on high-rate feeds. Keep the
        // original timestamp if real, otherwise bridge from the last good point.
        if(pendingDrop!=0){
            boolean sustained=dropSpeed==0 ? speed==0 : speed<100;
            if(sustained && time-pendingDrop<CONFIRM_DROP && time-last<GAP)return;
            long at=pendingDrop;
            pendingDrop=0;
            if(sustained)accept(at,dropSpeed);
        }
        if((phase==Phase.RUNNING && speed==0) || (rolling() && speed<100)){
            pendingDrop=time;
            dropSpeed=speed;
            return;
        }
        accept(time,speed);
    }

    private void accept(long time,double speed){
        long prevTime=last;
        double prev=previous;
        boolean wasStill=stationary();
        last=time;
        kmh=speed;
        speedIssue="";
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
            begin(false);
            start=candidate;
            candidate=0;
            metres=creep;
        }

        // Do not truncate this interval at 400 m. A rolling split can outlive that finish.
        if(prev<100 && speed>=100){
            if(phase!=Phase.RUNNING)begin(true);
            rollingStart=prevTime*1e-9+dt*(100-prev)/(speed-prev);
            rollingTime=twoHundred=0;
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
        if(hundred==0 && prev<100 && speed>=100){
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
