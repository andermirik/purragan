package dev.univ.nyanui;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public final class NyanHome extends FrameLayout {
    public static final String PHONE_WINDOWS="dev.univ.nyanplay.PHONE_WINDOWS";
    public static final String BLUETOOTH_SESSION="dev.univ.nyanplay.BLUETOOTH_SESSION";
    public static final String INTERNET_ONLY="internet_only", INTERNET_ACTION="internet_action", INTERNET_RETURN="internet_return";
    private final float scale;
    private final TextView message;
    private final TextView action;
    private final Activity host;
    public static final int MINT=0xff69efd5, WHITE=0xfff6f9ff, DIM=0xffacbed0;

    // Only the stock hint overlay follows our foreground state. No microphone request.
    public static void foreground(Activity activity,boolean visible) {
        activity.sendBroadcast(new Intent("com.njda.carplay.broadcast")
                .setPackage("com.iflytek.cutefly.speechclient.hmi")
                .putExtra("notification",visible?"foreground":"background"));
    }

    public static void phoneWindows(android.content.Context owner,boolean visible) {
        owner.sendBroadcast(new Intent("com.njda.aauto.broadcast")
                .setPackage("com.incall.apps.commonservice")
                .putExtra("notification",visible?"foreground":"background"));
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
        GradientDrawable sky=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff123e46,0xff0a1926,0xff050911});
        sky.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        sky.setGradientCenter(menu?.22f:.5f,.32f);
        sky.setGradientRadius(px(560));
        if (menu) {
            setBackground(sky);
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
        GradientDrawable tile=new GradientDrawable();
        tile.setColor(0x15ffffff);
        tile.setStroke(px(1),0x38ffffff);
        tile.setCornerRadius(px(21));
        gear.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),tile,null));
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
        image.setImageBitmap(android.graphics.BitmapFactory.decodeResource(getResources(),resource,options));
        if(image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable) {
            android.graphics.drawable.BitmapDrawable bitmap=(android.graphics.drawable.BitmapDrawable)image.getDrawable();
            bitmap.setFilterBitmap(true);
            bitmap.setAntiAlias(true);
            bitmap.setDither(true);
        }
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }

    public TextView button(String name,boolean primary,Runnable task) {
        TextView v=label(name,24,primary?0xff042628:WHITE);
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(primary?MINT:0x15ffffff);
        bg.setCornerRadius(px(36));
        bg.setStroke(px(1),0x38ffffff);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),bg,null));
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
