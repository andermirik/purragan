package dev.univ.nyanplay;

import android.content.Context;
import android.media.AudioManager;
import java.io.IOException;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.SystemClock;

final class MicMeter implements Runnable {
    interface Listener { void update(int left,Integer right,boolean clipped,String end); }
    private final Context context;
    private final Listener listener;
    private volatile boolean cancelled;
    private final boolean reserve;
    MicMeter(Context context,boolean reserve,Listener listener){
        this.reserve=reserve;this.context=context;this.listener=listener;}
    void cancel(){cancelled=true;}

    static int level(double energy,int count) {
        return energy==0?-96:(int)Math.round(10*Math.log10(energy/count/(32768.0*32768.0)));
    }

    public void run(){
        String end;
        try(MicSession session=MicSession.claim(context,this::cancel)){
            if(session==null)end=MicSession.inCall()?"Идёт разговор":"Микрофон занят помощником";
            else end=measure(session);
        }catch(IOException | RuntimeException e){
            android.util.Log.w("Purragan","Mic meter "+e.getClass().getSimpleName());
            end="Микрофон недоступен или занят";
        }
        listener.update(-96,null,false,end);
    }

    private String measure(MicSession session)throws IOException{
        MicInput input=new MicInput(context.getSystemService(AudioManager.class));
        if(cancelled || !input.available())return "Микрофон занят связью";
        session.prepare(()->!cancelled && input.available());
        if(cancelled || !input.available())return "Микрофон занят связью";
        AudioRecord record=input.open(reserve?MediaRecorder.AudioSource.VOICE_RECOGNITION:MediaRecorder.AudioSource.MIC,()->!cancelled);
        if(record==null)return "Замер остановлен";
        if(!reserve && input.source!=MediaRecorder.AudioSource.MIC){
            try{record.stop();}finally{record.release();}
            return "MIC недоступен. Выберите VR";
        }
        try{
            int frames=0,count=0;
            short[] samples=new short[1600*input.channels];
            long until=SystemClock.elapsedRealtime()+15000;
            while(!cancelled && SystemClock.elapsedRealtime()<until){
                int n=record.read(samples,count,samples.length-count,AudioRecord.READ_NON_BLOCKING);
                if(!input.canRead(SystemClock.elapsedRealtime()))return "Микрофон занят связью";
                if(n<0)throw new IOException("Read failed");
                if(n==0){SystemClock.sleep(25);continue;}
                count+=n;
                if(count<samples.length)continue;
                long left=0,right=0;
                boolean clipped=false;
                for(int i=0;i<count;i++){
                    int x=samples[i];
                    if(i%input.channels==0)left+=x*x;
                    else right+=x*x;
                    clipped|=Math.abs(x)>=32760;
                }
                listener.update(level(left,1600),input.channels==2?level(right,1600):null,clipped,null);
                frames++;
                count=0;
            }
            if(!session.current())return "Микрофон занят связью";
            return frames==0?"Нет данных с микрофона":"Замер завершён";
        }finally{
            try{if(record.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)record.stop();}
            finally{record.release();}
        }
    }
}
