package dev.univ.nyanplay;

import java.io.*;
import java.util.HashMap;
import java.util.Map;

/** Serial owner of the two decoders. No shared or persistent microphone data. */
final class VoiceEngine implements AutoCloseable {
    final VoiceAsr asr;
    final VoiceNlu nlu;
    final File signal;
    private final Map<String,File> speech=new HashMap<>();

    VoiceEngine(VoiceFiles files)throws Exception{
        if(files.missing()!=0)throw new IOException("Voice package not installed");
        File audio=files.dir("voice");
        signal=new File(audio,"success.wav");
        if(!signal.isFile())throw new IOException("Missing signal");
        try(BufferedReader in=new BufferedReader(new InputStreamReader(
                new FileInputStream(new File(audio,"prompts.tsv")),"UTF-8"))){
            for(String line;(line=in.readLine())!=null;){
                String[] pair=line.split("\t");
                if(pair.length!=2 || !pair[1].matches("p[0-9]+[.]ogg"))throw new IOException("Unknown prompt");
                File clip=new File(audio,pair[1]);
                if(!clip.isFile())throw new IOException("Missing prompt");
                speech.put(pair[0],clip);
            }
        }
        asr=new VoiceAsr(files.dir("asr"));
        try{
            nlu=new VoiceNlu(files.dir("nlu"));
        }catch(Exception | Error failed){
            asr.close();
            throw failed;
        }
    }
    File prompt(String text){return speech.get(text);}
    @Override public void close(){try{nlu.close();}finally{asr.close();}}
}
