package dev.univ.nyanplay;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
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

    static VoiceFiles install(File root,File manifest,File source)throws Exception{
        VoiceFiles files=new VoiceFiles(root,new FileInputStream(manifest));
        Set<String> fetched=new HashSet<>();
        long bytes=files.missing();
        files.install((part,archive)->{
            check(fetched.add(part.name),"Duplicate fetch: "+part.name);
            boolean extra=part.name.equals("v33") || part.name.equals("feedback");
            check(part.tag.equals(extra?"voice-v2":"voice-v1"),"Wrong release: "+part.name);
            fetch(extra?manifest.getParentFile():source,part,archive);
        });
        check(fetched.size()==5 && fetched.equals(files.parts.keySet()) && files.missing()==0,"Incomplete installation");
        VoiceFiles reopened=new VoiceFiles(root,new FileInputStream(manifest));
        reopened.install((part,archive)->{throw new AssertionError("Redownload: "+part.name);});
        check(reopened.missing()==0,"Missing assets on second install");
        System.out.println("Verified "+fetched.size()+" archives, "+bytes+" bytes, retry 0 bytes");
        return reopened;
    }

    private static void checkApk(File apk,File manifest)throws Exception{
        try(ZipFile zip=new ZipFile(apk)){
            ZipEntry entry=zip.getEntry("assets/voice.txt");
            byte[] expected=Files.readAllBytes(manifest.toPath()),actual=new byte[expected.length];
            check(entry!=null && entry.getSize()==expected.length,"Missing or stale APK manifest");
            try(DataInputStream in=new DataInputStream(zip.getInputStream(entry))){in.readFully(actual);}
            check(Arrays.equals(actual,expected),"APK manifest mismatch");
            check(zip.getEntry("assets/v33.zip")==null && zip.getEntry("assets/v33.txt")==null &&
                    zip.getEntry("assets/feedback.zip")==null &&
                    zip.stream().noneMatch(e->e.getName().startsWith("assets/feedback/")),"Voice data bundled in APK");
        }
    }

    // Drive Silero with the same 32 ms frames, preroll and silence tail as VoiceAudio.record.
    static short[] utterance(VoiceAsr asr,File file)throws Exception{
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
        File[] clips=engine.feedback(phrase);
        check(clips!=null && clips.length==1,"Missing prompt: "+phrase);
        return clips[0];
    }

    private static void checkIndex(VoiceEngine engine,File dir)throws Exception{
        for(String line:Files.readAllLines(new File(dir,"prompts.tsv").toPath())){
            String[] pair=line.split("\t");
            File clip=prompt(engine,pair[0]);
            check(clip.equals(new File(dir,pair[1])),"Wrong voice file: "+pair[0]);
            try(DataInputStream in=new DataInputStream(new FileInputStream(clip))){
                check(in.readInt()==0x4f676753,"Expected OggS header: "+pair[0]);
            }
        }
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

    private static void feedback(VoiceEngine engine,VoiceFiles files)throws Exception{
        checkIndex(engine,files.dir("voice"));
        check(!engine.indexed(),"Loaded extra replies for a base prompt");
        Set<List<File>> readings=new HashSet<>();
        for(int n=-1;n<2000;n++){
            File[] parts=engine.feedback("Запас хода · "+(n<0?"<1":n)+" км");
            check(parts!=null && readings.add(Arrays.asList(parts)),"Missing or aliased reading "+n);
        }
        check(engine.feedback("Запас хода · 2000 км")==null,"Should not speak a truncated number");
        checkIndex(engine,files.dir("feedback"));
        for(String sentence:new String[]{"включи вентиляцию пассажиру","включи вентиляцию на вторую ступень",
                "включи обогрев руля и сидений","выключи руль и сиденье","обогрев руля уже включи","вызови профиль кресла",
                "включи подогрев кресла пассажира послабее","включи автоматический режим","выключи обогрев заднего"}){
            engine.nlu.reset();
            String result=engine.nlu.accept(sentence);
            check(result.startsWith("?") || result.startsWith("!"),"Expected prompt");
            prompt(engine,result.substring(1));
        }
        engine.nlu.reset();
        System.out.println("OK installed audio: "+readings.size()+" range readings and cabin prompts");
    }

    public static void main(String[] args)throws Exception{
        if(args.length<3 || args.length>4)throw new IllegalArgumentException("Expected voice-v2/parts.txt, voice-v1 directory, wheel-driver.wav, [APK]");
        File root=Files.createTempDirectory("voice-bundle-").toFile();
        try{
            File manifest=new File(args[0]),source=new File(args[1]);
            if(args.length==4)checkApk(new File(args[3]),manifest);
            VoiceFiles files=install(root,manifest,source);
            long t0=System.nanoTime();
            File shared=files.shared();
            long t1=System.nanoTime();
            check(files.shared().equals(shared),"Repeated activation");
            long t2=System.nanoTime();
            check(shared.getParentFile().equals(files.dir("nlu")) &&
                    Arrays.equals(Files.readAllBytes(shared.toPath()),
                            Files.readAllBytes(new File(files.dir("v33"),"shared.onnx").toPath())),"Shared graph mismatch");
            System.out.println("OK v33 graph "+(t1-t0)/1e6+" ms, repeat "+(t2-t1)/1e6+" ms");
            try(VoiceEngine engine=new VoiceEngine(files)){
                exercise(engine,new File(args[2]));
                feedback(engine,files);
            }
        }finally{VoiceFiles.remove(root);}
    }
}
