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
    static byte[] payload=new byte[40003];
    static String digest;
    static File folder,part;
    static class Server implements ReleaseDownload.Route {
        final List<String> ranges=Collections.synchronizedList(new ArrayList<>());
        final AtomicInteger active=new AtomicInteger();
        final AtomicLong delivered=new AtomicLong();
        final String mode;
        final CountDownLatch parallel=new CountDownLatch(4);
        final CountDownLatch moreWork=new CountDownLatch(1);
        final AtomicInteger publicRequests=new AtomicInteger(),cdnRequests=new AtomicInteger();
        final AtomicInteger rejected=new AtomicInteger(),tailRequests=new AtomicInteger();
        final Thread owner=Thread.currentThread();
        final AtomicBoolean cancelled=new AtomicBoolean();
        Server(String mode){this.mode=mode;}
        public void check()throws IOException{}
        void afterRead()throws IOException{}
        public HttpsURLConnection open(URL url){
            active.incrementAndGet();
            return new HttpsURLConnection(url){
                int first,last;
                boolean throttled;
                String range;
                public int getResponseCode()throws IOException {
                    assert getReadTimeout()==12000;
                    assert getRequestProperty("Accept-Encoding").equals("identity");
                    range=getRequestProperty("Range");
                    ranges.add(range);
                    if(range==null){last=payload.length-1;return 200;}
                    String[] endpoints=range.substring(6).split("-");
                    first=Integer.parseInt(endpoints[0]);last=Integer.parseInt(endpoints[1]);
                    if(mode.equals("cdn")){
                        if(url.getHost().equals("github.com")){publicRequests.incrementAndGet();return 302;}
                        assert url.getHost().equals("release-assets.githubusercontent.com");
                        if(cdnRequests.incrementAndGet()==5)return 403;
                    }
                    if(mode.equals("timeouts") || mode.equals("help") || mode.equals("cdn")){
                        parallel.countDown();
                        try{if(!parallel.await(3,TimeUnit.SECONDS))throw new AssertionError();}
                        catch(InterruptedException e){throw new InterruptedIOException();}
                    }
                    if(mode.equals("help")){
                        // An idle worker must claim a fifth range while the first is still active.
                        if(ranges.size()>4)moreWork.countDown();
                        if(first==0)try{if(!moreWork.await(3,TimeUnit.SECONDS))throw new AssertionError();}
                        catch(InterruptedException e){throw new InterruptedIOException();}
                    }
                    if(mode.equals("200"))return 200;
                    if(mode.startsWith("416") && last==payload.length-1){
                        if(rejected.incrementAndGet()==1 || mode.equals("416"))return 416;
                    }
                    throttled=(mode.equals("slow") || mode.equals("late-slow")) &&
                            last==payload.length-1 && tailRequests.incrementAndGet()==1;
                    if(mode.equals("redirect"))return 302;
                    return 206;
                }
                public String getHeaderField(String name){
                    if(name.equals("Location"))return mode.equals("cdn")?
                        "https://release-assets.githubusercontent.com/temporary":"https://example.com/other";
                    if(name.equals("Content-Range")){
                        boolean bad=mode.equals("bad") || ((mode.equals("bad-tail") || mode.equals("416-changed")) && last==payload.length-1);
                        return "bytes "+first+"-"+last+"/"+(bad?4:payload.length);
                    }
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
                            if(throttled)try{
                                if(mode.equals("slow"))Thread.sleep(320);
                                else if(last-pos+1<=65536){len=Math.min(len,4096);Thread.sleep(200);}
                            }catch(InterruptedException e){throw new InterruptedIOException();}
                            if(mode.equals("cancel") && pos!=first){
                                if(cancelled.compareAndSet(false,true))owner.interrupt();
                                try{Thread.sleep(3000);throw new AssertionError();}
                                catch(InterruptedException e){throw new InterruptedIOException();}
                            }
                            int n=Math.min(mode.equals("timeouts")?123:65536,Math.min(last-pos+1,len));
                            System.arraycopy(payload,pos,b,off,n);
                            pos+=n;delivered.addAndGet(n);afterRead();return n;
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

    static void preparePayload()throws Exception{
        new Random(7).nextBytes(payload);
        StringBuilder hash=new StringBuilder("sha256:");
        for(byte b:MessageDigest.getInstance("SHA-256").digest(payload))hash.append(String.format("%02x",b&255));
        digest=hash.toString();
    }

    static void checkLargeDownload(File cache)throws Exception{
        payload=new byte[16*1024*1024+53];
        preparePayload();
        Server server=new Server("help");
        run(server,digest);
        assert server.moreWork.getCount()==0;
        assert server.delivered.get()==payload.length;
        server=new Server("cdn");
        run(server,digest);
        assert server.cdnRequests.get()>5;
        assert server.publicRequests.get()==5; // one redirect per lane + one refresh
        assert server.delivered.get()==payload.length;
        server=new Server("slow");
        run(server,digest);
        assert server.tailRequests.get()==2:"slow tail must retry the remaining bytes once";
        assert server.delivered.get()==payload.length:"slow tail repeated data";
        server=new Server("416-once");
        run(server,digest);
        assert server.rejected.get()==2 && !server.ranges.contains(null);
        assert server.delivered.get()==payload.length;
        // Simulate 1.15.26 having completed three quarters and part of the fourth.
        String prefix=digest.substring(7)+"-"+payload.length+"-4-";
        int saved=3*payload.length/4+7881;
        for(int i=0;i<4;i++)Files.write(new File(cache,prefix+i).toPath(),
            Arrays.copyOfRange(payload,i*payload.length/4,Math.min(saved,(i+1)*payload.length/4)));
        server=new Server("legacy-parts");
        run(server,digest);
        assert server.ranges.size()>=4;
        assert server.delivered.get()==payload.length-saved;

        for(String mode:new String[]{"bad-tail","cancel","416","416-changed"}){
            server=new Server(mode);
            if(!mode.equals("cancel"))reject(server);
            else{
                try{run(server,digest);throw new AssertionError();}
                catch(InterruptedException | InterruptedIOException expected){Thread.interrupted();}
            }
            if(mode.startsWith("416")){
                assert server.rejected.get()==2:"retry only once via public URL";
                assert !server.ranges.contains(null):"416 must not trigger full download";
            }
            long retained=0;
            for(File piece:cache.listFiles())retained+=piece.length();
            assert retained>0 && retained<payload.length;
            server=new Server("resume");
            run(server,digest);
            assert server.delivered.get()==payload.length-retained;
            assert cache.list().length==0;
        }
    }

    public static void main(String[] args)throws Exception{
        if(!ReleaseDownloadTest.class.desiredAssertionStatus())throw new AssertionError("Run with -ea");
        preparePayload();
        folder=Files.createTempDirectory("download-test").toFile();
        part=new File(folder,"out");
        Server server=new Server("timeouts");
        run(server,digest);
        assert server.ranges.contains("bytes=123-9999");
        assert server.ranges.contains("bytes=10123-20000");
        assert server.delivered.get()==payload.length;
        server=new Server("200");
        run(server,digest);
        assert Collections.frequency(server.ranges,null)==1;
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
        checkLargeDownload(cache);
        // The last 1 MiB request transfers 960 KiB at full speed before
        // dropping to 4 KiB every 200 ms. A whole-request average misses it.
        payload=new byte[4*1024*1024];
        preparePayload();
        server=new Server("late-slow");
        run(server,digest);
        assert server.tailRequests.get()==2 && server.ranges.size()==5:server.ranges;
        int resumed=Integer.parseInt(server.ranges.get(4).substring(6).split("-")[0]);
        assert resumed>payload.length-65536 && resumed<payload.length-20480:resumed;
        assert server.delivered.get()==payload.length;
        Files.delete(part.toPath());Files.delete(cache.toPath());Files.delete(folder.toPath());
        System.out.println("OK parallel, timeout/EOF resume, no duplicate bytes, 200 fallback, targeted 416 retry, legacy, redirect, digest, cached-only, ETA, work sharing, slow tail, CDN expiry, cancellation");
    }
}
