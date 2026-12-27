package dev.univ.nyanplay;

import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicInteger;

/** Opt-in test, uses a temporary folder and downloads the public 1.15.4 APK. */
public class LiveDownload {
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("purragan-download-").toFile();
        File apk=new File(dir,"test.apk");
        AtomicInteger requests=new AtomicInteger();
        ReleaseDownload.Route route=new ReleaseDownload.Route(){
            public void check(){}
            public HttpsURLConnection open(URL url)throws IOException{
                requests.incrementAndGet();
                return (HttpsURLConnection)url.openConnection();
            }
        };
        long start=System.nanoTime();
        String digest="sha256:60f17488027226eb2481f2842ffa882e10bc008de49a75ba502af431fe92668d";
        for(int pass=0;pass<2;pass++){
            final boolean interrupt=pass==0;
            ReleaseDownload job=new ReleaseDownload(dir,"https://github.com/andermirik/purragan/releases/download/v1.15.4/Purragan.apk",
                84404725,digest,"Purragan/1.15.5",()->route,(pct,label)->{
                    System.out.println(label);
                    if(interrupt && pct>=3)Thread.currentThread().interrupt();
                });
            try{
                if(!digest.equals(job.download(apk)) || interrupt)throw new AssertionError();
            }catch(InterruptedException|InterruptedIOException expected){
                if(!interrupt)throw expected;
                Thread.interrupted();
                long retained=0;
                for(File f:new File(dir,"release-parts").listFiles())retained+=f.length();
                System.out.println("Retained "+retained);
                if(retained==0)throw new AssertionError();
            }
        }
        System.out.println("OK SHA-256, bytes="+apk.length()+" elapsed="+(System.nanoTime()-start)/1e9+" requests="+requests);
        Files.delete(apk.toPath());
        Files.delete(new File(dir,"release-parts").toPath());
        Files.delete(dir.toPath());
    }
}
