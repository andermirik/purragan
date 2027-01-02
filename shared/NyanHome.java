package dev.univ.nyanui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import dev.univ.nyanplay.Glass;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public final class NyanHome extends FrameLayout {
    public static final String WIFI_PROBE="dev.fio.livi.WIFI_PROBE";
    public static final String CHATGPT="dev.fio.livi.CHATGPT";
    public static final String CALL_SHORTCUT="dev.fio.livi.CALL_SHORTCUT";
    public static final String HANDOFF_SESSION="handoff_session";
    public static final String ANSWER_CALL="dev.fio.livi.ANSWER_CALL";
    public static final String END_CALL="dev.fio.livi.END_CALL";
    public static final String PHONE_WINDOWS="dev.univ.nyanplay.PHONE_WINDOWS";
    public static final String BLUETOOTH_SESSION="dev.univ.nyanplay.BLUETOOTH_SESSION";
    public static final String WIFI_SESSION="dev.univ.nyanplay.WIFI_SESSION";
    public static final String INTERNET_ONLY="internet_only", INTERNET_ACTION="internet_action", INTERNET_RETURN="internet_return";
    private final float scale;
    private final TextView message;
    private final TextView action;
    private final Activity host;
    public static final int AMBER=0xffffb078, WHITE=0xfffaf7f5, DIM=0xffc4bdba;
    public static final int WIFI_SIGNAL=0xff59d982;

    private static volatile boolean pageVisible,holdHints;
    public static void holdHints(boolean held){holdHints=held;}
    public static void handoff(){pageVisible=false;}
    public static boolean visible(){return pageVisible;}

    // Only the stock hint overlay follows our foreground state. No microphone request.
    public static void foreground(Activity activity,boolean visible) {
        pageVisible=visible;
        if(!visible){
            // The shell checks both applications' window bindings, including
            // transitions that never unbind the shared window service.
            activity.sendBroadcast(new Intent("dev.univ.nyanplay.HINT_BACKGROUND")
                    .setClassName("dev.univ.nyanplay","dev.univ.nyanplay.VoiceHintReceiver"));
            return;
        }
        notifyHint(activity,visible);
    }

    public static void notifyHint(android.content.Context activity,boolean visible){
        if(!visible && holdHints)return;
        activity.sendBroadcast(new Intent("com.njda.carplay.broadcast")
                .setPackage("com.iflytek.cutefly.speechclient.hmi")
                .putExtra("notification",visible?"foreground":"background"));
    }

    public static void phoneWindows(android.content.Context owner,boolean visible) {
        owner.sendBroadcast(new Intent("com.njda.aauto.broadcast")
                .setPackage("com.incall.apps.commonservice")
                .putExtra("notification",visible?"foreground":"background"));
    }

    public static Intent stockPlayerIntent() {
        return new Intent("com.iflytek.autofly.media.service.MODE_CHANGE")
                .setClassName("com.iflytek.autofly.mediagroup","com.iflytek.autofly.IntentUriService")
                .putExtra("audio_source",10);
    }

    public static void stockBluetooth(Activity host) {
        android.media.AudioManager audio=host.getSystemService(android.media.AudioManager.class);
        if(audio==null || audio.getMode()!=android.media.AudioManager.MODE_NORMAL ||
                android.provider.Settings.System.getInt(host.getContentResolver(),"com.iflytek.autofly.tts.state",0)==1) {
            Toast.makeText(host,"Дождитесь окончания звонка или голосовой подсказки",Toast.LENGTH_LONG).show();
            return;
        }
        // MODE_CHANGE also opens MediaGroup and starts playback. Only an
        // explicit tap may request it, never a wake or a metadata notification.
        try {
            if(host.startService(stockPlayerIntent())!=null)return;
        } catch(RuntimeException unavailable) { /* Firmware without this command. */ }
        Toast.makeText(host,"Не удалось открыть штатный плеер Bluetooth",Toast.LENGTH_LONG).show();
    }

    public static Intent settingsIntent() {
        return new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.PlaySettings");
    }

    public static Intent menuIntent() {
        return new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.CarMenu");
    }

    public int px(int n) { return Math.round(n*scale); }

    public NyanHome(Activity a, boolean menu) {
        super(a);
        host=a;
        android.util.DisplayMetrics m=a.getResources().getDisplayMetrics();
        scale=Math.min(m.widthPixels/1280f,m.heightPixels/640f);
        a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        setClickable(true);
        if (menu) {
            setBackgroundResource(getResources().getIdentifier("purr_glow","drawable",a.getPackageName()));
            message=null;
            action=null;
            return;
        }
        // The launch window and both waiting screens use one drawable. Recreating
        // its artwork with display-scaled ImageView bounds makes it jump in size
        // during the handoff from the wrapper to the receiver.
        setBackgroundResource(getResources().getIdentifier("nyan_splash","drawable",a.getPackageName()));
        LinearLayout column=new LinearLayout(a);
        column.setGravity(Gravity.CENTER);
        column.setOrientation(LinearLayout.VERTICAL);
        LayoutParams box=new LayoutParams(-1,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        box.setMargins(px(32),0,px(32),px(118));
        addView(column,box);
        message=label("",25,DIM);
        message.setVisibility(GONE);
        column.addView(message);
        action=button("",true,()->{});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,px(76));
        lp.topMargin=px(32);
        column.addView(action,lp);
        action.setVisibility(GONE);
        ImageButton gear=new ImageButton(a);
        gear.setContentDescription("Настройки");
        gear.setImageResource(getResources().getIdentifier("nyan_settings","drawable",a.getPackageName()));
        gear.setScaleType(ImageView.ScaleType.FIT_CENTER);
        gear.setBackground(Glass.buttonBackground(scale,false));
        int pad=px(19);
        gear.setPadding(pad,pad,pad,pad);
        gear.setOnClickListener(v->a.startActivity(settingsIntent().putExtra("from_home",true)));
        LayoutParams pos=new LayoutParams(px(76),px(76),Gravity.RIGHT|Gravity.BOTTOM);
        pos.setMargins(0,0,px(32),px(26));
        addView(gear,pos);
    }

    public TextView label(String name,int size,int color) {
        TextView v=new TextView(host);
        v.setText(name);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        return v;
    }

    public ImageView artwork(String name,int width,int height) {
        ImageView image=new ImageView(host);
        int resource=getResources().getIdentifier(name,"drawable",host.getPackageName());
        android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();
        options.inScaled=false;
        options.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeResource(getResources(),resource,options);
        options.inSampleSize=1;
        while(options.outWidth/(options.inSampleSize*2)>=width
                && options.outHeight/(options.inSampleSize*2)>=height)options.inSampleSize*=2;
        options.inJustDecodeBounds=false;
        options.inMutable="purr_wifi".equals(name);
        android.graphics.Bitmap artwork=android.graphics.BitmapFactory.decodeResource(getResources(),resource,options);
        if(options.inMutable && artwork!=null)tintWifi(artwork);
        image.setImageBitmap(artwork);
        if(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
            android.graphics.drawable.BitmapDrawable bitmap=(android.graphics.drawable.BitmapDrawable)image.getDrawable();
            bitmap.setFilterBitmap(true);
            bitmap.setAntiAlias(true);
            bitmap.setDither(true);
        }
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }

    // Theme the cyan signal in the shared phone illustration once at decode time.
    // Preserve the original shading, edge coverage and the rest of the artwork.
    private static void tintWifi(android.graphics.Bitmap bitmap){
        int w=bitmap.getWidth(),h=bitmap.getHeight();
        int[] pixels=new int[w*h];
        bitmap.getPixels(pixels,0,w,0,0,w,h);
        for(int i=0;i<pixels.length;i++){
            int p=pixels[i],r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            int signal=Math.min(g,b)-r;
            if(signal<=24)continue;
            int green=r+signal*((AMBER>>8)&255)/255;
            int blue=r+signal*(AMBER&255)/255;
            pixels[i]=(p&0xff000000)|((r+signal)<<16)|(green<<8)|blue;
        }
        bitmap.setPixels(pixels,0,w,0,0,w,h);
    }

    public TextView button(String name,boolean primary,Runnable task) {
        TextView v=label(name,24,primary?AMBER:WHITE);
        v.setBackground(Glass.buttonBackground(scale,primary));
        v.setPadding(px(32),0,px(32),0);
        v.setOnClickListener(t->task.run());
        v.setFocusable(true);
        return v;
    }

    public void corner(View v,int edge) {
        LayoutParams lp=new LayoutParams(-2,px(72),Gravity.BOTTOM|edge);
        lp.setMargins(px(32),0,px(32),px(26));
        addView(v,lp);
    }

    public void busy() { action.setVisibility(GONE);message.setVisibility(GONE); }

    public void status(String text) { message.setText(text); }

    public void failure(String text) {message.setText(text);message.setVisibility(VISIBLE);}

    public void primary(String text,Runnable task) {
        message.setVisibility(VISIBLE);
        action.setText(text);
        action.setVisibility(VISIBLE);
        action.setOnClickListener(v->task.run());
    }
}
