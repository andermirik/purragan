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
    private static final int RATE=VoiceAsrEndpoint.RATE, FRAME=VoiceAsrEndpoint.FRAME;
    private final AudioManager audio;
    private final MicInput recorder;
    private final boolean boost;
    private final AudioFocusRequest focus;
    private final AudioAttributes speech=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    private final Context app;
    private volatile boolean interrupted;
    private final boolean pause;
    private final int attenuation;
    private final VoiceOutput output=new VoiceOutput();
    private boolean granted,pauseSent;
    private final android.os.Binder session=new android.os.Binder();
    VoiceAudio(Context app,Runnable lost,boolean pause){
        this.pause=pause;
        attenuation=pause?0:VoiceService.duckPercent(app);
        this.app=app;
        audio=app.getSystemService(AudioManager.class);
        recorder=new MicInput(audio);
        boost=HfpGainService.boost(app);
        // C281 uses the usage, not just the transient flag, to choose
        // between pausing media and mixing over it. Speech stays on the VR bus.
        AudioAttributes mix=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus=new AudioFocusRequest.Builder(pause?AudioManager.AUDIOFOCUS_GAIN_TRANSIENT:
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(pause?speech:mix)
                .setOnAudioFocusChangeListener(change->{if(change<0){interrupted=true;lost.run();}}).build();
    }

    boolean available(){
        return recorder.available();
    }
    static final String DENIED="ГУ не предоставило звуковой фокус";
    String request(){
        int mode=audio.getMode();
        if(mode!=AudioManager.MODE_NORMAL){
            android.util.Log.i("Purragan","Voice audio mode="+mode);
            return "На ГУ активен режим связи";
        }
        if(audio.isBluetoothScoOn())return "Микрофон занят Bluetooth SCO";
        if(audio.requestAudioFocus(focus)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED)return DENIED;
        granted=true;
        if(pause){
            pauseSent=ReceiverInstaller.ready;
            if(pauseSent)carPlay(true);
        }else if(attenuation>0){
            BluetoothEqService.voiceDuck(attenuation);
            carPlay(true);
        }
        if(VoiceService.outputLevel(app,false)>0)output.prepare(app);
        return null;
    }
    private void carPlay(boolean begin){
        try{
            android.content.Intent command=new android.content.Intent(pause?
                    "dev.fio.livi.VOICE_PAUSE":"dev.fio.livi.VOICE_DUCK").setPackage("dev.fio.livi");
            if(pause)command.putExtra("resume",!begin && !interrupted && available());
            else{
                android.os.Bundle extras=new android.os.Bundle();
                extras.putBinder("session",session);
                extras.putInt("attenuation",attenuation);
                command.putExtras(extras);
            }
            app.sendBroadcast(command.putExtra("begin",begin),"dev.fio.livi.NYAN_CONTROL");
        }catch(RuntimeException failure){android.util.Log.w("Purragan","CarPlay audio control unavailable");}
    }
    void release(){
        if(!granted)return;
        granted=false;
        try{
            if(attenuation>0)BluetoothEqService.voiceDuck(0);
        }finally{
            try{audio.abandonAudioFocusRequest(focus);}
            finally{
                try{if(pauseSent || attenuation>0)carPlay(false);}
                finally{output.close();}
            }
        }
    }

    private int input=MediaRecorder.AudioSource.MIC;
    static final String LIMIT_REACHED="Превышено время записи";
    private String error;
    private int peak;
    private String channel="";
    String inputError(){return error;}
    String signal(){return (input==MediaRecorder.AudioSource.MIC?"MIC":"VR")+channel+" · "+peak+" дБFS"+(firstMs<0?"":" · первый PCM "+firstSource+" за "+firstMs+" мс");}
    // Only between complete turns. Never splice the tail of a command onto a new input.
    void retryInput(){input=MediaRecorder.AudioSource.VOICE_RECOGNITION;}

    private final class Channel {
        final VoiceAsrEndpoint endpoint;
        final short[] frame=new short[FRAME],pcm=new short[VoiceAsrEndpoint.LIMIT];
        int peakAbs,db=-96,maxDb=-96;
        boolean done;
        Channel(boolean command){endpoint=new VoiceAsrEndpoint(command);}
        // At most +6 dB for weak input. Leave peaks above -24 dBFS untouched.
        private float gain(){return boost?Math.max(1f,Math.min(2f,2048f/Math.max(1,peakAbs))):1f;}
        void read(short[] raw,int index,int stride,int offset){
            long energy=0;
            for(int i=0;i<FRAME;i++,index+=stride){
                short x=raw[index];
                pcm[offset+i]=x;
                energy+=x*x;
                peakAbs=Math.max(peakAbs,Math.abs((int)x));
            }
            db=MicMeter.level(energy,FRAME);
            maxDb=Math.max(maxDb,db);
        }
        void prepare(int offset){
            float gain=gain();
            for(int i=0;i<FRAME;i++)frame[i]=(short)(pcm[offset+i]*gain);
        }
        void score(float value,int samples,boolean waiting){
            // Remember an expired start window only while neither side has speech.
            // A channel can resume after silence while the other is still speaking.
            boolean expired=waiting && done;
            done=endpoint.finished(value,samples) || (expired && !endpoint.started());
        }
        short[] result(){
            if(endpoint.end==0)return null;
            short[] speech=Arrays.copyOfRange(pcm,endpoint.start,endpoint.end);
            float gain=gain();
            if(gain>1)for(int i=0;i<speech.length;i++)speech[i]=(short)(speech[i]*gain);
            return speech;
        }
    }

    long pressed;
    private long firstMs=-1;
    private String firstSource="";
    short[] record(java.util.concurrent.Callable<VoiceAsr> decoder,Runnable ready,Consumer<Float> meter,BooleanSupplier valid,
                   boolean command,boolean retryStart)throws Exception{
        if(!valid.getAsBoolean())return null;
        peak=-96;
        channel="";
        error=null;
        VoiceAsr asr=null;
        AudioRecord mic;
        // A resident stock recorder may still be closing. Retry the same source
        // once, then try VR only before any samples have been consumed.
        while(true){
            try{mic=recorder.open(input,valid);break;}
            catch(IOException | IllegalStateException busy){
                if(!valid.getAsBoolean())return null;
                if(!available())throw busy;
                if(retryStart){
                    retryStart=false;
                    SystemClock.sleep(200);
                    if(!valid.getAsBoolean())return null;
                    if(!available())throw busy;
                }else if(recorder.source==MediaRecorder.AudioSource.MIC){
                    retryInput();
                }else throw busy;
            }
        }
        if(mic==null)return null;
        input=recorder.source;
        int channels=recorder.channels,size=recorder.size;
        int samples=0;
        float maxVad=0;
        long started=SystemClock.elapsedRealtime(),progress=started;
        try{
            if(!valid.getAsBoolean())return null;
            ready.run();
            short[] frame=new short[FRAME*channels];
            Channel left=new Channel(command),right=channels==2?new Channel(command):null;
            boolean split=false;
            int analyzed=0,filled=0;
            long deadline=started+30000;
            while(valid.getAsBoolean() && samples<VoiceAsrEndpoint.LIMIT && SystemClock.elapsedRealtime()<deadline){
                if(asr==null){
                    asr=decoder.call();
                    if(asr!=null)asr.reset();
                }
                while(filled<frame.length){
                    if(!valid.getAsBoolean())return null;
                    int count=mic.read(frame,filled,frame.length-filled,AudioRecord.READ_NON_BLOCKING);
                    if(count<0)throw new IOException("Capture interrupted");
                    long now=SystemClock.elapsedRealtime();
                    if(!recorder.canRead(now))throw new IOException("Communication active");
                    if(now>=deadline){error=LIMIT_REACHED;return null;}
                    if(count==0){
                        if(now-progress>=1000){error="Нет данных с микрофона";return null;}
                        if(asr!=null && samples-analyzed>VoiceAsrEndpoint.PRE_ROLL)break;
                        SystemClock.sleep(8);
                    }else{
                        if(pressed!=0){
                            firstSource=input==MediaRecorder.AudioSource.MIC?"MIC":"VR";
                            firstMs=now-pressed;
                            android.util.Log.i("Purragan","Voice first PCM ms="+firstMs+" source="+firstSource);
                            pressed=0;
                        }
                        progress=now;
                    }
                    filled+=count;
                }
                if(filled==frame.length){
                    filled=0;
                    left.read(frame,0,channels,samples);
                    if(right!=null)right.read(frame,1,channels,samples);
                    samples+=FRAME;
                    int db=right==null?left.db:Math.max(left.db,right.db);
                    peak=Math.max(peak,db);
                    meter.accept(Math.max(0f,Math.min(1f,(db+72)/60f)));
                    if(samples>=RATE/2 && (samples-size/(2*channels))*1000L>(progress-started)*RATE){
                        error="Неверная скорость записи";
                        return null;
                    }
                }
                // Retain PCM from frame zero while loading. Interleave catch-up
                // with nonblocking reads so the device buffer stays drained.
                if(asr==null)continue;
                int budget=4;
                // Use the pre-roll to distinguish a quiet input from the quiet lead-in
                // of a normal phrase. Catch up on onset or at the existing wait limit.
                while(analyzed<samples && budget-->0){
                    if(!valid.getAsBoolean())return null;
                    boolean listening=!left.endpoint.started() && (right==null || !right.endpoint.started());
                    if(listening && samples<VoiceAsrEndpoint.WAIT &&
                            samples-analyzed<=VoiceAsrEndpoint.PRE_ROLL &&
                            (left.gain()>1 || right!=null && right.gain()>1))break;
                    left.prepare(analyzed);
                    if(right!=null)right.prepare(analyzed);
                    analyzed+=FRAME;
                    if(right!=null && !split && !Arrays.equals(left.frame,right.frame)){
                        asr.split();
                        split=true;
                    }
                    float l=asr.vad(left.frame);
                    left.score(l,analyzed,listening);
                    maxVad=Math.max(maxVad,l);
                    Channel selected=left;
                    if(right!=null){
                        float r=split?asr.vad(right.frame,true):l;
                        right.score(r,analyzed,listening);
                        maxVad=Math.max(maxVad,r);
                        left.endpoint.compare(l,r);
                        right.endpoint.compare(r,l);
                        if(!left.done && !right.done)continue;
                        if((!left.done && left.endpoint.pending()) || (!right.done && right.endpoint.pending()))continue;
                        if(left.endpoint.started() || right.endpoint.started()){
                            boolean fullLeft=left.endpoint.covers(right.endpoint);
                            boolean fullRight=right.endpoint.covers(left.endpoint);
                            if(!fullLeft && !fullRight){
                                error="Запись команды прервалась";
                                return null;
                            }
                            if(fullRight && (!fullLeft || right.endpoint.end>left.endpoint.end ||
                                    right.endpoint.end==left.endpoint.end &&
                                    right.endpoint.confidence>left.endpoint.confidence))selected=right;
                            channel=selected==left?" L":" R";
                            peak=selected.maxDb;
                        }else if(!left.done || !right.done)continue;
                        else if(right.peakAbs>left.peakAbs)selected=right;
                    }
                    if(!selected.done)continue;
                    if(selected.peakAbs==0)error="Нет сигнала с микрофона";
                    return error==null?selected.result():null;
                }
            }
            // Never dispatch a prefix just because a time or buffer limit was reached.
            if(valid.getAsBoolean())error=LIMIT_REACHED;
            return null;
        }finally{
            try{if(mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING)mic.stop();}
            finally{mic.release();}
            android.util.Log.i("Purragan","Voice input="+input+" samples="+samples+
                    " elapsedMs="+(SystemClock.elapsedRealtime()-started)+" peakDb="+peak+
                    " vad="+maxVad+" error="+error);
        }
    }

    boolean speak(VoiceEngine source,String text,BooleanSupplier valid)throws Exception{
        if(!valid.getAsBoolean())return false;
        int target=VoiceService.outputLevel(app,false);
        float fallback=VoiceService.volume(app)/100f;
        if(target==0 && fallback==0)return false;
        java.util.ArrayList<File> files=new java.util.ArrayList<>();
        for(String line:text.split("\n")){
            if(!valid.getAsBoolean())return false;
            File[] clips=source.feedback(line);
            if(clips!=null)java.util.Collections.addAll(files,clips);
        }
        return play(files,target,fallback,valid);
    }

    void play(File file,BooleanSupplier valid)throws Exception{
        play(java.util.Collections.singletonList(file),VoiceService.outputLevel(app,true),
                VoiceService.volume(app)/100f,valid);
    }

    private boolean play(java.util.List<File> files,int target,float fallback,BooleanSupplier valid)throws Exception{
        if(files.isEmpty() || !valid.getAsBoolean() || (target==0 && fallback==0))return false;
        boolean started=false;
        float gain=fallback;
        try{
            for(File file:files){
                if(!valid.getAsBoolean())break;
                MediaPlayer player=new MediaPlayer();
                try{
                    player.setAudioAttributes(speech);
                    player.setDataSource(file.getAbsolutePath());
                    player.prepare();
                    if(!valid.getAsBoolean())break;
                    if(!started)gain=output.begin(target,fallback,valid);
                    if(gain==0 || !valid.getAsBoolean())break;
                    player.setVolume(gain,gain);
                    player.start();
                    started=true;
                    long until=SystemClock.elapsedRealtime()+player.getDuration()+1000;
                    while(valid.getAsBoolean() && player.isPlaying() && SystemClock.elapsedRealtime()<until)
                        SystemClock.sleep(20);
                }finally{player.release();}
            }
            return started;
        }finally{output.restore();}
    }
}
