package dev.univ.nyanplay;

import java.io.*;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Serial owner of the two decoders. No shared or persistent microphone data. */
final class VoiceEngine implements AutoCloseable {
    final VoiceAsr asr;
    final VoiceNlu nlu;
    final File signal;
    private final Map<String,File> speech;
    private final File extra;
    private Map<String,File> feedback;

    VoiceEngine(VoiceFiles files)throws Exception{
        files.verify();
        File shared=files.shared();
        File audio=files.dir("voice");
        signal=new File(audio,"success.wav");
        if(!signal.isFile())throw new IOException("Missing signal");
        speech=index(audio);
        extra=files.dir("feedback");
        asr=new VoiceAsr(files.dir("asr"));
        try{
            nlu=new VoiceNlu(files.dir("nlu"),files.dir("v33"),shared);
        }catch(Exception | Error failed){
            try{asr.close();}catch(RuntimeException cleanup){failed.addSuppressed(cleanup);}
            // Only the local graph copy is disposable. Keep every installed part.
            try{Files.deleteIfExists(shared.toPath());}catch(IOException cleanup){failed.addSuppressed(cleanup);}
            throw failed;
        }
    }

    private static Map<String,File> index(File dir)throws IOException{
        Map<String,File> clips=new HashMap<>();
        try(BufferedReader in=Files.newBufferedReader(new File(dir,"prompts.tsv").toPath())){
            for(String line;(line=in.readLine())!=null;){
                String[] pair=line.split("\t");
                if(pair.length!=2 || !pair[1].matches("p[0-9]+[.]ogg"))throw new IOException("Unknown prompt");
                File clip=new File(dir,pair[1]);
                if(!clip.isFile())throw new IOException("Missing prompt");
                if(clips.put(pair[0],clip)!=null)throw new IOException("Duplicate prompt");
            }
        }
        return clips;
    }

    boolean indexed(){return feedback!=null;}

    // Load the additional index only when the base package has no matching prompt.
    File[] feedback(String text)throws IOException{
        File prompt=speech.get(text);
        if(prompt!=null)return new File[]{prompt};
        if(feedback==null)feedback=index(extra);
        String prefix="Запас хода · ";
        ArrayList<String> keys=new ArrayList<>(4);
        if(text.startsWith(prefix) && text.endsWith(" км")){
            String number=text.substring(prefix.length(),text.length()-3);
            keys.add("range.prefix");
            if(number.equals("<1"))keys.add("range.lt1");
            else{
                // Only speak an exact reading supported by the recorded segments.
                if(number.isEmpty() || number.length()>4)return null;
                int n=Integer.parseInt(number);
                if(n>=1000)keys.add("range."+(n/1000*1000));
                if(n/100%10!=0)keys.add("range."+(n/100%10*100));
                keys.add(n>0 && n%100==0?"range.km":"range."+(n%100));
            }
        }else keys.add(text);
        File[] result=new File[keys.size()];
        for(int i=0;i<result.length;i++){
            result[i]=feedback.get(keys.get(i));
            if(result[i]==null)return null;
        }
        return result;
    }
    @Override public void close(){try{nlu.close();}finally{asr.close();}}
}
