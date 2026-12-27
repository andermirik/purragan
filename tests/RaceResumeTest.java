package dev.fio.livi;

public final class RaceResumeTest {
    private static RaceResume armed(boolean playing,String entering) {
        RaceResume p=new RaceResume();
        p.initialize(2,playing,"yes".equals(entering)?"no":"yes");
        p.sourceChanged(4,2,1000);
        p.modeChanged(entering,1100);
        return p;
    }
    public static void main(String[] args) {
        RaceResume p=armed(true,"yes");
        assert p.waiting();
        assert !p.resume(6749,4,false,false,false);
        assert p.resume(6750,4,false,false,false);
        assert !p.resume(6800,4,false,false,false);
        p=armed(true,"no");
        assert !p.resume(4249,4,false,false,false);
        assert p.resume(4250,4,false,false,false);
        p=armed(false,"yes");assert !p.waiting();
        p=armed(true,"yes");p.cancel();assert !p.resume(6750,4,false,false,false);
        p=armed(true,"yes");p.playback(false);p.playback(false);assert !p.waiting();
        p=armed(true,"yes");p.playback(false);assert p.resume(6750,4,false,false,false);
        p=armed(true,"yes");assert !p.resume(6750,4,false,true,false);assert !p.waiting();
        p=armed(true,"yes");assert !p.resume(6750,1,false,false,false);assert !p.waiting();
        p=armed(true,"yes");assert !p.resume(6750,4,true,false,false);assert !p.waiting();
        p=armed(true,"yes");assert !p.resume(6750,4,false,false,true);assert p.waiting();
        assert !p.resume(9251,4,false,false,true);assert !p.waiting();
        p=new RaceResume();p.initialize(2,true,"no");p.sourceChanged(4,2,1000);p.modeChanged("yes",2600);assert !p.waiting();
        p=new RaceResume();p.initialize(4,true,"no");p.sourceChanged(4,4,1000);p.modeChanged("yes",1100);assert !p.waiting();
        p=new RaceResume();p.initialize(2,true,"no");p.sourceChanged(4,2,1000);p.modeChanged("no",1100);assert !p.waiting();
        p=armed(true,"yes");p.sourceChanged(1,4,2000);assert !p.waiting();
        // Mode can be observed before the asynchronous source callback.
        p=new RaceResume();p.initialize(2,true,"no");p.modeChanged("yes",1000);
        p.sourceChanged(4,2,1100);assert p.waiting();p.playback(false);
        assert p.resume(6850,4,false,false,false);
        // Early PAUSE reads the changed source; the delayed callback is a duplicate.
        p=new RaceResume();p.initialize(2,true,"no");p.sourceChanged(4,2,1000);
        p.playback(false);p.modeChanged("yes",1100);p.sourceChanged(4,2,1200);
        assert p.resume(6750,4,false,false,false);
        // Manual pause while still on Bluetooth prevents recovery at all.
        p=new RaceResume();p.initialize(2,true,"no");p.playback(false);p.sourceChanged(4,2,1000);
        p.modeChanged("yes",1100);assert !p.waiting();
        // Old mode evidence cannot survive explicit cancellation.
        p=new RaceResume();p.initialize(2,true,"no");p.modeChanged("yes",1000);p.cancel();
        p.sourceChanged(4,2,1100);assert !p.waiting();
        p=armed(true,"yes");assert p.claimSkip(1100);assert !p.claimSkip(1101);
        assert p.dueAt()==6750; // Refused focus keeps the old deadline.
        p.focusGranted(1110);
        assert !p.resume(1359,4,false,false,false);
        assert !p.resume(1360,4,false,false,true);
        assert p.resume(1450,4,false,false,false);
        assert !p.resume(1500,4,false,false,false);
        p=armed(true,"no");assert p.claimSkip(1100);p.focusGranted(1100);
        assert !p.resume(4000,4,false,false,true);
        assert p.resume(4250,4,false,false,false);
        p=armed(false,"yes");assert !p.claimSkip(1100);
        p=armed(true,"yes");assert !p.claimSkip(2600);
        p=armed(true,"yes");p.cancel();assert !p.claimSkip(1150);
        System.out.println("OK race tone timing, prior playback, manual input, calls, source change, expiry and single resume");
    }
}
