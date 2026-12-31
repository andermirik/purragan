package dev.univ.nyanplay;
import java.io.*;
import java.util.zip.*;
import java.nio.file.*;
import java.util.*;

public final class VoiceFilesTest {
    static String hash(String digit){return String.join("",Collections.nCopies(64,digit));}
    static VoiceFiles catalog(File root,String nlu,String model,String speech)throws Exception{
        String data="asr 10 1 "+hash("a")+" voice-v1\nnlu 20 1 "+hash(nlu)+" voice-v1\n"+
                "voice 30 1 "+hash("c")+" voice-v1\nv33 40 1 "+hash(model)+" voice-v2\n"+
                "feedback 50 1 "+hash(speech)+" voice-v2\n";
        return new VoiceFiles(root,new ByteArrayInputStream(data.getBytes("UTF-8")));
    }
    static void zip(File file,String name,int value)throws Exception{
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(file))){
            zip.putNextEntry(new ZipEntry(name));
            zip.write(value);
        }
    }
    static void invalid(File root,String tag)throws Exception{
        String data="asr 10 1 "+hash("a")+" "+tag+"\n";
        try{
            new VoiceFiles(root,new ByteArrayInputStream(data.getBytes("UTF-8")));
            throw new AssertionError("Invalid tag");
        }catch(IOException expected){assert expected.getMessage().equals("Unknown voice asset");}
    }
    public static void main(String[] args)throws Exception{
        File root=Files.createTempDirectory("voice-install").toFile();
        try{
            invalid(root,"../escape");
            VoiceFiles files=catalog(root,"b","d","e");
            assert files.missing()==150 && !files.partial();
            try{
                files.install((p,z)->zip(z,"../escape",1));
                throw new AssertionError();
            }catch(IOException expected){assert !new File(root,"escape").exists();}
            List<String> fetched=new ArrayList<>();
            VoiceFiles.Fetch valid=(p,z)->{
                fetched.add(p.tag+"/"+p.name);
                zip(z,p.name.equals("v33")?"shared.onnx":"weights.bin",p.digest.charAt(0));
            };
            // Only the three unchanged voice-v1 directories exist on 1.15.32.
            try{
                files.install((p,z)->{
                    if(p.name.equals("v33"))throw new InterruptedIOException();
                    valid.download(p,z);
                });
                throw new AssertionError();
            }catch(InterruptedIOException expected){assert files.missing()==90 && files.partial();}
            assert fetched.equals(Arrays.asList("voice-v1/asr","voice-v1/nlu","voice-v1/voice"));
            fetched.clear();
            try{
                files.install((p,z)->{
                    if(p.name.equals("feedback"))throw new InterruptedIOException();
                    valid.download(p,z);
                });
                throw new AssertionError();
            }catch(InterruptedIOException expected){assert files.missing()==50;}
            files.install(valid);
            assert files.missing()==0 && fetched.equals(Arrays.asList("voice-v2/v33","voice-v2/feedback"));
            fetched.clear();
            files.verify();
            File shared=files.shared();
            assert shared.getParentFile().equals(files.dir("nlu")) && shared.length()==1;
            assert shared.setLastModified(1000000000);
            long stamp=shared.lastModified();
            VoiceFiles reopened=catalog(root,"b","d","e");
            reopened.install(valid);
            reopened.verify();
            assert fetched.isEmpty() && reopened.shared().lastModified()==stamp;

            VoiceFiles replies=catalog(root,"b","d","f");
            assert replies.missing()==50;
            try{
                replies.install((p,z)->zip(z,"../escape",1));
                assert false;
            }catch(IOException expected){assert files.dir("feedback").exists();}
            replies.install(valid);
            assert fetched.equals(Collections.singletonList("voice-v2/feedback"));
            assert !files.dir("feedback").exists() && replies.shared().lastModified()==stamp;
            fetched.clear();
            VoiceFiles graphs=catalog(root,"b","a","f");
            assert graphs.missing()==40;
            graphs.install(valid);
            assert fetched.equals(Collections.singletonList("voice-v2/v33"));
            Files.write(new File(root,"shared.tmp").toPath(),new byte[0]);
            graphs.verify();
            File changed=graphs.shared();
            assert !shared.exists() && Files.readAllBytes(changed.toPath())[0]=='a';
            assert !new File(root,"shared.tmp").exists();
            Files.write(changed.toPath(),new byte[0]);
            assert graphs.shared().length()==1;
            fetched.clear();
            VoiceFiles base=catalog(root,"1","a","f");
            assert base.missing()==20;
            base.install(valid);
            assert fetched.equals(Collections.singletonList("voice-v1/nlu"));
            assert !changed.exists() && base.shared().getParentFile().equals(base.dir("nlu"));
            fetched.clear();
            for(String part:Arrays.asList("feedback","v33")){
                File file=new File(base.dir(part),part.equals("v33")?"shared.onnx":"weights.bin");
                Files.write(file.toPath(),new byte[0]);
                try{base.verify();throw new AssertionError("Damaged part");}
                catch(IOException expected){assert base.missing()==base.parts.get(part).bytes;}
                base.install(valid);
                assert fetched.equals(Collections.singletonList("voice-v2/"+part));
                base.verify();
                fetched.clear();
            }
            System.out.println("OK voice files: v1 upgrade, interrupted, offline, one-part changes, repair, graph cache");
        }finally{VoiceFiles.remove(root);}
    }
}
