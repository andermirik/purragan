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
        status=line(content,"",21,Glass.SECONDARY,0);
        progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(Glass.ACCENT));
        content.addView(progress,-1,screen.px(12));
        progress.setVisibility(View.GONE);
        rows=column(content);
        history=new LinearLayout(host);
        history.setOrientation(LinearLayout.VERTICAL);
    }
    void showHistory(){
        if(history.getParent()!=null)return;
        if(history.getChildCount()==0){
            Toast.makeText(host,loading?"Загружаем список…":"Проверьте обновления для загрузки истории.",Toast.LENGTH_SHORT).show();
            return;
        }
        ScrollView scroll=new ScrollView(host);
        scroll.addView(history);
        LinearLayout container=new LinearLayout(host);
        container.addView(scroll,-1,-1);
        dev.univ.nyanui.NyanDialog dialog=new dev.univ.nyanui.NyanDialog(host,"История версий","",container);
        dialog.setOnDismissListener(d->scroll.removeView(history));
        dialog.show();
    }

    private void changes(String version,StringBuilder notes){
        new dev.univ.nyanui.NyanDialog(host,"Что нового · "+own.versionName+" → "+version,notes.toString()).show();
    }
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
        rows.addView(Glass.button(screen,text,rows.getChildCount()==0,action),lp);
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
    static final String BASE="https://github.com/andermirik/purragan/releases/download/";
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    // The serial transfer worker outlives a settings page. A voice return to
    // CarPlay disconnects the Wi-Fi used by this transfer.
    private static volatile boolean transferring;
    static boolean downloading(){return transferring;}
    private NyanHome screen;
    private LinearLayout rows;
    private TextView status;
    private PackageInfo own;
    private volatile boolean closed;
    private Future<?> task;
    private File archive;
    private static class Problem extends ReleaseDownload.Problem {Problem(String message){super(message);}}

    private static final class NoWifi extends Problem {
        NoWifi(){super("Нет подключения к Wi-Fi.");}
    }

    private static boolean offerConnection(Exception error){
        Throwable cause=error instanceof ReleaseDownload.Problem && error.getCause()!=null?error.getCause():error;
        return cause instanceof NoWifi || cause instanceof java.net.UnknownHostException
                || cause instanceof java.net.SocketTimeoutException || cause instanceof java.net.SocketException;
    }

    private void connectionOffer(Exception error,boolean cached){
        if(!offerConnection(error))return;
        boolean held=InternetSession.active(host);
        String reason=error instanceof NoWifi?"Нет Wi-Fi":"Нет связи с GitHub";
        status.setText(reason+(cached?"    ·    Список сохранён ранее":""));
        LinearLayout prompt=new LinearLayout(host);
        prompt.setOrientation(LinearLayout.VERTICAL);
        rows.addView(prompt,0,new LinearLayout.LayoutParams(-1,-2));
        line(prompt,held?"Включите режим модема на iPhone и повторите подключение.":
                "Включите режим модема на iPhone. При подключении CarPlay временно отключится.",21,NyanHome.WHITE,10);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,screen.px(72));
        lp.topMargin=screen.px(14);
        prompt.addView(Glass.button(screen,held?"Переподключиться к iPhone":"Подключиться к iPhone",
                true,host::connectForUpdates),lp);
    }

    private static Network wifi(android.content.Context context) throws Problem {
        ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
        Network found=null;
        if(LocalWifiService.internetSwitching())throw new Problem("Переключаем Wi-Fi. Обновите список через несколько секунд.");
        for(Network n:cm.getAllNetworks()){
            NetworkCapabilities c=cm.getNetworkCapabilities(n);
            if(c!=null && c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)){
                if(found!=null)throw new Problem("Выберите одну сеть Wi-Fi и повторите проверку.");
                found=n;
            }
        }
        if(found==null)throw new NoWifi();
        return found;
    }
    private ReleaseDownload.Route route() throws ReleaseDownload.Problem {
        return route(this,()->closed);
    }
    static ReleaseDownload.Route route(android.content.Context context,java.util.function.BooleanSupplier stopped)
            throws ReleaseDownload.Problem {
        final Network network=wifi(context);
        return new ReleaseDownload.Route(){
            public HttpsURLConnection open(URL url)throws IOException{
                return (HttpsURLConnection)network.openConnection(url);
            }
            public void check()throws IOException{
                if(stopped.getAsBoolean() || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                if(!network.equals(wifi(context)))throw new Problem("Сеть сменилась. Повторите загрузку.");
            }
        };
    }

    private void catalogBytes(OutputStream output) throws IOException {
        ReleaseDownload.Route route=route();
        HttpsURLConnection http=ReleaseDownload.connect(route,API,"Purragan/"+own.versionName,null,30000);
        try(InputStream input=http.getInputStream()){
            int total=0;
            byte[] buf=new byte[65536];
            for(int count;(count=input.read(buf))!=-1;){
                if(closed || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                total+=count;
                if(total>4194304)throw new Problem("Список обновлений слишком большой.");
                output.write(buf,0,count);
            }
            route.check();
        }finally{http.disconnect();}
    }
    private void failed(Exception e){
        post(()->{
            loading=false;
            show(catalog,offerConnection(e));
            offline=true;
            status.setText(e instanceof ReleaseDownload.Problem?e.getMessage():"Загрузка прервалась. Проверьте Wi-Fi и попробуйте снова.");
            connectionOffer(e,catalog!=null);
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
                catalogBytes(data);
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
                    String reason=e instanceof ReleaseDownload.Problem?
                            e.getMessage():"Не удалось обновить список версий.";
                    status.setText(reason+(fallback!=null?"    ·    Список сохранён ранее":""));
                    connectionOffer(e,fallback!=null);
                });
            }
        });
    }
    private LinearLayout feature(){
        LinearLayout panel=column(rows);
        int p=screen.px(24);
        panel.setPadding(p,p,p,p);
        panel.setBackground(new Glass(screen,Glass.Style.PLOT));
        ((LinearLayout.LayoutParams)panel.getLayoutParams()).topMargin=screen.px(20);
        return panel;
    }
    private void installed(){
        LinearLayout panel=feature();
        line(panel,"Purragan "+own.versionName,31,NyanHome.WHITE,0);
        int resource=getResources().getIdentifier("changes_"+own.versionName.replace('.','_'),"string",getPackageName());
        if(resource!=0){
            line(panel,"Что нового",22,Glass.ACCENT,16);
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
            return;
        }
        boolean first=true;
        StringBuilder newer=new StringBuilder();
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
            Integer order=ReleaseNotes.compareBuild(tag,own.versionName,own.getLongVersionCode(),r.optString("body"));
            boolean checkBuild=order==null && Integer.valueOf(0).equals(ReleaseNotes.compare(tag,own.versionName));
            boolean offer=order==null||order>0;
            String date=ReleaseNotes.date(r.optString("published_at"));
            String detail=(date.isEmpty()?"":date+"    ·    ")+String.format(java.util.Locale.ROOT,"%.1f МБ",size/1e6);
            String notes=ReleaseNotes.plain(r.isNull("body")?"":r.optString("body"));
            if(order!=null && order>0){
                if(newer.length()>0)newer.append("\n\n");
                newer.append("Purragan ").append(version).append("\n").append(notes);
            }
            LinearLayout parent;
            if(first && order!=null && order<0){
                installed();
                first=false;
            }
            if(first){
                parent=feature();
                String heading=checkBuild?"Сверьте сборку "+version:offer?"Purragan "+version:order==0&&!stale?"У вас последняя версия. Можно мурчать.":"Версия "+version;
                line(parent,heading,31,NyanHome.WHITE,0);
                line(parent,detail,20,Glass.SECONDARY,4);
                if(order!=null && order>0){
                    TextView range=line(parent,"Что нового с "+own.versionName+"  ›",23,Glass.ACCENT,8);
                    range.setMinHeight(screen.px(62));
                    range.setFocusable(true);
                    range.setOnClickListener(v->changes(version,newer));
                }
                first=false;
            }else{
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
            line(parent,"Что нового",22,Glass.ACCENT,16);
            TextView desc=line(parent,notes,21,NyanHome.WHITE,6);
            desc.setTypeface(android.graphics.Typeface.DEFAULT);
            desc.setLineSpacing(screen.px(3),1f);
            desc.setMaxLines(3);
            desc.setEllipsize(android.text.TextUtils.TruncateAt.END);
            TextView more=line(parent,"Читать полностью",21,Glass.ACCENT,0);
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
                parent.addView(Glass.button(screen,checkBuild?"Скачать и проверить сборку":"Скачать "+version,true,()->download(url,size,digest)),lp);
            }
        }
        if(first){installed();line(rows,"Доступных версий пока нет",22,Glass.SECONDARY,16);}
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
                ReleaseDownload transfer=new ReleaseDownload(getFilesDir(),url,size,digest,"Purragan/"+own.versionName,
                        this::route,(percent,message)->post(()->{
                            progress.setProgress(percent);
                            status.setText(message);
                        }));
                String expected;
                transferring=true;
                try{expected=transfer.download(part);}
                finally{transferring=false;}
                PackageInfo next=getPackageManager().getPackageArchiveInfo(part.getPath(),PackageManager.GET_SIGNATURES);
                if(next==null || !own.packageName.equals(next.packageName) || !ReceiverInstaller.sameSigner(next.signatures,own.signatures))
                    throw new Problem("Подпись или имя пакета не совпадает с Purragan.");
                if(next.getLongVersionCode()<=own.getLongVersionCode())throw new Problem("Уже установлена эта или более новая версия.");
                if(closed || !part.renameTo(archive))throw new IOException();
                post(()->{
                    if(host.updatesVisible() && host.hasWindowFocus())install(expected,next);
                    else ready(expected,next);
                });
            } catch(Exception e){failed(e);}
            finally {part.delete();}
        });
    }
    private void ready(String expected,PackageInfo verified){
        offline=false;
        rows.removeAllViews();
        busy(false);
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
            busy(true);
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
            busy(true);
            progress.setVisibility(View.GONE);
            host.startActivityForResult(new Intent(Intent.ACTION_INSTALL_PACKAGE,Uri.parse("content://dev.univ.nyanplay.receiver/update.apk"))
                    .putExtra(Intent.EXTRA_RETURN_RESULT,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),INSTALL);
        } catch(RuntimeException denied){busy(false);status.setText("Android не открыл установщик. Проверьте разрешение на установку.");}
    }
    void result(int result){
        busy(false);
        if(result==Activity.RESULT_OK){
            rows.removeAllViews();
            status.setText("Обновление установлено. Откройте Purragan заново.");
        }else status.setText("Установка не завершена. Файл уже загружен.");
    }
}
