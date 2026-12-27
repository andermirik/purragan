package dev.univ.nyanplay;

// Values from the dashboard switch, not the separate OEM "remember" checkbox.
final class IsgPolicy {
    static final int NONE=0, OFF=1, ON=2;
    private int choice;
    private boolean mismatch, issued;
    private long sentAt=-1;
    private final long[] changes=new long[3];
    private int count;

    enum State { IDLE, POWER, UNKNOWN, CHECK, APPLY, WAIT, CONFIRMED, UNCONFIRMED, CONFLICT }

    void interrupted() {mismatch=false;}

    State observe(int wanted,int ignition,int raw,long now) {
        if(wanted!=choice) {
            choice=wanted;
            mismatch=issued=false;
        }
        if(wanted!=OFF && wanted!=ON)return State.IDLE;
        if(ignition!=4) {
            interrupted();
            // Only confirmed ignition off, not a lost connection, ends a session.
            if(ignition==1 || ignition==2){issued=false;count=0;}
            return ignition<1 || ignition>5?State.UNKNOWN:State.POWER;
        }
        if(raw!=ON && raw!=OFF){interrupted();return State.UNKNOWN;}
        if(raw==wanted){
            issued=mismatch=false;
            return State.CONFIRMED;
        }
        if(issued){
            if(now-sentAt<5000)return State.WAIT;
            if(now-sentAt<15000)return State.UNCONFIRMED;
            issued=false;
        }
        // Don't fight another controller that keeps toggling the setting.
        if(count==changes.length && now-changes[0]<60000)return State.CONFLICT;
        if(!mismatch){mismatch=true;return State.CHECK;}
        mismatch=false;
        return State.APPLY;
    }

    void sent(long now) {
        issued=true;
        sentAt=now;
        if(count==changes.length){
            count--;
            System.arraycopy(changes,1,changes,0,count);
        }
        changes[count++]=now;
    }
}
