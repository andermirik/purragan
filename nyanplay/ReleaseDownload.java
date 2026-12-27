package dev.univ.nyanplay;

import java.io.*;
import java.net.*;
import java.security.*;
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
    static class Problem extends IOException { Problem(String text){super(text);} }
    private static class WholeFile extends IOException {}
    private static final int LANES=4;
    private final File folder;
    private final String url,digest,agent;
    private final long size;
    private final Routes routes;
    private final Progress progress;
    private final AtomicLong bytes=new AtomicLong();
    private final AtomicInteger recovering=new AtomicInteger();
    private final File[] pieces;
    private volatile boolean stopping;

    ReleaseDownload(File dir,String url,long size,String digest,String agent,Routes routes,Progress progress){
        this.folder=new File(dir,"release-parts");
        this.url=url;
        this.size=size;
        this.digest=digest.toLowerCase(Locale.ROOT);
        this.agent=agent;
        this.routes=routes;
        this.progress=progress;
        this.pieces=new File[(int)Math.min(size,LANES)];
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
                if(range!=null && (code==200 || code==416))throw new WholeFile();
                if(code!=(range==null?200:206)){
                    if(code==408 || code>=500)throw new IOException("HTTP "+code);
                    throw new Problem(code==404?"Файл не найден. Обновите список.":"GitHub ответил HTTP "+code+". Повторите позже.");
                }
                keep=true;
                return http;
            }finally{if(!keep)http.disconnect();}
        }
        throw new Problem("Слишком много перенаправлений.");
    }

    private long offset(int i){return size*i/pieces.length;}
    private void clear() throws IOException {
        File[] old=folder.listFiles();
        if(old!=null)for(File f:old)if(!f.delete())throw new Problem("Не удалось очистить предыдущую загрузку.");
    }
    private void prepare(boolean partial) throws IOException {
        if(!folder.isDirectory() && !folder.mkdirs())throw new Problem("Не удалось создать папку загрузки.");
        String key=partial?digest.substring(7)+"-"+size+"-"+pieces.length+"-":"";
        File[] old=folder.listFiles();
        if(old!=null)for(File f:old){
            if((!partial || !f.getName().startsWith(key)) && !f.delete())
                throw new Problem("Не удалось удалить старые части.");
        }
        bytes.set(0);
        if(partial)for(int i=0;i<pieces.length;i++){
            File f=pieces[i]=new File(folder,key+i);
            if(f.length()>offset(i+1)-offset(i) && !f.delete())throw new IOException();
            bytes.addAndGet(f.length());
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

    private void fetch(int lane,File dest,boolean partial) throws Exception {
        long start=partial?offset(lane):0,end=partial?offset(lane+1):size;
        for(int attempt=0;;attempt++){
            check();
            long position=start+(partial?dest.length():0);
            if(position==end)return;
            if(!partial)bytes.set(0);
            String range=partial?"bytes="+position+"-"+(end-1):null;
            try {
                Route route=routes.current();
                HttpsURLConnection http=connect(route,url,agent,range,12000);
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
                        for(int count;(count=input.read(buffer))!=-1;){
                            check();
                            if(count>remaining)throw new Problem("Размер обновления не совпал.");
                            try{out.write(buffer,0,count);}catch(IOException e){throw diskError();}
                            bytes.addAndGet(count);
                            remaining-=count;
                        }
                        if(remaining!=0)throw new EOFException();
                    }
                    route.check();
                    return;
                }finally{http.disconnect();}
            }catch(WholeFile | Problem fatal){throw fatal;}
            catch(IOException unavailable){
                check();
                if(attempt>=4)throw new Problem(partial?
                    "Загрузка прервалась. Нажмите «Установить», чтобы продолжить с сохранённого места.":
                    "Загрузка прервалась. Проверьте Wi-Fi и повторите.");
                recovering.incrementAndGet();
                try{Thread.sleep(1000L<<attempt);}finally{recovering.decrementAndGet();}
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

    private void runLanes(File part,boolean partial) throws Exception {
        int count=partial?pieces.length:1;
        stopping=false;
        ExecutorService pool=Executors.newFixedThreadPool(count);
        CompletionService<Void> done=new ExecutorCompletionService<>(pool);
        long last=bytes.get(),time=System.nanoTime(),rate=0;
        try{
            progress.report((int)(last*100/size),last>0?"Продолжаем с "+last*100/size+"%":"Подключаемся к GitHub…");
            for(int i=0;i<count;i++){
                final int lane=i;
                done.submit(()->{fetch(lane,partial?pieces[lane]:part,partial);return null;});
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
        prepare(partial);
        try{runLanes(part,partial);}
        catch(WholeFile ignored){
            check();
            partial=false;
            prepare(false);
            runLanes(part,false);
        }
        check();
        progress.report(100,"Проверяем файл и подпись…");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[65536];
        try(OutputStream out=partial?new FileOutputStream(part):null){
            for(File source:partial?pieces:new File[]{part}){
                try(InputStream input=new FileInputStream(source)){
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
