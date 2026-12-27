package dev.univ.nyanplay;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;

final class MicMeter implements Runnable {
    interface Listener { void update(int db,boolean clipped,String end); }
    private final Listener listener;
    private volatile boolean cancelled;
    MicMeter(Listener listener){this.listener=listener;}
    void cancel(){cancelled=true;}

    static int level(double energy,int count) {
        return energy==0?-96:(int)Math.round(10*Math.log10(energy/count/(32768.0*32768.0)));
    }

    public void run() {
        AudioRecord record=null;
        String end="Замер завершён";
        try {
            int mono=AudioFormat.CHANNEL_IN_MONO, pcm=AudioFormat.ENCODING_PCM_16BIT;
            int min=AudioRecord.getMinBufferSize(16000,mono,pcm);
            if(min<=0) throw new IllegalStateException();
            record=new AudioRecord(MediaRecorder.AudioSource.MIC,16000,mono,pcm,Math.max(min,8192));
            if(cancelled)return;
            record.startRecording();
            if(record.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)throw new IllegalStateException();
            short[] samples=new short[1600];
            long until=SystemClock.elapsedRealtime()+15000;
            double sum=0;
            int count=0,frames=0;
            boolean clipped=false;
            while(!cancelled && SystemClock.elapsedRealtime()<until) {
                int n=record.read(samples,0,samples.length,AudioRecord.READ_NON_BLOCKING);
                if(n<0)throw new IllegalStateException();
                if(n==0){SystemClock.sleep(25);continue;}
                for(int i=0;i<n;i++) {
                    int x=samples[i];
                    sum+=x*x;
                    clipped|=Math.abs(x)>=32760;
                }
                count+=n;
                if(count>=1600) {
                    listener.update(level(sum,count),clipped,null);
                    frames++;
                    sum=0;count=0;clipped=false;
                }
            }
            if(frames==0)end="Нет данных с микрофона";
        } catch(RuntimeException e) {
            android.util.Log.w("Purragan","Mic meter "+e.getClass().getSimpleName());
            end="Микрофон недоступен или занят";
        } finally {
            if(record!=null)record.release();
            listener.update(-96,false,end);
        }
    }
}
