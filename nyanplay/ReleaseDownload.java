package dev.univ.nyanplay;

import java.io.*;
import java.net.*;
import java.security.*;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.net.ssl.HttpsURLConnection;

/** One instance per APK. UpdatePanel's single worker owns the directory across sessions. */
final class ReleaseDownload {
    interface Route {
        HttpsURLConnection open(URL url) throws IOException;
        void check() throws IOException;
    }
    interface Routes { Route current() throws IOException; }
    interface Progress { void report(int percent,String label); }
    static class Problem extends IOException {
        Problem(String text){super(text);}
        Problem(String text,IOException cause){super(text,cause);}
    }
    private static class WholeFile extends IOException {}
    private static class RangeRefused extends Problem {
        RangeRefused(){super("Сервер отклонил часть файла. Обновите список версий. Скачанные части сохранены.");}
    }
    private static class Expired extends Problem { Expired(String text){super(text);} }
    private static final int LANES=4;
    private static final long RANGE_SIZE=4L*1024*1024;
    private static class Piece {
        final File file;
        final long start,end,remaining;
        Piece(File file,long start,long end,long saved){
            this.file=file;this.start=start;this.end=end;
            remaining=end-start-saved;
        }
    }
    private final File folder;
    private final String url,digest,agent;
    private final long size;
    private final Routes routes;
    private final Progress progress;
    private final AtomicLong bytes=new AtomicLong();
    private final AtomicInteger recovering=new AtomicInteger();
    private final ArrayList<Piece> pieces=new ArrayList<>();
    private volatile boolean stopping;
    private volatile long tailRate;

    ReleaseDownload(File dir,String url,long size,String digest,String agent,Routes routes,Progress progress){
        this.folder=new File(dir,"release-parts");
        this.url=url;
        this.size=size;
        this.digest=digest.toLowerCase(Locale.ROOT);
        this.agent=agent;
        this.routes=routes;
        this.progress=progress;
    }

    private void check() throws InterruptedIOException {
        if(stopping || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
    }

    // Re-resolve the public URL on every retry. Never persist signed redirect URLs.
    static HttpsURLConnection connect(Route route,String address,String agent,String range,int timeout) throws IOException {
        URL target=new URL(address);
        for(int hop=0;hop<=5;hop++){
            route.check();
            String host=target.getHost();
            if(!"https".equals(target.getProtocol()) || target.getUserInfo()!=null || target.getPort()!=-1 ||
                    !(host.equals("github.com") || host.equals("api.github.com") || host.endsWith(".githubusercontent.com")))
                throw new Problem("GitHub вернул неподходящий адрес.");
            HttpsURLConnection http=route.open(target);
            boolean keep=false;
            try {
                http.setRequestProperty("User-Agent",agent);
                http.setRequestProperty("Accept-Encoding","identity");
                if(range!=null)http.setRequestProperty("Range",range);
                http.setUseCaches(false);
                http.setConnectTimeout(12000);
                http.setReadTimeout(timeout);
                http.setInstanceFollowRedirects(false);
                int code=http.getResponseCode();
                if(code>=300 && code<400 && http.getHeaderField("Location")!=null){
                    target=new URL(target,http.getHeaderField("Location"));
                    continue;
                }
                if(range!=null && code==200)throw new WholeFile();
                if(range!=null && code==416)throw new RangeRefused();
                if(code!=(range==null?200:206)){
                    String message=code==404?"Файл не найден. Обновите список.":"GitHub ответил HTTP "+code+". Повторите позже.";
                    if(code==401 || code==403 || code==404 || code==410)throw new Expired(message);
                    if(code==408 || code>=500)throw new IOException("HTTP "+code);
                    throw new Problem(message);
                }
                keep=true;
                return http;
            }finally{if(!keep)http.disconnect();}
        }
        throw new Problem("Слишком много перенаправлений.");
    }

    private void clear() throws IOException {
        File[] old=folder.listFiles();
        if(old!=null)for(File f:old)if(!f.delete())throw new Problem("Не удалось очистить предыдущую загрузку.");
    }
    private static long savedBytes(File file,long capacity) throws IOException {
        long saved=file.length();
        if(saved<=capacity)return saved;
        if(!file.delete())throw diskError();
        return 0;
    }
    private void add(File file,long start,long end,long saved) {
        pieces.add(new Piece(file,start,end,saved));
        bytes.addAndGet(saved);
    }
    private void prepare(File part,boolean partial) throws IOException {
        if(!folder.isDirectory() && !folder.mkdirs())throw new Problem("Не удалось создать папку загрузки.");
        int lanes=(int)Math.min(size,LANES);
        String key=partial?digest.substring(7)+"-"+size+"-"+lanes+"-":"";
        File[] old=folder.listFiles();
        if(old!=null)for(File f:old){
            if((!partial || !f.getName().startsWith(key)) && !f.delete())
                throw new Problem("Не удалось удалить старые части.");
        }
        bytes.set(0);
        pieces.clear();
        if(!partial)pieces.add(new Piece(part,0,size,0));
        // Keep 1.15.26's four cached prefixes in place. Split only the missing
        // bytes, using absolute offsets so a later run can resume each range.
        long block=Math.max(RANGE_SIZE,size/128);
        for(int i=0;partial && i<lanes;i++){
            long start=size*i/lanes,end=size*(i+1)/lanes;
            File prefix=new File(folder,key+i);
            long saved=savedBytes(prefix,end-start);
            if(end-start<=block/2){
                add(prefix,start,end,saved);
                continue;
            }
            if(saved>0){
                add(prefix,start,start+saved,saved);
                start+=saved;
            }
            while(start<end){
                // Taper early enough to keep fast lanes busy while a slow one
                // finishes a full block. Absorb tiny remainders in the last job.
                long step=end-start>=3*block?block:block/2;
                while(step>block/8 && end-start<2*step)step/=2;
                long next=end-start<=step+step/2?end:start+step;
                File file=new File(folder,key+start+"-"+next);
                add(file,start,next,savedBytes(file,next-start));
                start=next;
            }
        }
        if(folder.getUsableSpace()<(partial?2*size-bytes.get():size))
            throw new Problem("Освободите место для загрузки и установки.");
    }

    private static Problem diskError(){
        return new Problem("Не удалось записать обновление. Проверьте свободное место на ГУ.");
    }
    private static FileOutputStream openPart(File file,boolean append) throws Problem {
        try{return new FileOutputStream(file,append);}
        catch(IOException e){throw diskError();}
    }

    private String fetch(Route route,Piece piece,boolean partial,String address) throws Exception {
        File dest=piece.file;
        long start=piece.start,end=piece.end;
        boolean restarted=false,previousDns=false;
        int failures=0;
        request:for(;;){
            check();
            long position=start+(partial?dest.length():0);
            if(position==end)return address;
            if(!partial)bytes.set(0);
            String range=partial?"bytes="+position+"-"+(end-1):null;
            try {
                HttpsURLConnection http;
                try{http=connect(route,address,agent,range,12000);}
                catch(Expired | WholeFile | RangeRefused stale){
                    // Retry a rejected range once, even on the first public
                    // request. A second 416 must leave all prefixes resumable.
                    if(url.equals(address) && !(stale instanceof RangeRefused))throw stale;
                    check();
                    address=url;
                    http=connect(route,url,agent,range,12000);
                }
                try {
                    String expected="bytes "+position+"-"+(end-1)+"/"+size;
                    String encoding=http.getContentEncoding();
                    long length=http.getContentLengthLong();
                    if((partial && !expected.equalsIgnoreCase(http.getHeaderField("Content-Range"))) ||
                            (length!=-1 && length!=end-position) ||
                            (encoding!=null && !"identity".equalsIgnoreCase(encoding)))
                        throw new Problem("Сервер вернул неверную часть файла. Обновите список.");
                    check();
                    try(InputStream input=http.getInputStream();FileOutputStream out=openPart(dest,partial)){
                        byte[] buffer=new byte[65536];
                        long remaining=end-position;
                        long windowStart=System.nanoTime(),windowRemaining=remaining;
                        for(int count;(count=input.read(buffer))!=-1;){
                            check();
                            if(count>remaining)throw new Problem("Размер обновления не совпал.");
                            try{out.write(buffer,0,count);}catch(IOException e){throw diskError();}
                            bytes.addAndGet(count);
                            remaining-=count;
                            if(!partial || restarted || remaining==0)continue;
                            // A fast prefix can hide a trickle at the very end.
                            // Compare only the latest full progress window, and
                            // only after a worker has run out of queued ranges.
                            long now=System.nanoTime(),elapsed=now-windowStart;
                            if(elapsed<500_000_000L)continue;
                            long rate=(windowRemaining-remaining)*1_000_000_000L/elapsed;
                            windowStart=now;
                            windowRemaining=remaining;
                            if(rate<tailRate/3 && remaining>rate){
                                // Close both streams and disconnect before this
                                // same worker resumes from the file length.
                                restarted=true;
                                address=url;
                                continue request;
                            }
                        }
                        if(remaining!=0)throw new EOFException();
                    }
                    route.check();
                    return http.getURL().toString();
                }finally{http.disconnect();}
            }catch(WholeFile | Problem fatal){throw fatal;}
            catch(IOException unavailable){
                check();
                route.check(); // preserve a lost Wi-Fi route for the reconnect action
                address=url;
                // Retry a transient DNS failure on the public URL. If it also
                // fails, preserve the cause so the UI can offer reconnection.
                boolean dns=unavailable instanceof UnknownHostException;
                if(failures>=4 || (dns && previousDns))throw new Problem(partial?
                    "Загрузка прервалась. Нажмите «Установить», чтобы продолжить с сохранённого места.":
                    "Загрузка прервалась. Проверьте Wi-Fi и повторите.",unavailable);
                previousDns=dns;
                recovering.incrementAndGet();
                try{Thread.sleep(1000L<<failures++);}finally{recovering.decrementAndGet();}
            }
        }
    }

    static String label(long received,long size,long rate,boolean retry){
        String prefix=retry?"Восстанавливаем связь":"Загрузка";
        String total=String.format(Locale.ROOT,"%s  %d%%  ·  %.1f / %.1f МБ",prefix,received*100/size,received/1e6,size/1e6);
        if(rate<=0)return total+"  ·  Ожидаем данные…";
        long sec=(size-received+rate-1)/rate;
        return total+String.format(Locale.ROOT,"  ·  %.2f Мбит/с  ·  осталось ≈ %d:%02d",rate*8e-6,sec/60,sec%60);
    }

    private void runLanes(boolean partial) throws Exception {
        // Assembly order is fixed, download order isn't. Start the big ranges
        // first and leave small ranges for the last available workers.
        ArrayList<Piece> work=new ArrayList<>();
        for(Piece piece:pieces)if(piece.remaining>0)work.add(piece);
        if(work.isEmpty())return;
        // Bind once to the chosen network. connect() still checks it before
        // every hop, and fetch() verifies it before accepting a complete part.
        Route route=routes.current();
        work.sort((a,b)->Long.compare(b.remaining,a.remaining));
        AtomicInteger next=new AtomicInteger();
        int count=Math.min(LANES,work.size());
        tailRate=0;
        stopping=false;
        ExecutorService pool=Executors.newFixedThreadPool(count);
        CompletionService<Void> done=new ExecutorCompletionService<>(pool);
        long last=bytes.get(),time=System.nanoTime(),rate=0;
        long initial=last,started=time;
        try{
            progress.report((int)(last*100/size),last>0?"Продолжаем с "+last*100/size+"%":"Подключаемся к GitHub…");
            for(int i=0;i<count;i++){
                done.submit(()->{
                    // This lane only. Revalidate each URL in connect(), never save it.
                    String address=url;
                    for(int index;(index=next.getAndIncrement())<work.size();)
                        address=fetch(route,work.get(index),partial,address);
                    return null;
                });
            }
            int pending=count;
            while(pending>0){
                Future<Void> result=done.poll(500,TimeUnit.MILLISECONDS);
                if(result!=null){
                    try{result.get();}
                    catch(ExecutionException failure){
                        Throwable cause=failure.getCause();
                        if(cause instanceof Exception)throw (Exception)cause;
                        throw failure;
                    }
                    if(partial && pending==count && count>1){
                        // The first worker is idle, so no unclaimed ranges remain.
                        // Exclude cached bytes from the per-lane baseline.
                        long elapsed=Math.max(1,System.nanoTime()-started);
                        tailRate=(bytes.get()-initial)*1_000_000_000L/elapsed/count;
                    }
                    pending--;
                }
                long now=System.nanoTime(),elapsed=now-time,current=bytes.get();
                if(elapsed>=1000000000L){
                    long instant=(long)((current-last)*1e9/elapsed);
                    rate=instant<=0?0:rate==0?instant:(rate*2+instant)/3;
                    time=now;last=current;
                }
                progress.report((int)(current*100/size),label(current,size,rate,recovering.get()>0));
            }
        }finally{
            stopping=true;
            pool.shutdownNow();
            boolean interrupted=false;
            while(!pool.isTerminated()){
                try{pool.awaitTermination(1,TimeUnit.SECONDS);}
                catch(InterruptedException stop){interrupted=true;}
            }
            stopping=false;
            if(interrupted)Thread.currentThread().interrupt();
        }
    }

    String download(File part) throws Exception {
        if(!digest.isEmpty() && !digest.matches("sha256:[a-f0-9]{64}"))throw new Problem("Некорректная контрольная сумма.");
        boolean partial=!digest.isEmpty();
        prepare(part,partial);
        try{runLanes(partial);}
        catch(WholeFile ignored){
            check();
            partial=false;
            prepare(part,false);
            runLanes(false);
        }
        check();
        progress.report(100,"Проверяем файл и подпись…");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[65536];
        try(OutputStream out=partial?new FileOutputStream(part):null){
            for(Piece piece:pieces){
                try(InputStream input=new FileInputStream(piece.file)){
                    for(int n;(n=input.read(buffer))!=-1;){
                        check();
                        sha.update(buffer,0,n);
                        if(out!=null)out.write(buffer,0,n);
                    }
                }
            }
        }
        catch(InterruptedIOException stopped){throw stopped;}
        catch(IOException e){throw diskError();}
        StringBuilder actual=new StringBuilder("sha256:");
        for(byte b:sha.digest())actual.append(String.format(Locale.ROOT,"%02x",b&255));
        if(part.length()!=size || (!digest.isEmpty() && !digest.equals(actual.toString()))){
            clear();
            throw new Problem("Контрольная сумма APK не совпала. Скачайте заново.");
        }
        clear();
        return actual.toString();
    }
}
