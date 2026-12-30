package dev.univ.nyanplay;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** The signed APK pins each independent GitHub asset. Publish only a complete directory. */
final class VoiceFiles {
    interface Fetch {void download(Part part,File archive)throws Exception;}
    final String version;
    final File root;
    final Map<String,Part> parts=new LinkedHashMap<>();
    static final class Part {
        final String name,digest;
        final long bytes,expanded;
        final File dir;
        Part(File root,String line)throws IOException {
            String[] fields=line.split(" ");
            if(fields.length!=4 || !fields[0].matches("asr|nlu|voice") || !fields[3].matches("[0-9a-f]{64}"))
                throw new IOException("Unknown voice asset");
            name=fields[0];digest=fields[3];
            bytes=Long.parseLong(fields[1]);expanded=Long.parseLong(fields[2]);
            dir=new File(root,name+"-"+digest);
        }
    }

    VoiceFiles(File root,InputStream manifest)throws IOException {
        this.root=root;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(manifest,"UTF-8"))){
            version=in.readLine();
            String line;
            while((line=in.readLine())!=null){
                Part p=new Part(root,line);
                if(parts.put(p.name,p)!=null)throw new IOException("Duplicate voice asset");
            }
        }
        if(version==null || !version.matches("voice-v[0-9.]+") || parts.size()!=3)
            throw new IOException("Incomplete voice release");
    }

    File dir(String name){return parts.get(name).dir;}
    long missing(){
        long bytes=0;
        for(Part p:parts.values())if(!p.dir.isDirectory())bytes+=p.bytes;
        return bytes;
    }

    void install(Fetch fetch)throws Exception {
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
                expand(archive,staging,part.expanded);
                if(!staging.renameTo(part.dir))throw new IOException("Cannot publish voice asset");
            }finally{
                remove(archive);
                remove(staging);
            }
        }
        // Keep previous generations until the whole new set exists.
        File[] old=root.listFiles();
        if(old!=null)for(File file:old){
            if(file.getName().matches("(asr|nlu|voice)-[0-9a-f]{64}") &&
                    !file.equals(dir("asr")) && !file.equals(dir("nlu")) && !file.equals(dir("voice")))remove(file);
        }
    }

    private static void expand(File archive,File staging,long remaining)throws IOException {
        if(!staging.mkdir())throw new IOException("Cannot unpack voice asset");
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(new FileInputStream(archive)))){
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
