package dev.univ.nyanplay;

/** Display-only filter. Nothing here is an input to Sprint or the vehicle. Times in ms. */
final class SprintReadout {
    private static final long WARNING_DELAY=700, HOLD=200;
    private long faultSince=-1,missingSince=-1,started,duration;
    private double from,target=Double.NaN;
    boolean warning,moving,lastZero,rollingSeen;
    private long scoresAfter;

    // Use real crossing time for the measurement. Don't announce a rolling
    // attempt for every transient 99 / 100 transition at cruising speed.
    static boolean showRolling(Sprint run){
        return run.rolling() && !run.rollingPending && run.rollingPeak>=Sprint.ROLLING_DISPLAY_KMH;
    }

    boolean canShowScores(Sprint run,long now){
        boolean visible=showRolling(run);
        if(visible || run.twoHundred>0)rollingSeen=true;
        if(visible)scoresAfter=now+350;
        if(run.phase==Sprint.Phase.RUNNING || visible || now<scoresAfter)return false;
        return run.attempt>0 || rollingSeen || (run.missedStart && (run.quietZero || run.kmh==0));
    }
    // Keep a labelled last value across a sparse sequence of unchanged zeros.
    void rest(Sprint run){
        if(run.quietZero)lastZero=true;
        else if(run.kmh!=0)lastZero=false;
    }
    int tenths=-1;

    void update(long now,double value,boolean retry){
        if(!retry)faultSince=-1;
        else if(faultSince<0)faultSince=now;
        warning=retry && now-faultSince>=WARNING_DELAY;

        if(!Double.isFinite(value)){
            if(missingSince<0)missingSince=now;
            // Do not continue acceleration when the input disappears.
            moving=false;
            target=Double.NaN;
            if(now-missingSince>=HOLD)tenths=-1;
            return;
        }
        missingSince=-1;
        double current=moving?from+(target-from)*Math.min(1.,(now-started)/(double)duration):target;
        if(value!=target){
            // Follow sparse integer readings as well as a faster feed. Never extrapolate.
            duration=Math.max(80,Math.min(220,now-started));
            started=now;
            target=value;
            if(!Double.isFinite(current) || value==0)current=target;
            from=current;
        }
        tenths=(int)Math.round(current*10);
        moving=current!=target && now-started<duration;
    }
}
