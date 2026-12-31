package dev.univ.nyanplay;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** The signed APK pins each independent GitHub asset. Publish only a complete directory. */
final class VoiceFiles {
    interface Fetch {void download(Part part,File archive)throws Exception;}
    private static final List<String> NAMES=Arrays.asList("asr","nlu","voice","v33","feedback");
    final File root;
    final Map<String,Part> parts=new LinkedHashMap<>();
    static final class Part {
        final String name,digest,tag;
        final long bytes,expanded;
        final File dir;
        Part(File root,String line)throws IOException {
            String[] fields=line.split(" ");
            if(fields.length!=5 || !NAMES.contains(fields[0]) || !fields[3].matches("[0-9a-f]{64}") ||
                    !fields[4].matches("voice-v[0-9]+([.][0-9]+)*"))
                throw new IOException("Unknown voice asset");
            name=fields[0];digest=fields[3];tag=fields[4];
            try{
                bytes=Long.parseLong(fields[1]);expanded=Long.parseLong(fields[2]);
            }catch(NumberFormatException e){throw new IOException("Invalid voice size",e);}
            if(bytes<=0 || expanded<=0)throw new IOException("Invalid voice size");
            // A new release tag alone never invalidates an installed archive.
            dir=new File(root,name+"-"+digest);
        }
    }

    VoiceFiles(File root,InputStream manifest)throws IOException {
        this.root=root;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(manifest,"UTF-8"))){
            String line;
            while((line=in.readLine())!=null){
                Part p=new Part(root,line);
                if(parts.put(p.name,p)!=null)throw new IOException("Duplicate voice asset");
            }
        }
        if(parts.size()!=NAMES.size())throw new IOException("Incomplete voice release");
    }

    boolean partial(){
        for(Part p:parts.values())if(p.dir.isDirectory())return true;
        return false;
    }

    File dir(String name){return parts.get(name).dir;}
    long missing(){
        long bytes=0;
        for(Part p:parts.values())if(!p.dir.isDirectory())bytes+=p.bytes;
        return bytes;
    }

    void install(Fetch fetch)throws Exception {
        if(missing()==0)return;
        if(!root.isDirectory() && !root.mkdirs())throw new IOException("Cannot create storage");
        for(Part part:parts.values()){
            if(part.dir.isDirectory())continue;
            File staging=new File(root,"unpack");
            remove(staging);
            File archive=new File(root,"download.zip");
            if(archive.exists())remove(archive);
            if(root.getUsableSpace()<part.bytes+Math.max(part.bytes,part.expanded))
                throw new ReleaseDownload.Problem("Недостаточно места для распаковки.");
            try{
                // ReleaseDownload checks the exact length and SHA-256 before returning.
                fetch.download(part,archive);
                // Finish a verified local part even on cancel. Stop before the next download.
                expand(new FileInputStream(archive),staging,part.expanded);
                if(!staging.renameTo(part.dir))throw new IOException("Cannot publish voice asset");
            }finally{
                remove(archive);
                remove(staging);
            }
        }
        // Keep previous generations until the whole new set exists.
        File[] old=root.listFiles();
        if(old!=null)for(File file:old){
            String[] key=file.getName().split("-",2);
            Part active=parts.get(key[0]);
            if(active!=null && key.length==2 && key[1].matches("[0-9a-f]{64}") && !active.dir.equals(file))
                remove(file);
        }
    }

    // Only on the model worker. Archive SHA-256 was checked before publication.
    // Stat the flat archive members, never rehash the models on settings ticks.
    void verify()throws IOException {
        if(missing()!=0)throw new IOException("Voice package not installed");
        for(Part part:parts.values()){
            File[] files=part.dir.listFiles();
            if(files==null)throw new IOException("Cannot read voice directory");
            long bytes=0;
            for(File file:files){
                if(part.name.equals("nlu") && (file.isDirectory() || cachedGraph(file)))continue;
                bytes+=Files.size(file.toPath());
            }
            if(bytes!=part.expanded){
                // Quarantine only the incomplete part. A transient read or
                // inference error must never force a new download.
                File staging=new File(root,"unpack");
                remove(staging);
                if(!part.dir.renameTo(staging))throw new IOException("Cannot isolate incomplete voice files");
                throw new IOException("Incomplete voice part: "+part.name);
            }
        }
    }

    private static boolean cachedGraph(File file){
        return file.getName().matches("shared-[a-f0-9]{64}[.]onnx");
    }

    // ONNX resolves v23.onnx.data relative to shared.onnx. Put only the 74 KB
    // graph next to the existing 120 MB weights. Both hashes key this cache.
    File shared()throws IOException {
        File base=dir("nlu");
        File source=new File(dir("v33"),"shared.onnx");
        File target=new File(base,"shared-"+parts.get("v33").digest+".onnx");
        long size=Files.size(source.toPath());
        if(size==0)throw new IOException("Empty voice graph");
        if(target.isFile() && target.length()==size)return target;
        File stage=new File(root,"shared.tmp");
        remove(stage);
        try{
            Files.copy(source.toPath(),stage.toPath());
            if(stage.length()!=size || !stage.renameTo(target))throw new IOException("Cannot publish voice graph");
        }finally{remove(stage);}
        File[] old=base.listFiles();
        if(old!=null)for(File file:old)if(!file.equals(target) && cachedGraph(file))remove(file);
        return target;
    }

    private static void expand(InputStream archive,File staging,long remaining)throws IOException {
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(archive))){
            if(!staging.mkdir())throw new IOException("Cannot unpack voice asset");
            byte[] buf=new byte[65536];
            for(ZipEntry e;(e=zip.getNextEntry())!=null;){
                if(!e.getName().matches("[A-Za-z0-9][A-Za-z0-9._-]*"))throw new IOException("Invalid asset path");
                File output=new File(staging,e.getName());
                if(!output.createNewFile())throw new IOException("Duplicate entry");
                try(OutputStream out=new BufferedOutputStream(new FileOutputStream(output))){
                    for(int n;(n=zip.read(buf))!=-1;){
                        if((remaining-=n)<0)throw new IOException("Unexpected asset size");
                        out.write(buf,0,n);
                    }
                }
            }
        }
        if(remaining!=0)throw new IOException("Incomplete archive");
    }

    static void remove(File file)throws IOException {
        if(!file.exists())return;
        File[] children=file.listFiles();
        if(children!=null)for(File child:children)remove(child);
        if(!file.delete())throw new IOException("Cannot remove voice asset");
    }
}
