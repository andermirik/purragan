package dev.univ.nyanplay;
import static dev.univ.nyanplay.VoiceControl.Event.*;

public final class VoiceControlTest {
    public static void main(String[] args){
        VoiceControl c=new VoiceControl();
        assert c.key(231,0,0,1)==PASS;
        assert !c.active();
        c.prepare(true);
        assert c.key(24,0,0,1)==PASS && c.key(231,1,0,1)==CONSUME;
        assert c.key(231,0,1,1)==CONSUME && !c.active();
        assert c.key(231,0,0,2)==VERIFY && !c.active();
        assert c.key(231,0,0,2)==CONSUME;
        assert c.key(231,1,0,2)==CONSUME;
        assert c.key(231,0,0,3)==PASS;
        c.prepare(true);
        assert c.key(231,0,0,4)==VERIFY;
        assert c.key(231,0,0,5)==CONSUME && !c.active();
        c.prepare(false);
        assert c.key(231,0,0,5)==CONSUME && !c.active();
        assert c.key(231,0,0,6)==START; // Missing verification UP.
        long first=c.ticket();
        assert c.key(231,0,0,7)==CANCEL && !c.valid(first); // No UP for START either.
        assert c.key(231,1,0,6)==CONSUME;
        assert c.key(231,0,0,7)==CONSUME && !c.active();
        assert c.key(231,1,0,7)==CONSUME;
        assert c.key(231,0,0,7)==CONSUME && !c.active();
        long time=7;
        for(int i=0;i<100;i++){
            assert c.key(231,0,0,++time)==START;
            long session=c.ticket();
            assert c.valid(session);
            assert c.key(231,0,3,time)==CONSUME;
            assert c.key(231,0,0,time)==CONSUME && c.valid(session);
            assert c.key(231,1,0,time)==CONSUME;
            assert c.key(231,0,0,++time)==CANCEL && !c.valid(session);
            assert c.key(231,1,0,time)==CONSUME;
            assert c.key(231,0,0,++time)==START && !c.valid(session);
            c.key(231,1,0,time);
            c.cancel();
            assert !c.active() && !c.valid(session);
        }
        c.key(231,0,0,++time);
        long old=c.ticket();
        c.stop();
        assert !c.valid(old) && c.key(231,0,0,++time)==PASS;
        c.prepare(false);
        assert c.key(231,0,0,0)==START;
        assert c.key(231,0,0,0)==CONSUME;
        assert c.key(231,1,0,0)==CONSUME;
        assert c.key(231,0,0,0)==CANCEL;
        System.out.println("OK voice key: opt-in, calibration, repeated down, cancellation, stale work");
    }
}
