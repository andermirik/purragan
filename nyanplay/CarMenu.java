package dev.univ.nyanplay;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

/** Local home screen reached through CarPlay's existing vehicle icon. */
public class CarMenu extends Activity {
    protected NyanHome screen;
    protected LinearLayout body;
    private int fullscreen;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        screen=new NyanHome(this,true);
        fullscreen=getWindow().getDecorView().getSystemUiVisibility();
        LinearLayout root=column();
        root.setPadding(px(56),px(28),px(56),px(24));
        screen.addView(root,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label(title(),32,WHITE);
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        header.addView(title,new LinearLayout.LayoutParams(0,px(64),1));
        header.addView(screen.button("Назад",false,this::onBackPressed),new LinearLayout.LayoutParams(px(160),px(60)));
        root.addView(header);
        body=column();
        body.setGravity(Gravity.CENTER);
        root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        content();
        setContentView(screen);
    }

    protected String title() { return "Purragan"; }
    protected int px(int n) { return screen.px(n); }
    protected LinearLayout column() {
        LinearLayout view=new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }
    protected TextView label(String name,int size,int color) { return screen.label(name,size,color); }
    protected void surface(View view) {
        GradientDrawable tile=new GradientDrawable();
        tile.setColor(0xe6162534);
        tile.setCornerRadius(px(28));
        tile.setStroke(px(1),0x30acbed0);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3069efd5),tile,null));
    }

    static Intent pageIntent(Activity host,Intent source,Class<?> page) {
        return new Intent(host,page).putExtras(source);
    }

    void openPage(Class<?> page) {
        if(isFinishing() || isDestroyed())return;
        try {
            startActivity(pageIntent(this,getIntent(),page));
            finish();
        } catch(ActivityNotFoundException | SecurityException unavailable) {
            Toast.makeText(this,"Экран недоступен",Toast.LENGTH_SHORT).show();
        }
    }

    protected void content() {
        body.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->{
            if(right-left!=oldRight-oldLeft || bottom-top!=oldBottom-oldTop || body.getChildCount()==0)
                body.post(this::layoutTiles);
        });
        body.post(this::layoutTiles);
    }

    private int menuWidth,menuHeight;

    private void layoutTiles() {
        if(isFinishing() || isDestroyed())return;
        int width=body.getWidth(),height=body.getHeight();
        if(width<=0 || height<=0 || (width==menuWidth && height==menuHeight && body.getChildCount()>0))return;
        menuWidth=width;menuHeight=height;
        body.removeAllViews();
        buildTiles(Math.min(height-px(32),(width-px(40))/2));
    }

    private void buildTiles(int side) {
        if(side<=0)return;
        LinearLayout tiles=new LinearLayout(this);
        tiles.setGravity(Gravity.CENTER);
        tile(tiles,"Настройки","nyan_settings",side,()->openPage(PlaySettings.class));
        tile(tiles,"Super Purr","super_purr",side,()->openPage(SuperPurr.class));
        body.addView(tiles,new LinearLayout.LayoutParams(-2,side));
    }

    private void tile(LinearLayout parent,String name,String icon,int side,Runnable action) {
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);
        surface(tile);
        FrameLayout art=new FrameLayout(this);
        int artWidth=Math.round(side*.86f),artHeight=Math.round(side*.66f);
        ImageView image;
        if("super_purr".equals(icon)) {
            image=screen.artwork(icon,artWidth,artHeight);
            art.addView(image,new FrameLayout.LayoutParams(-1,-1));
        } else {
            image=new ImageView(this);
            image.setImageResource(getResources().getIdentifier(icon,"drawable",getPackageName()));
            image.setColorFilter(MINT);
            int edge=Math.round(side*.4f);
            art.addView(image,new FrameLayout.LayoutParams(edge,edge,Gravity.CENTER));
        }
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(art,new LinearLayout.LayoutParams(artWidth,artHeight));
        TextView title=label(name,32,WHITE);
        LinearLayout.LayoutParams caption=new LinearLayout.LayoutParams(-1,Math.round(side*.14f));
        caption.topMargin=Math.round(side*.02f);
        tile.addView(title,caption);
        tile.setFocusable(true);
        tile.setContentDescription(name);
        tile.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(side,side);
        size.setMargins(px(10),0,px(10),0);
        parent.addView(tile,size);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(focused && fullscreen!=0)getWindow().getDecorView().setSystemUiVisibility(fullscreen);
    }
    @Override protected void onResume() { super.onResume();NyanHome.foreground(this,true); }
    @Override protected void onPause() { NyanHome.foreground(this,false);super.onPause(); }
    @Override public void onBackPressed() { finish(); }
}
