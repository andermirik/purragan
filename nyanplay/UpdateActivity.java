package dev.univ.nyanplay;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.*;
import android.net.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import dev.univ.nyanui.NyanHome;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

public final class UpdateActivity extends Activity {
    // Keep the receiver's explicit component working across independent APK updates.
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        startActivity(new Intent(this,PlaySettings.class).putExtra("updates",true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}

final class UpdatePanel extends android.content.ContextWrapper {
    static final int INSTALL=128;
    private final PlaySettings host;
    private final TextView sync;
    private final LinearLayout history;
    private final android.util.AtomicFile cache;
    private final ProgressBar progress;
    private JSONArray catalog;
    private boolean loading,started,offline;
    boolean installing;

    UpdatePanel(PlaySettings host,NyanHome screen,LinearLayout content,TextView sync){
        super(host);
        this.host=host;
        this.screen=screen;
        this.sync=sync;
        try {own=getPackageManager().getPackageInfo(getPackageName(),PackageManager.GET_SIGNATURES);}
        catch(PackageManager.NameNotFoundException impossible){throw new IllegalStateException(impossible);}
        archive=new File(getFilesDir(),"update.apk");
        cache=new android.util.AtomicFile(new File(getCacheDir(),"releases.json"));
        status=line(content,"",21,NyanHome.DIM,0);
        progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(NyanHome.MINT));
        content.addView(progress,-1,screen.px(12));
        progress.setVisibility(View.GONE);
        rows=column(content);
        history=new LinearLayout(host);
        history.setOrientation(LinearLayout.VERTICAL);
    }
    void attachHistory(LinearLayout list){list.addView(history,-1,-2);}
    private LinearLayout column(LinearLayout parent){
        LinearLayout view=new LinearLayout(host);
        view.setOrientation(LinearLayout.VERTICAL);
        parent.addView(view,-1,-2);
        return view;
    }
    private TextView line(LinearLayout parent,String value,int size,int color,int gap){
        TextView view=screen.label(value,size,color);
        view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        view.setPadding(0,screen.px(gap),0,0);
        parent.addView(view,-1,-2);
        return view;
    }
    private void button(String text,Runnable action){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,screen.px(68));
        lp.topMargin=screen.px(12);
        rows.addView(screen.button(text,rows.getChildCount()==0,action),lp);
    }
    private void post(Runnable action){host.runOnUiThread(()->{
        if(!closed && !host.isDestroyed() && !host.isFinishing())action.run();
    });}
    void close(){
        closed=true;
        if(task!=null)task.cancel(true);
    }
    void resume(){
        if(!started || (offline && !installing))refresh();
    }
    private void busy(boolean downloading){
        installing=downloading;
        sync.setEnabled(!loading && !installing);
        sync.setAlpha(sync.isEnabled()?1f:.5f);
        progress.setVisibility(installing?View.VISIBLE:View.GONE);
    }
    private static final String API="https://api.github.com/repos/andermirik/purragan/releases?per_page=30";
    private static final String BASE="https://github.com/andermirik/purragan/releases/download/";
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private NyanHome screen;
    private LinearLayout rows;
    private TextView status;
    private PackageInfo own;
    private volatile boolean closed;
    private Future<?> task;
    private File archive;
    private static class Problem extends IOException {Problem(String message){super(message);}}

    private Network wifi() throws Problem {
        ConnectivityManager cm=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        Network found=null;
        if(!LocalWifiService.internetSwitching()){
            for(Network n:cm.getAllNetworks()){
                NetworkCapabilities c=cm.getNetworkCapabilities(n);
                if(c!=null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){
                    if(found!=null)throw new Problem("Выберите одну сеть Wi-Fi и повторите проверку.");
                    found=n;
                }
            }
        }
        if(found==null)throw new Problem("Нет подключения к Wi-Fi.");
        return found;
    }
    private void check(Network n) throws IOException {
        if(closed || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        if(!n.equals(wifi()))throw new Problem("Сеть сменилась. Обновите список.");
    }
    private void transfer(Network n,String address,OutputStream output,long size) throws Exception {
        URL url=new URL(address);
        for(int hop=0;hop<=5;hop++){
            check(n);
            String host=url.getHost();
            if(!"https".equals(url.getProtocol()) || url.getUserInfo()!=null || url.getPort()!=-1 ||
                    !(host.equals("github.com") || host.equals("api.github.com") || host.endsWith(".githubusercontent.com")))
                throw new Problem("GitHub вернул неподходящий адрес.");
            HttpsURLConnection http=(HttpsURLConnection)n.openConnection(url);
            try {
                http.setRequestProperty("User-Agent","Purragan/"+own.versionName);
                http.setUseCaches(false);
                http.setConnectTimeout(12000);
                http.setReadTimeout(30000);
                http.setInstanceFollowRedirects(false);
                int code=http.getResponseCode();
                if(code>=300 && code<400 && http.getHeaderField("Location")!=null){
                    url=new URL(url,http.getHeaderField("Location"));continue;
                }
                if(code!=200)throw new Problem(code==404?"Релиз или файл не найден.":"GitHub ответил HTTP "+code+". Повторите позже.");
                long total=0;
                int percent=-1;
                byte[] buf=new byte[65536];
                try(InputStream input=http.getInputStream()){
                    for(int count;(count=input.read(buf))!=-1;){
                        if(closed || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        total+=count;
                        if(total>(size>0?size:4194304))throw new Problem("Размер ответа не совпал с ожидаемым.");
                        output.write(buf,0,count);
                        if(size>0 && percent!=(int)(total*100/size)){
                            percent=(int)(total*100/size);
                            final int value=percent;
                            post(()->{progress.setProgress(value);status.setText("Загружаем обновление   ·   "+value+" %");});
                        }
                    }
                }
                if(size>0 && total!=size)throw new Problem("Файл загружен не полностью.");
                check(n);return;
            } finally {http.disconnect();}
        }
        throw new Problem("Слишком много перенаправлений.");
    }
    private void failed(Exception e){
        post(()->{
            loading=false;
            show(catalog,false);
            offline=true;
            status.setText(e instanceof Problem?e.getMessage():"Загрузка прервалась. Проверьте Wi-Fi и попробуйте снова.");
        });
    }
    void refresh(){
        if(loading || installing)return;
        started=true;
        loading=true;
        busy(false);
        rows.removeAllViews();
        history.removeAllViews();
        status.setText("Установлена "+own.versionName+"    ·    Загружаем список…");
        task=worker.submit(()->{
            try {
                if(archive.isFile()){
                    PackageInfo cached=getPackageManager().getPackageArchiveInfo(archive.getPath(),0);
                    if(cached==null || cached.getLongVersionCode()<=own.getLongVersionCode())archive.delete();
                }
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                transfer(wifi(),API,data,0);
                JSONArray list=new JSONArray(data.toString("UTF-8"));
                FileOutputStream out=null;
                try {
                    out=cache.startWrite();
                    data.writeTo(out);
                    cache.finishWrite(out);
                }catch(IOException ignored){if(out!=null)cache.failWrite(out);}
                post(()->show(list,false));
            }catch(Exception e){
                JSONArray saved=null;
                try{saved=new JSONArray(new String(cache.readFully(),"UTF-8"));}catch(Exception ignored){}
                final JSONArray fallback=saved;
                post(()->{
                    show(fallback,true);
                    if(fallback==null && e instanceof Problem)status.setText(e.getMessage());
                });
            }
        });
    }
    private LinearLayout feature(){
        LinearLayout panel=column(rows);
        int p=screen.px(24);
        panel.setPadding(p,p,p,p);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(0xff162534);
        bg.setCornerRadius(screen.px(22));
        panel.setBackground(bg);
        ((LinearLayout.LayoutParams)panel.getLayoutParams()).topMargin=screen.px(20);
        return panel;
    }
    private void installed(){
        LinearLayout panel=feature();
        line(panel,"Purragan "+own.versionName,31,NyanHome.WHITE,0);
        int resource=getResources().getIdentifier("changes_"+own.versionName.replace('.','_'),"string",getPackageName());
        if(resource!=0){
            line(panel,"Что нового",22,NyanHome.MINT,16);
            TextView notes=line(panel,getString(resource),21,NyanHome.WHITE,8);
            notes.setTypeface(android.graphics.Typeface.DEFAULT);
            notes.setLineSpacing(screen.px(5),1f);
        }
    }

    private void show(JSONArray list,boolean stale){
        loading=false;
        busy(false);
        offline=stale;
        catalog=list;
        rows.removeAllViews();
        history.removeAllViews();
        status.setText("Установлена "+own.versionName+(stale?"    ·    Список сохранён ранее":""));
        if(list==null){
            status.setText("Не удалось загрузить список версий");
            installed();
            line(rows,"Подключитесь к интернету, чтобы увидеть доступные обновления.",21,NyanHome.DIM,18);
            return;
        }
        boolean first=true;
        for(int i=0;i<list.length();i++){
            JSONObject r=list.optJSONObject(i);
            if(r==null || r.optBoolean("draft") || r.optBoolean("prerelease"))continue;
            String tag=r.optString("tag_name");
            JSONArray assets=r.optJSONArray("assets");
            if(assets==null)continue;
            JSONObject chosen=null;
            for(int j=0;j<assets.length();j++){
                JSONObject a=assets.optJSONObject(j);
                if(a!=null && "Purragan.apk".equalsIgnoreCase(a.optString("name"))){
                    if(chosen!=null){chosen=null;break;}
                    chosen=a;
                }
            }
            if(chosen==null)continue;
            String url=chosen.optString("browser_download_url"),digest=chosen.isNull("digest")?"":chosen.optString("digest");
            long size=chosen.optLong("size");
            if(!url.equals(BASE+tag+"/"+chosen.optString("name")) || size<=0 || size>Integer.MAX_VALUE)continue;
            String version=ReleaseNotes.version(tag);
            Integer order=ReleaseNotes.compare(tag,own.versionName);
            boolean offer=order==null||order>0;
            String date=ReleaseNotes.date(r.optString("published_at"));
            String detail=(date.isEmpty()?"":date+"    ·    ")+Math.max(1,Math.round(size/1048576d))+" МБ";
            String notes=ReleaseNotes.plain(r.isNull("body")?"":r.optString("body"));
            LinearLayout parent;
            if(first && order!=null && order<0){
                installed();
                first=false;
            }
            if(first){
                parent=feature();
                String heading=offer?"Purragan "+version:order==0&&!stale?"У вас последняя версия":"Версия "+version;
                line(parent,heading,31,NyanHome.WHITE,0);
                line(parent,detail,20,NyanHome.DIM,4);
                first=false;
            }else{
                if(history.getChildCount()==0)line(history,"История версий",27,NyanHome.WHITE,28);
                TextView title=line(history,"",23,NyanHome.WHITE,0);
                title.setMinHeight(screen.px(74));
                parent=column(history);
                parent.setVisibility(View.GONE);
                String caption=version+"    ·    "+(order!=null&&order==0?"Установлена":detail);
                title.setText(caption+"     ＋");
                title.setFocusable(true);
                title.setOnClickListener(v->{
                    boolean expand=parent.getVisibility()!=View.VISIBLE;
                    parent.setVisibility(expand?View.VISIBLE:View.GONE);
                    title.setText(caption+(expand?"     −":"     ＋"));
                });
            }
            line(parent,"Что нового",22,NyanHome.MINT,16);
            TextView desc=line(parent,notes,21,NyanHome.WHITE,6);
            desc.setTypeface(android.graphics.Typeface.DEFAULT);
            desc.setLineSpacing(screen.px(3),1f);
            desc.setMaxLines(3);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView more=line(parent,"Читать полностью",21,NyanHome.MINT,0);
            more.setMinHeight(screen.px(56));
            more.setFocusable(true);
            more.setVisibility(View.GONE);
            desc.addOnLayoutChangeListener((view,l,t,rgt,b,oldL,oldT,oldR,oldB)->{
                android.text.Layout layout=desc.getLayout();
                if(layout!=null && layout.getLineCount()>0 && layout.getEllipsisCount(layout.getLineCount()-1)>0)more.setVisibility(View.VISIBLE);
            });
            more.setOnClickListener(v->{
                boolean expand=desc.getMaxLines()==3;
                desc.setMaxLines(expand?Integer.MAX_VALUE:3);
                more.setText(expand?"Свернуть":"Читать полностью");
            });
            if(offer && !stale){
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,screen.px(68));
                lp.topMargin=screen.px(16);
                parent.addView(screen.button("Установить "+version,true,()->download(url,size,digest)),lp);
            }
        }
        if(first){installed();line(rows,"Доступных версий пока нет",22,NyanHome.DIM,16);}
        if(stale)line(rows,"Для установки подключитесь к интернету и обновите список.",21,NyanHome.DIM,12);
    }
    private void download(String url,long size,String digest){
        if(loading || installing)return;
        rows.removeAllViews();
        history.removeAllViews();
        busy(true);
        progress.setProgress(0);
        status.setText("Начинаем загрузку…");
        task=worker.submit(()->{
            File part=new File(getFilesDir(),"update.part.apk");
            try {
                if(part.exists() && !part.delete())throw new IOException();
                if(archive.getParentFile().getUsableSpace()<2*size)throw new Problem("Освободите место для загрузки и установки.");
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new java.security.DigestOutputStream(new FileOutputStream(part),hash)){
                    transfer(wifi(),url,out,size);
                }
                post(()->status.setText("Проверяем подпись и версию…"));
                StringBuilder hex=new StringBuilder("sha256:");
                for(byte b:hash.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                if(!digest.isEmpty() && !digest.equalsIgnoreCase(hex.toString()))throw new Problem("Контрольная сумма APK не совпала.");
                PackageInfo next=getPackageManager().getPackageArchiveInfo(part.getPath(),PackageManager.GET_SIGNATURES);
                if(next==null || !own.packageName.equals(next.packageName) || !ReceiverInstaller.sameSigner(next.signatures,own.signatures))
                    throw new Problem("Подпись или имя пакета не совпадает с Purragan.");
                if(next.getLongVersionCode()<=own.getLongVersionCode())throw new Problem("Уже установлена эта или более новая версия.");
                if(closed || !part.renameTo(archive))throw new IOException();
                post(()->{
                    if(host.updatesVisible() && host.hasWindowFocus())install(hex.toString(),next);
                    else ready(hex.toString(),next);
                });
            } catch(Exception e){failed(e);}
            finally {part.delete();}
        });
    }
    private void ready(String expected,PackageInfo verified){
        rows.removeAllViews();
        progress.setVisibility(View.GONE);
        status.setText("Готово к установке   ·   "+own.versionName+" → "+verified.versionName);
        button("Установить "+verified.versionName,()->install(expected,verified));
        button("К списку версий",()->show(catalog,false));
    }
    private void install(String expected,PackageInfo verified){
        try {
            if(!getPackageManager().canRequestPackageInstalls()){
                ready(expected,verified);
                status.setText("Разрешите установку из Purragan, затем вернитесь и нажмите «Установить».");
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));
                return;
            }
            rows.removeAllViews();
            status.setText("Проверяем файл перед установкой…");
            task=worker.submit(()->{
                try {
                    MessageDigest hash=MessageDigest.getInstance("SHA-256");
                    try(InputStream in=new FileInputStream(archive)){
                        byte[] bytes=new byte[65536];
                        for(int count;(count=in.read(bytes))!=-1;)hash.update(bytes,0,count);
                    }
                    StringBuilder actual=new StringBuilder("sha256:");
                    for(byte b:hash.digest())actual.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                    if(!expected.equals(actual.toString()))throw new Problem("Файл изменился. Скачайте обновление заново.");
                    post(()->{
                        ready(expected,verified);
                        if(host.updatesVisible() && host.hasWindowFocus())launchInstaller();
                    });
                } catch(Exception e){failed(e);}
            });
        } catch(RuntimeException denied){ready(expected,verified);status.setText("Android не открыл настройки установки.");}
    }
    private void launchInstaller(){
        try {
            host.startActivityForResult(new Intent(Intent.ACTION_INSTALL_PACKAGE,Uri.parse("content://dev.univ.nyanplay.receiver/update.apk"))
                    .putExtra(Intent.EXTRA_RETURN_RESULT,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),INSTALL);
        } catch(RuntimeException denied){status.setText("Android не открыл установщик. Проверьте разрешение на установку.");}
    }
    void result(int result){
        if(result==Activity.RESULT_OK){
            rows.removeAllViews();
            busy(false);
            status.setText("Обновление установлено. Откройте Purragan заново.");
        }else status.setText("Установка не завершена. Файл уже загружен.");
    }
}
