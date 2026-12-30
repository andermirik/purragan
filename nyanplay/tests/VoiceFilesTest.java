package dev.univ.nyanplay;
import java.io.*;
import java.util.zip.*;
import java.nio.file.*;
import java.util.*;

public final class VoiceFilesTest {
    static VoiceFiles catalog(File root,String nlu)throws Exception{
        String hash=String.join("", Collections.nCopies(64,"a"));
        String data="voice-v1\nasr 10 1 "+hash+"\nnlu 20 1 "+nlu+hash.substring(1)+"\nvoice 30 1 "+hash+"\n";
        return new VoiceFiles(root,new ByteArrayInputStream(data.getBytes("UTF-8")));
    }
    static void zip(File file,String name)throws Exception{
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(file))){
            zip.putNextEntry(new ZipEntry(name));
            zip.write(42);
        }
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("voice-install").toFile();
        try{
            VoiceFiles v1=catalog(root,"b");
            assert v1.missing()==60;
            try{
                v1.install((p,z)->zip(z,"../escape"));
                throw new AssertionError();
            }catch(IOException expected){assert !new File(root,"escape").exists();}
            List<String> fetches=new ArrayList<>();
            VoiceFiles.Fetch valid=(p,z)->{fetches.add(p.name);zip(z,"weights.bin");};
            try{
                v1.install((p,z)->{
                    if(p.name.equals("nlu"))throw new InterruptedIOException();
                    valid.download(p,z);
                });
                throw new AssertionError();
            }catch(InterruptedIOException expected){assert v1.missing()==50;}
            v1.install(valid);
            assert v1.missing()==0 && fetches.equals(Arrays.asList("asr","nlu","voice"));
            fetches.clear();
            catalog(root,"b").install(valid);
            assert fetches.isEmpty();
            VoiceFiles v2=catalog(root,"c");
            assert v2.missing()==20;
            v2.install(valid);
            assert fetches.equals(Collections.singletonList("nlu")) && !v1.dir("nlu").exists();
            System.out.println("OK voice files: interrupted, offline reuse, single update, unsafe paths");
        }finally{VoiceFiles.remove(root);}
    }
}
