package dev.univ.nyanplay;

import android.content.Context;
import android.util.Log;
import java.io.*;
import java.util.concurrent.*;

final class VoicePack {
    private static final ExecutorService files=Executors.newSingleThreadExecutor();
    private static volatile Future<?> current;
    static volatile String status="";
    static volatile boolean busy;
    private static volatile boolean cancel;
    private static volatile VoiceFiles catalog;

    static synchronized VoiceFiles catalog(Context context)throws IOException {
        if(catalog==null)catalog=new VoiceFiles(new File(context.getNoBackupFilesDir(),"voice"),
                context.getAssets().open("voice.txt"));
        return catalog;
    }

    static boolean ready(Context context){
        try{return catalog(context).missing()==0;}
        catch(IOException e){
            Log.w("Purragan","Voice manifest unavailable");
            return false;
        }
    }

    static void cancel(){
        if(busy){
            cancel=true;
            status="Останавливаем загрузку…";
            Future<?> work=current;
            if(work!=null)work.cancel(true);
        }
    }

    static synchronized void change(Context context,boolean remove) {
        if(busy || VoiceService.enabled(context) || VoiceService.restoring())return;
        Context app=context.getApplicationContext();
        busy=true;
        cancel=false;
        status=remove?"Удаляем файлы…":"Подключаемся…";
        files.execute(()->{
            try{
                VoiceFiles pack=catalog(app);
                if(remove){
                    VoiceFiles.remove(pack.root);
                    status="";
                    return;
                }
                FutureTask<Void> job=new FutureTask<>(()->{
                    long total=pack.missing();
                    pack.install((p,archive)->{
                        if(cancel)throw new InterruptedIOException();
                        long before=total-pack.missing();
                        String url=UpdatePanel.BASE+p.tag+"/"+p.name+".zip";
                        ReleaseDownload transfer=new ReleaseDownload(pack.root,url,p.bytes,"sha256:"+p.digest,
                                "Purragan/"+p.tag,()->UpdatePanel.route(app,()->cancel),(percent,label)->{
                            long progress=100*before+p.bytes*percent;
                            if(!cancel)status=percent==100?"Проверяем и распаковываем…":
                                "Загрузка "+progress/total+" %    ·    "+label;
                        });
                        transfer.download(archive);
                    });
                    return null;
                });
                current=job;
                if(cancel)job.cancel(false);
                job.run();
                job.get();
                status=""; // Settings derives readiness from the files, including after repair.
            }catch(Exception e){
                Throwable cause=e instanceof ExecutionException?e.getCause():e;
                if(!cancel)Log.w("Purragan","Voice files: "+cause.getClass().getSimpleName());
                status=cancel?(catalog!=null && catalog.missing()==0?"":"Загрузка остановлена. Можно продолжить.") :
                    cause instanceof ReleaseDownload.Problem?cause.getMessage():
                    "Не удалось подготовить пакет. Проверьте Wi-Fi и свободное место.";
            }finally{current=null;busy=false;}
        });
    }
}
