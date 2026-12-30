package dev.univ.nyanplay;
import static dev.univ.nyanplay.VoiceControl.Event.*;

public final class VoiceControlTest {
    public static void main(String[] args){
        VoiceControl c=new VoiceControl();
        assert c.key(231,0,0)==PASS;
        assert !c.active();
        c.prepare(true);
        assert c.key(24,0,0)==PASS && c.key(231,1,0)==CONSUME;
        assert c.key(231,0,1)==CONSUME && !c.active();
        assert c.key(231,0,0)==VERIFY && !c.active();
        assert c.key(231,0,0)==CONSUME;
        assert c.key(231,1,0)==CONSUME;
        assert c.key(231,0,0)==PASS;
        c.prepare(false);
        for(int i=0;i<100;i++){
            assert c.key(231,0,0)==START;
            long session=c.ticket();
            assert c.valid(session);
            assert c.key(231,0,3)==CONSUME;
            assert c.key(231,0,0)==CONSUME && c.valid(session);
            assert c.key(231,1,0)==CONSUME;
            assert c.key(231,0,0)==CANCEL && !c.valid(session);
            assert c.key(231,1,0)==CONSUME;
            assert c.key(231,0,0)==START && !c.valid(session);
            c.key(231,1,0);
            c.cancel();
            assert !c.active() && !c.valid(session);
        }
        c.key(231,0,0);
        long old=c.ticket();
        c.stop();
        assert !c.valid(old) && c.key(231,0,0)==PASS;
        System.out.println("OK voice key: opt-in, calibration, repeated down, cancellation, stale work");
    }
}
