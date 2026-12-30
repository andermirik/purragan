package dev.univ.nyanplay;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/** Offline release smoke test. Requires the host ONNX Runtime and real release assets. */
public final class VoiceBundleTest {
    private static void check(boolean pass,String failure){
        if(!pass)throw new AssertionError(failure);
    }

    // Same integrity contract as ReleaseDownload, with the local archives as the only source.
    private static void fetch(File source,VoiceFiles.Part part,File archive)throws Exception{
        File zip=new File(source,part.name+".zip");
        check(zip.length()==part.bytes,"Wrong archive size: "+part.name);
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(DigestInputStream in=new DigestInputStream(new FileInputStream(zip),sha)){
            check(Files.copy(in,archive.toPath())==part.bytes,"Incomplete copy: "+part.name);
        }
        StringBuilder actual=new StringBuilder();
        for(byte b:sha.digest())actual.append(String.format(Locale.ROOT,"%02x",b&255));
        check(part.digest.contentEquals(actual),"Wrong archive digest: "+part.name);
    }

    private static VoiceFiles install(File root,File manifest,File source)throws Exception{
        VoiceFiles files=new VoiceFiles(root,new FileInputStream(manifest));
        Set<String> fetched=new HashSet<>();
        long bytes=files.missing();
        files.install((part,archive)->{
            check(fetched.add(part.name),"Duplicate fetch: "+part.name);
            fetch(source,part,archive);
        });
        check(fetched.equals(files.parts.keySet()) && files.missing()==0,"Incomplete installation");
        VoiceFiles reopened=new VoiceFiles(root,new FileInputStream(manifest));
        reopened.install((part,archive)->{throw new AssertionError("Redownload: "+part.name);});
        check(reopened.missing()==0,"Missing assets on second install");
        System.out.println(files.version+" verified "+fetched.size()+" archives, "+bytes+" bytes, retry 0 bytes");
        return reopened;
    }

    // Drive Silero with the same 32 ms frames, preroll and silence tail as VoiceAudio.record.
    private static short[] utterance(VoiceAsr asr,File file)throws Exception{
        int frame=512;
        short[] pcm;
        try(AudioInputStream in=AudioSystem.getAudioInputStream(file)){
            AudioFormat f=in.getFormat();
            check(f.getSampleRate()==16000 && f.getChannels()==1 && f.getSampleSizeInBits()==16 &&
                    !f.isBigEndian() && AudioFormat.Encoding.PCM_SIGNED.equals(f.getEncoding()),"Expected mono PCM16 16 kHz");
            byte[] data=new byte[Math.toIntExact(in.getFrameLength()*2)];
            new DataInputStream(in).readFully(data);
            pcm=new short[data.length/2+2*16000];
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm,0,data.length/2);
        }
        asr.reset();
        int start=-1,voiced=0,silent=0;
        for(int end=frame;end<=pcm.length;end+=frame){
            float probability=asr.vad(Arrays.copyOfRange(pcm,end-frame,end));
            if(start<0){
                voiced=probability>=.55?voiced+1:0;
                if(voiced>=4)start=Math.max(0,end-14*frame);
            }else{
                silent=probability<.35?silent+1:0;
                if(silent>=30)return Arrays.copyOfRange(pcm,start,end-22*frame);
            }
        }
        throw new AssertionError("No complete speech segment");
    }

    private static File prompt(VoiceEngine engine,String phrase)throws Exception{
        File clip=engine.prompt(phrase);
        check(clip!=null && clip.length()>0,"Missing prompt: "+phrase);
        try(DataInputStream in=new DataInputStream(new FileInputStream(clip))){
            check(in.readInt()==0x4f676753,"Expected OggS header: "+phrase);
        }
        return clip;
    }

    private static void exercise(VoiceEngine engine,File wav)throws Exception{
        String text=engine.asr.recognize(utterance(engine.asr,wav));
        check(text.equals("включи обогрев руля и водительского сиденья"),"Unexpected transcript");
        String packet=engine.nlu.accept(text);
        check(packet.equals("wheel:on seat:driver:on"),"Wrong compound packet");
        try(AudioInputStream signal=AudioSystem.getAudioInputStream(engine.signal)){
            check(signal.getFrameLength()>0,"Empty confirmation sound");
        }
        engine.nlu.reset();
        String question=engine.nlu.accept("открой окно на четверть");
        check(question.equals("?Какое окно открыть?"),"Wrong clarification");
        prompt(engine,question.substring(1));
        check(engine.nlu.accept("все").equals("window:all:25"),"Lost clarification context");
        prompt(engine,"Повторите, пожалуйста?");
        Set<File> readings=new HashSet<>();
        for(int t=-48;t<=143;t++){
            File clip=prompt(engine,"Температура двигателя "+t+" °C");
            check(readings.add(clip),"Duplicate temperature clip at "+t);
        }
        System.out.println("OK WAV + VAD + ASR + NLU: "+packet+", clarification and "+readings.size()+" readings");
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=3)throw new IllegalArgumentException("Expected parts.txt, archive directory, wheel-driver.wav");
        File root=Files.createTempDirectory("voice-bundle-").toFile();
        try{
            VoiceFiles files=install(root,new File(args[0]),new File(args[1]));
            try(VoiceEngine engine=new VoiceEngine(files)){exercise(engine,new File(args[2]));}
        }finally{VoiceFiles.remove(root);}
    }
}
