package dev.univ.nyanplay;
import java.util.Arrays;
public class MicSmoke {
    public static void main(String[] args) {
        assert Arrays.equals(MicControls.parse("NYAN_MIC ok 24Db 18Db ADC1 Off"), new int[]{4,3,0,0});
        assert Arrays.equals(MicControls.parse("NYAN_MIC stale 0Db 30Db ADC4 On"), new int[]{0,5,3,1});
        assert MicControls.parse("NYAN_MIC ok 24Db 31Db ADC2 On")==null;
        assert MicControls.parse("NYAN_MIC ok 24Db 24Db On ADC3")==null;
        assert MicControls.parse("NYAN_MIC ok 24Db 24Db ADC1")==null;
        assert !MicControls.command(-1,-1,-1).contains("tinymix Audio");
        assert MicControls.command(0,4,5).contains("tinymix Audio_PGA1_Setting 5");
        assert MicControls.command(2,0,1).contains(" >ADC1 ");
        for(int[] bad:new int[][]{{0,4,4},{1,-1,0},{2,0,4},{3,0,2},{4,0,1}}) {
            try {MicControls.command(bad[0],bad[1],bad[2]);throw new AssertionError();}
            catch(IllegalArgumentException expected) {assert expected!=null;}
        }
        assert MicMeter.level(0,1600)==-96;
        assert MicMeter.level(16384.0*16384,1)==-6;
        assert MicMeter.level(32768.0*32768,1)==0;
        System.out.println("OK mic controls and levels");
    }
}
