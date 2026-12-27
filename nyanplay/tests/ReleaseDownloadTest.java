package dev.univ.nyanplay;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.cert.Certificate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.HttpsURLConnection;

public class ReleaseDownloadTest {
    static final String URL="https://github.com/andermirik/purragan/releases/download/test/Purragan.apk";
    static final byte[] payload=new byte[40003];
    static String digest;
    static File folder,part;
    static class Server implements ReleaseDownload.Route {
        final List<String> ranges=Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger active=new AtomicInteger();
        final AtomicLong delivered=new AtomicLong();
        final String mode;
        final CountDownLatch parallel=new CountDownLatch(4);
        Server(String mode){this.mode=mode;}
        public void check(){}
        public HttpsURLConnection open(URL url){
            active.incrementAndGet();
            return new HttpsURLConnection(url){
                int first,last;
                String range;
                public int getResponseCode()throws IOException {
                    assert getReadTimeout()==12000;
                    assert getRequestProperty("Accept-Encoding").equals("identity");
                    range=getRequestProperty("Range");
                    ranges.add(range);
                    if(range==null){last=payload.length-1;return 200;}
                    String[] endpoints=range.substring(6).split("-");
                    first=Integer.parseInt(endpoints[0]);last=Integer.parseInt(endpoints[1]);
                    if(mode.equals("timeouts")){
                        parallel.countDown();
                        try{if(!parallel.await(3,TimeUnit.SECONDS))throw new AssertionError();}
                        catch(InterruptedException e){throw new InterruptedIOException();}
                    }
                    if(mode.equals("200"))return 200;
                    if(mode.equals("416"))return 416;
                    if(mode.equals("redirect"))return 302;
                    return 206;
                }
                public String getHeaderField(String name){
                    if(name.equals("Location"))return "https://example.com/other";
                    if(name.equals("Content-Range"))return "bytes "+first+"-"+last+"/"+(mode.equals("bad")?4:payload.length);
                    return null;
                }
                public long getContentLengthLong(){return last-first+1;}
                public InputStream getInputStream(){
                    return new InputStream(){
                        int pos=first;
                        public int read(){throw new AssertionError();}
                        public int read(byte[] b,int off,int len)throws IOException{
                            if(pos>last)return -1;
                            if(mode.equals("timeouts") && pos==123 && first==0)throw new SocketTimeoutException();
                            if(mode.equals("timeouts") && pos==10123 && first==10000)return -1;
                            int n=Math.min(123,Math.min(last-pos+1,len));
                            System.arraycopy(payload,pos,b,off,n);
                            pos+=n;delivered.addAndGet(n);return n;
                        }
                    };
                }
                public void disconnect(){active.decrementAndGet();}
                public void connect(){}
                public boolean usingProxy(){return false;}
                public String getCipherSuite(){return "";}
                public Certificate[] getLocalCertificates(){return null;}
                public Certificate[] getServerCertificates(){return null;}
            };
        }
    }

    static void run(Server server,String sha)throws Exception{
        ReleaseDownload download=new ReleaseDownload(folder,URL,payload.length,sha,"test",()->server,(n,s)->{
            assert n>=0 && n<=100;
        });
        try{
            assert digest.equals(download.download(part));
            assert Arrays.equals(Files.readAllBytes(part.toPath()),payload);
        }finally{assert server.active.get()==0;}
    }
    static void reject(Server server)throws Exception{
        try{run(server,digest);throw new AssertionError();}
        catch(ReleaseDownload.Problem expected){}
    }

    public static void main(String[] args)throws Exception{
        if(!ReleaseDownloadTest.class.desiredAssertionStatus())throw new AssertionError("Run with -ea");
        new Random(7).nextBytes(payload);
        StringBuilder hash=new StringBuilder("sha256:");
        for(byte b:MessageDigest.getInstance("SHA-256").digest(payload))hash.append(String.format("%02x",b&255));
        digest=hash.toString();
        folder=Files.createTempDirectory("download-test").toFile();
        part=new File(folder,"out");
        Server server=new Server("timeouts");
        run(server,digest);
        assert server.ranges.contains("bytes=123-9999");
        assert server.ranges.contains("bytes=10123-20000");
        assert server.delivered.get()==payload.length;
        for(String mode:new String[]{"200","416"}){
            server=new Server(mode);
            run(server,digest);
            assert Collections.frequency(server.ranges,null)==1;
        }
        server=new Server("legacy");run(server,"");
        assert server.ranges.size()==1 && server.ranges.get(0)==null;
        reject(new Server("bad"));
        reject(new Server("redirect"));
        File cache=new File(folder,"release-parts");
        String prefix=digest.substring(7)+"-"+payload.length+"-4-";
        File wrong=new File(cache,"previous");
        Files.write(wrong.toPath(),new byte[]{1});
        Files.write(new File(cache,prefix+0).toPath(),new byte[]{33,44});
        reject(new Server("corrupt"));
        assert cache.list().length==0;
        for(int i=0;i<4;i++)Files.write(new File(cache,prefix+i).toPath(),
            Arrays.copyOfRange(payload,i*payload.length/4,(i+1)*payload.length/4));
        server=new Server("local");run(server,digest);
        assert server.ranges.isEmpty();
        assert ReleaseDownload.label(1000000,11000000,1000000,false).contains("0:10");
        assert ReleaseDownload.label(1000000,11000000,0,false).contains("Ожидаем");
        Files.delete(part.toPath());Files.delete(cache.toPath());Files.delete(folder.toPath());
        System.out.println("OK parallel, timeout/EOF resume, no duplicate bytes, 200/416 fallback, legacy, redirect, digest, cached-only, ETA");
    }
}
