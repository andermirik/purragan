package dev.univ.nyanplay;

import android.content.Context;
import android.media.*;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** One push-to-talk session. Audio stays in RAM. Capture never overlaps a spoken question. */
final class VoiceAudio {
    private static final int RATE=16000, FRAME=512;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final AudioAttributes speech=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    VoiceAudio(Context app,Runnable lost){
        audio=app.getSystemService(AudioManager.class);
        focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(speech)
                .setOnAudioFocusChangeListener(change->{if(change<0)lost.run();}).build();
    }

    boolean available(){
        return audio.getMode()==AudioManager.MODE_NORMAL && !audio.isBluetoothScoOn();
    }
    static final String DENIED="ГУ не предоставило звуковой фокус";
    String request(){
        int mode=audio.getMode();
        if(mode!=AudioManager.MODE_NORMAL){
            android.util.Log.i("Purragan","Voice audio mode="+mode);
            return "На ГУ активен режим связи";
        }
        if(audio.isBluetoothScoOn())return "Микрофон занят Bluetooth SCO";
        return audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED?null:DENIED;
    }
    void release(){audio.abandonAudioFocusRequest(focus);}

    private AudioRecord open(int size,BooleanSupplier valid)throws IOException{
        if(!valid.getAsBoolean())return null;
        AudioRecord mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,RATE,
                AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,size);
        boolean started=false;
        try{
            if(!valid.getAsBoolean())return null;
            if(!available())throw new IOException("Communication active");
            mic.startRecording();
            started=mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING;
            if(!started)throw new IOException("Microphone busy");
            return mic;
        }finally{if(!started)mic.release();}
    }

    short[] record(VoiceAsr asr,Consumer<Float> meter,BooleanSupplier valid,boolean retryStart)throws Exception{
        if(!valid.getAsBoolean())return null;
        int min=AudioRecord.getMinBufferSize(RATE,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0)throw new IOException("Audio unavailable");
        asr.reset();
        int size=Math.max(min*2,8192);
        AudioRecord mic;
        try{mic=open(size,valid);}
        catch(IOException | IllegalStateException busy){
            // The stock recorder stops on its own thread. Never restart after a read.
            if(!retryStart || !valid.getAsBoolean() || !available())throw busy;
            SystemClock.sleep(200);
            if(!valid.getAsBoolean())return null;
            if(!available())throw busy;
            mic=open(size,valid);
        }
        if(mic==null)return null;
        try{
            short[] frame=new short[FRAME], pcm=new short[FRAME*375];
            int samples=0,voiced=0,silence=0,start=-1;
            long deadline=SystemClock.elapsedRealtime()+13000;
            while(valid.getAsBoolean() && samples<pcm.length && SystemClock.elapsedRealtime()<deadline){
                int filled=0;
                while(filled<FRAME){
                    if(!valid.getAsBoolean())return null;
                    int count=mic.read(frame,filled,FRAME-filled,AudioRecord.READ_NON_BLOCKING);
                    if(count<0)throw new IOException("Capture interrupted");
                    if(count==0){
                        if(SystemClock.elapsedRealtime()>=deadline)return null;
                        SystemClock.sleep(8);
                    }
                    filled+=count;
                }
                System.arraycopy(frame,0,pcm,samples,FRAME);
                samples+=FRAME;
                long energy=0;
                for(short sample:frame)energy+=sample*sample;
                meter.accept(Math.min(1f,(float)Math.sqrt(energy/(double)FRAME)/3800));
                float probability=asr.vad(frame);
                if(start<0){
                    voiced=probability>=.55?voiced+1:0;
                    if(voiced>=4)start=Math.max(0,samples-14*FRAME);
                    else if(samples>=RATE*5)return null;
                }else{
                    silence=probability<.35?silence+1:0;
                    if(silence>=30)return Arrays.copyOfRange(pcm,start,samples-22*FRAME);
                }
            }
            // Never dispatch a prefix just because a time or buffer limit was reached.
            return null;
        }finally{
            try{if(mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)mic.stop();}
            finally{mic.release();}
        }
    }

    boolean speak(VoiceEngine source,String text,BooleanSupplier valid)throws Exception{
        if(!valid.getAsBoolean())return false;
        File[] clips=source.feedback(text);
        if(clips==null)return false;
        for(File clip:clips)play(clip,valid);
        return true;
    }

    void play(File file,BooleanSupplier valid)throws Exception{
        if(!valid.getAsBoolean())return;
        MediaPlayer player=new MediaPlayer();
        try{
            player.setAudioAttributes(speech);
            player.setDataSource(file.getAbsolutePath());
            player.prepare();
            if(!valid.getAsBoolean())return;
            player.start();
            long until=SystemClock.elapsedRealtime()+player.getDuration()+1000;
            while(valid.getAsBoolean() && player.isPlaying() && SystemClock.elapsedRealtime()<until)
                SystemClock.sleep(20);
        }finally{player.release();}
    }
}
