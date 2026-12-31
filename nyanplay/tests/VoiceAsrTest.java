package dev.univ.nyanplay;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/** Host test. Optional integration arguments: model-directory [mono-16k.wav expected-text]... */
public final class VoiceAsrTest {
    private static void features(){
        VoiceAsrBank bank=new VoiceAsrBank();
        assert bank.features(new short[0]).length==0;
        assert bank.features(new short[79]).length==0;
        float[] silence=bank.features(new short[80]);
        assert silence.length==64;
        for(float value:silence)assert Math.abs(value+15.942385)<.00001;
        // Reference values from kaldi-native-fbank, including both reflected edges.
        short[] pcm=new short[750];
        for(int i=0;i<pcm.length;i++)pcm[i]=(short)(i*i*73+i*19-32768);
        float[] x=bank.features(pcm);
        assert x.length==5*64;
        assert Math.abs(x[0]-5.125834)<.0001;
        assert Math.abs(x[4]+.37811127)<.0001;
        assert Math.abs(x[14*5+2]-1.9070684)<.0001;
        assert Math.abs(x[30*5+3]-4.886283)<.0001;
        assert Math.abs(x[63*5+4]-6.64833)<.0001;
        assert Arrays.equals(x,bank.features(pcm));
    }

    private static short[] read(File file)throws Exception {
        try(AudioInputStream stream=AudioSystem.getAudioInputStream(file)){
            AudioFormat f=stream.getFormat();
            if(f.getSampleRate()!=16000 || f.getChannels()!=1 || f.getSampleSizeInBits()!=16 ||
                    f.isBigEndian() || !AudioFormat.Encoding.PCM_SIGNED.equals(f.getEncoding()))
                throw new IllegalArgumentException("Expected 16 kHz signed PCM16 mono");
            byte[] data=new byte[Math.toIntExact(stream.getFrameLength()*2)];
            new java.io.DataInputStream(stream).readFully(data);
            short[] pcm=new short[data.length/2];
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            return pcm;
        }
    }

    public static void main(String[] args)throws Exception {
        features();
        if(args.length==0)return;
        if(args.length%2==0)throw new IllegalArgumentException("Pair each WAV with its expected transcript");
        try(VoiceAsr voice=new VoiceAsr(new File(args[0]))){
            assert voice.recognize(new short[0]).isEmpty();
            assert voice.recognize(new short[16000]).isEmpty();
            float initial=voice.vad(new short[512]);
            assert Math.abs(initial-.01081964)<.0001;
            short[] tone=new short[512];
            for(int j=0;j<tone.length;j++)tone[j]=(short)(16000*Math.sin(j*.1));
            voice.vad(tone);
            voice.split();
            assert Math.abs(voice.vad(tone)-voice.vad(tone,true))<.00001;
            voice.vad(tone,true);
            voice.reset();
            assert Math.abs(voice.vad(new short[512],true)-initial)<.00001;
            try{voice.vad(new short[511]);throw new AssertionError();}
            catch(IllegalArgumentException expected){assert expected.getMessage()!=null;}
            for(int i=1;i<args.length;i+=2){
                short[] pcm=read(new File(args[i]));
                voice.reset();
                float peak=0;
                for(int pos=0;pos+512<=pcm.length;pos+=512)
                    peak=Math.max(peak,voice.vad(Arrays.copyOfRange(pcm,pos,pos+512)));
                assert peak>.5;
                voice.reset();
                assert Math.abs(voice.vad(new short[512])-initial)<.00001;
                long start=System.nanoTime();
                String actual=voice.recognize(pcm);
                assert actual.equals(args[i+1]):"Wrong transcript for input "+i;
                System.out.printf("GigaAM %.1f ms, peak VAD %.4f%n",(System.nanoTime()-start)/1e6,peak);
            }
        }
    }
}
