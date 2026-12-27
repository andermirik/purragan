package dev.fio.livi;
public class PlaybackTest {
    public static void main(String[] args) {
        ShortPlayback state = new ShortPlayback();
        assert !state.update(false,0);
        assert !state.update(true,10);
        assert !state.update(false,420);
        assert !state.update(false,445);
        assert !state.update(true,900);
        assert state.update(false,1700);
        assert !state.update(true,2300);
        assert !state.update(true,6000);
        assert !state.update(false,6300);
        assert !state.update(true,6500);
        assert !state.update(false,7200);
        assert !state.update(true,21000);
        assert !state.update(false,22000);
        state.reset();
        assert !state.update(true,22200);
        assert !state.update(false,23200);
    }
}
