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

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        try {own=getPackageManager().getPackageInfo(getPackageName(),PackageManager.GET_SIGNATURES);}
        catch(PackageManager.NameNotFoundException e){finish();return;}
        archive=new File(getFilesDir(),"update.apk");
        screen=new NyanHome(this,true);
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=screen.px(42);
        body.setPadding(pad,pad,pad,pad);
        screen.addView(body,new FrameLayout.LayoutParams(-1,-1));
        body.addView(screen.label("Обновления   ·   Purragan "+own.versionName,34,NyanHome.WHITE),-1,screen.px(62));
        status=screen.label("",23,NyanHome.DIM);
        body.addView(status,-1,screen.px(94));
        ScrollView scroll=new ScrollView(this);
        rows=new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rows);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body.addView(screen.button("Назад",false,this::finish),-1,screen.px(72));
        setContentView(screen);
        refresh();
    }
    private void button(String text,Runnable action){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,screen.px(76));
        lp.bottomMargin=screen.px(14);
        rows.addView(screen.button(text,true,action),lp);
    }
    private void post(Runnable action){runOnUiThread(()->{
        if(!closed && !isDestroyed() && !isFinishing())action.run();
    });}
    @Override public void onDestroy(){
        closed=true;
        if(task!=null)task.cancel(true);
        super.onDestroy();
    }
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
        if(found==null)throw new Problem("Сначала подключите интернет через iPhone в разделе «Обновления».");
        return found;
    }
    private void check(Network n) throws IOException {
        if(closed || Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        if(!n.equals(wifi()))throw new Problem("Сеть сменилась. Повторите проверку.");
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
                            post(()->status.setText("Загрузка   ·   "+value+" %"));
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
            rows.removeAllViews();
            status.setText(e instanceof Problem?e.getMessage():"Не удалось получить обновление. Проверьте интернет и повторите.");
            button("Повторить проверку",this::refresh);
        });
    }
    private void refresh(){
        rows.removeAllViews();
        status.setText("Проверяем релизы на GitHub…");
        task=worker.submit(()->{
            try {
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                if(archive.isFile()){
                    PackageInfo cached=getPackageManager().getPackageArchiveInfo(archive.getPath(),0);
                    if(cached==null || cached.getLongVersionCode()<=own.getLongVersionCode())archive.delete();
                }
                transfer(wifi(),API,data,0);
                JSONArray list=new JSONArray(data.toString("UTF-8"));
                post(()->show(list));
            } catch(Exception e){failed(e);}
        });
    }
    private void show(JSONArray list){
        rows.removeAllViews();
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
            boolean current=tag.equals(own.versionName)||tag.equals("v"+own.versionName);
            button((current?"Проверить сборку ":"Скачать ")+tag+"    ·    "+(size/1048576)+" МБ",()->download(url,size,digest));
        }
        status.setText(rows.getChildCount()==0?"Пока нет опубликованных версий с Purragan.apk":"Стабильные версии из последних 30 релизов   ·   Установка только поверх более ранней версии");
        button("Проверить ещё раз",this::refresh);
    }
    private void download(String url,long size,String digest){
        rows.removeAllViews();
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
                    status.setText("Подпись проверена   ·   "+own.versionName+" → "+next.versionName);
                    button("Установить "+next.versionName,()->install(hex.toString(),next));
                    button("К списку версий",this::refresh);
                });
            } catch(Exception e){failed(e);}
            finally {part.delete();}
        });
    }
    private void install(String expected,PackageInfo verified){
        try {
            if(!getPackageManager().canRequestPackageInstalls()){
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
                        button("Установить "+verified.versionName,()->install(expected,verified));
                        button("К списку версий",this::refresh);
                        if(hasWindowFocus())launchInstaller();
                        else status.setText("Нажмите «Установить» для продолжения.");
                    });
                } catch(Exception e){failed(e);}
            });
        } catch(RuntimeException denied){status.setText("Android не открыл настройки установки.");}
    }
    private void launchInstaller(){
        try {
            startActivityForResult(new Intent(Intent.ACTION_INSTALL_PACKAGE,Uri.parse("content://dev.univ.nyanplay.receiver/update.apk"))
                    .putExtra(Intent.EXTRA_RETURN_RESULT,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),1);
        } catch(RuntimeException denied){status.setText("Android не открыл установщик. Проверьте разрешение на установку.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==1)status.setText("Установка не подтверждена. Версию можно проверить в «Обновлениях».");
    }
}
