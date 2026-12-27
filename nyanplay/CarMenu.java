package dev.univ.nyanplay;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

/** Local home screen reached through CarPlay's existing vehicle icon. */
public class CarMenu extends PhoneWindowActivity {
    protected NyanHome screen;
    protected LinearLayout body,header;
    private int fullscreen;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        screen=new NyanHome(this,true);
        backdrop(screen);
        fullscreen=getWindow().getDecorView().getSystemUiVisibility();
        LinearLayout root=column();
        root.setPadding(px(56),px(28),px(56),px(24));
        screen.addView(root,new FrameLayout.LayoutParams(-1,-1));
        header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=heading(screen,title());
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        header.addView(title,new LinearLayout.LayoutParams(0,px(64),1));
        header.addView(backButton(screen,this::onBackPressed),new LinearLayout.LayoutParams(px(172),px(64)));
        root.addView(header);
        body=column();
        body.setGravity(Gravity.CENTER);
        root.addView(body,new LinearLayout.LayoutParams(-1,0,1));
        content();
        setContentView(screen);
    }

    static void backdrop(NyanHome screen) {
        screen.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff122535,0xff0a131e,0xff090f19}));
    }

    static TextView heading(NyanHome screen,String title) {
        TextView view=screen.label(title,38,WHITE);
        view.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        view.setLetterSpacing(-.025f);
        return view;
    }

    static TextView backButton(NyanHome screen,Runnable back) {
        TextView button=screen.button("Назад",false,back);
        android.graphics.drawable.Drawable arrow=screen.getContext().getDrawable(
                screen.getResources().getIdentifier("nav_back","drawable",screen.getContext().getPackageName())).mutate();
        arrow.setTint(WHITE);
        arrow.setBounds(0,0,screen.px(26),screen.px(26));
        button.setCompoundDrawables(arrow,null,null,null);
        button.setCompoundDrawablePadding(screen.px(10));
        button.setPadding(screen.px(18),0,screen.px(20),0);
        return button;
    }

    static RippleDrawable panel(NyanHome screen,int start,int end,int border,int radius) {
        GradientDrawable surface=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{start,end});
        surface.setCornerRadius(screen.px(radius));
        surface.setStroke(Math.max(1,screen.px(1)),border);
        return new RippleDrawable(ColorStateList.valueOf(0x4669efd5),surface,null);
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
        tile(tiles,"Настройки","purr_settings",side,0xff22525c,0xff142c3c,()->openPage(PlaySettings.class));
        tile(tiles,"Super Purr","purr_race",side,0xff643831,0xff291e2a,()->openPage(SuperPurr.class));
        body.addView(tiles,new LinearLayout.LayoutParams(-2,side));
    }

    private void tile(LinearLayout parent,String name,String icon,int side,int top,int bottom,Runnable action) {
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(panel(screen,top,bottom,0x33ffffff,40));
        int edge=Math.round(side*.69f);
        tile.addView(screen.artwork(icon,edge,edge),new LinearLayout.LayoutParams(edge,edge));
        TextView caption=heading(screen,name);
        caption.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,Math.min(px(38),side*.085f));
        tile.addView(caption,new LinearLayout.LayoutParams(-1,Math.round(side*.17f)));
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
