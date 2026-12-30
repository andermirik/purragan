package dev.univ.nyanplay;

/** Only the accessibility key callback can create a session. Main thread except valid(). */
final class VoiceControl {
    enum Event { PASS, CONSUME, VERIFY, START, CANCEL }
    static final int VOICE=231;
    private boolean down,checking,armed;
    private volatile long generation;
    private volatile boolean inSession;

    void prepare(boolean needsKey){
        stop();
        checking=needsKey;
        armed=!needsKey;
    }

    void stop(){
        cancel();
        checking=armed=down=false;
    }

    void cancel(){
        inSession=false;
        generation++;
    }

    boolean active(){return inSession;}
    long ticket(){return generation;}
    boolean valid(long ticket){return inSession && ticket==generation;}

    Event key(int code,int action,int repeat){
        if(code!=VOICE || (!armed && !checking && !down))return Event.PASS;
        if(action==1){down=false;return Event.CONSUME;}
        if(action!=0 || repeat!=0 || down)return Event.CONSUME;
        down=true;
        if(checking){
            checking=false;
            return Event.VERIFY;
        }
        if(inSession){
            cancel();
            return Event.CANCEL;
        }
        generation++;
        inSession=true;
        return Event.START;
    }
}
