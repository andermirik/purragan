package dev.univ.nyanplay;

import android.media.*;
import java.io.IOException;
import java.util.function.BooleanSupplier;

// The meter and the assistant use the same channel mask, format and fallback.
final class MicInput {
    private static final int RATE=VoiceAsrEndpoint.RATE;
    int channels,size,source;
    private final AudioManager audio;
    private long nextCheck;
    // Some HUs stop delivering PCM before posting the Bluetooth state change.
    boolean canRead(long now){
        if(now<nextCheck)return true;
        if(!available())return false;
        nextCheck=now+100;
        return true;
    }
    MicInput(AudioManager audio){this.audio=audio;}
    boolean available(){
        return !MicSession.inCall() && audio.getMode()==AudioManager.MODE_NORMAL && !audio.isBluetoothScoOn();
    }
    AudioRecord open(int input,BooleanSupplier valid)throws IOException{
        if(input==MediaRecorder.AudioSource.MIC){
            try{return open(input,AudioFormat.CHANNEL_IN_MONO,valid);}
            catch(IllegalArgumentException unsupported){
                if(!valid.getAsBoolean())return null;
                if(!available())throw unsupported;
                input=MediaRecorder.AudioSource.VOICE_RECOGNITION;
            }
        }
        if(input==MediaRecorder.AudioSource.VOICE_RECOGNITION){
            try{return open(input,AudioFormat.CHANNEL_IN_STEREO,valid);}
            catch(IllegalArgumentException unsupported){
                if(!valid.getAsBoolean())return null;
                if(!available())throw unsupported;
            }
        }
        return open(input,AudioFormat.CHANNEL_IN_MONO,valid);
    }
    private AudioRecord open(int input,int mask,BooleanSupplier valid)throws IOException{
        if(!valid.getAsBoolean())return null;
        source=input;
        channels=mask==AudioFormat.CHANNEL_IN_STEREO?2:1;
        int min=AudioRecord.getMinBufferSize(RATE,mask,AudioFormat.ENCODING_PCM_16BIT);
        if(min<=0){
            if(channels==2 || input==MediaRecorder.AudioSource.MIC)throw new IllegalArgumentException("Format unavailable");
            throw new IOException("Audio unavailable");
        }
        size=Math.max(min*2,8192*channels);
        AudioRecord mic=new AudioRecord(input,RATE,mask,AudioFormat.ENCODING_PCM_16BIT,size);
        boolean started=false;
        try{
            if(!valid.getAsBoolean())return null;
            if(!available())throw new IOException("Communication active");
            if(mic.getState()!=AudioRecord.STATE_INITIALIZED)
                throw new IllegalArgumentException("Input unavailable");
            nextCheck=0;
            mic.startRecording();
            started=mic.getRecordingState()==AudioRecord.RECORDSTATE_RECORDING;
            if(!started)throw new IOException("Microphone busy");
            return mic;
        }finally{if(!started)mic.release();}
    }
}
