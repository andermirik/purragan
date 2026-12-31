package dev.univ.nyanplay;

/** Only the accessibility key callback can create a session. Main thread except valid(). */
final class VoiceControl {
    enum Event { PASS, CONSUME, VERIFY, START, CANCEL }
    static final int VOICE=231;
    private boolean down,checking,armed;
    private long pressedAt=-1;
    private volatile long generation;
    private volatile boolean inSession;

    void prepare(boolean needsKey){
        // Arming can complete before the verification press is released.
        cancel();
        checking=needsKey;
        armed=!needsKey;
    }

    void stop(){
        cancel();
        checking=armed=down=false;
        pressedAt=-1;
    }

    void cancel(){
        inSession=false;
        generation++;
    }

    boolean active(){return inSession;}
    long ticket(){return generation;}
    boolean valid(long ticket){return inSession && ticket==generation;}

    Event key(int code,int action,int repeat,long downTime){
        if(code!=VOICE || (!armed && !checking && !down))return Event.PASS;
        if(action==1){
            if(downTime==pressedAt)down=false;
            return Event.CONSUME;
        }
        if(action!=0 || repeat!=0)return Event.CONSUME;
        // A fresh DOWN can cancel even if Android dropped the previous UP.
        // With no timestamp, fall back to the original press/release pair.
        if(downTime>0 ? downTime<=pressedAt : down)return Event.CONSUME;
        pressedAt=downTime;
        down=true;
        if(checking){
            checking=false;
            return Event.VERIFY;
        }
        if(!armed)return Event.CONSUME;
        if(inSession){
            cancel();
            return Event.CANCEL;
        }
        generation++;
        inSession=true;
        return Event.START;
    }
}
