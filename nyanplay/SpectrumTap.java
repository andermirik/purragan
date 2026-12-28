package dev.univ.nyanplay;

import android.media.audiofx.Visualizer;
import android.util.Log;
import java.util.Arrays;

/** One transient tap on the already identified music session. No system mix or microphone. */
final class SpectrumTap {
    static final class Frame {
        final float[] power=new float[ProEq.COUNT];
        ProEq applied;
        int lift;
        boolean protectedBands,override,joined;
        volatile boolean cancelled;
    }

    private Visualizer source;
    private Frame owner;
    private byte[] fft;
    private int id,readers;
    private final int[] end=new int[ProEq.COUNT];

    // Diagnostics run on another thread. Never count our tap as somebody else's effect.
    // The monitor protects only capture and release, never the metadata request.
    synchronized void beforeInspection(){readers++;close();}
    synchronized void afterInspection(){readers--;}
    synchronized void close(Frame frame){if(owner==frame)close();}
    synchronized void close(){
        if(source==null)return;
        try{source.release();}
        catch(RuntimeException | LinkageError failure){Log.w("Purragan","Spectrum release failed");}
        source=null;
        owner=null;
        id=0;
        fft=null;
    }

    private static void require(boolean valid){
        if(!valid)throw new IllegalStateException("Spectrum unavailable");
    }

    private void open(int session,Frame frame){
        int n=Visualizer.getCaptureSizeRange()[1];
        require(n>=2 && (n&1)==0);
        source=new Visualizer(session);
        require(!source.getEnabled());
        require(source.setCaptureSize(n)==Visualizer.SUCCESS);
        require(source.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED)==Visualizer.SUCCESS);
        int rate=source.getSamplingRate(); // milliHertz, independent of the track's sample rate
        require(rate>0);
        for(int i=0;i<end.length;i++)
            end[i]=(int)Math.min(n/2-1,1000L*n*ProEq.UPPER_HZ[i]/rate);
        // At 48 kHz, bin 1 of a 1024 point FFT is already 46.875 Hz.
        // Show one meter for the first two octaves instead of inventing a sub-bass reading.
        frame.joined=end[0]==0;
        require(end[1]>0);
        fft=new byte[n];
        require(source.setEnabled(true)==Visualizer.SUCCESS);
        id=session;
        owner=frame;
    }

    enum Result { DATA, WAIT, FAILED }
    synchronized Result read(int session,Frame frame){
        if(frame.cancelled || readers!=0 || session<=0){
            close(frame);
            return Result.WAIT;
        }
        try{
            if(owner!=frame || id!=session){
                close();
                open(session,frame);
            }
            require(source.getFft(fft)==Visualizer.SUCCESS);
            Arrays.fill(frame.power,0);
            // Signed real / imaginary pairs. Skip DC and the packed Nyquist value.
            for(int i=0,k=1;i<end.length;i++){
                float sum=0;
                for(;k<=end[i];k++){
                    int re=fft[2*k],im=fft[2*k+1];
                    sum+=re*re+im*im;
                }
                frame.power[i]=sum;
            }
            return Result.DATA;
        }catch(RuntimeException | LinkageError failure){
            close();
            Log.w("Purragan","Bluetooth spectrum unavailable");
            return Result.FAILED;
        }
    }
}
