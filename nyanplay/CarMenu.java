package dev.univ.nyanplay;

import android.app.Activity;
import android.content.Intent;
import android.content.ActivityNotFoundException;
import android.graphics.Typeface;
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
    private boolean launchOnEntry;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        screen=new NyanHome(this,true);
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

    static TextView heading(NyanHome screen,String title) {
        TextView view=screen.label(title,38,WHITE);
        view.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
        view.setLetterSpacing(-.025f);
        return view;
    }

    static TextView backButton(NyanHome screen,Runnable back) {
        TextView button=Glass.button(screen,"Назад",false,back);
        android.graphics.drawable.Drawable arrow=screen.getContext().getDrawable(
                screen.getResources().getIdentifier("nav_back","drawable",screen.getContext().getPackageName())).mutate();
        arrow.setTint(WHITE);
        arrow.setBounds(0,0,screen.px(26),screen.px(26));
        button.setCompoundDrawables(arrow,null,null,null);
        button.setCompoundDrawablePadding(screen.px(10));
        button.setPadding(screen.px(18),0,screen.px(20),0);
        return button;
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
        view.setBackground(new Glass(screen,Glass.Style.PANEL));
    }

    static Intent pageIntent(Activity host,Intent source,Class<?> page) {
        return new Intent(host,page).putExtras(source);
    }

    void openPage(Class<?> page) {
        if(isFinishing() || isDestroyed())return;
        try {
            Intent target=pageIntent(this,getIntent(),page);
            if(page==SuperPurr.class && launchOnEntry)target.putExtra(LaunchSession.ENTRY,LaunchSession.issue());
            startActivity(target);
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
        buildTiles(Math.min(height-px(112),(width-px(40))/2));
    }

    private void buildTiles(int side) {
        if(side<=0)return;
        LinearLayout tiles=new LinearLayout(this);
        tiles.setGravity(Gravity.CENTER);
        tile(tiles,"Настройки","purr_settings",side,Glass.Style.MENU,()->openPage(PlaySettings.class));
        tile(tiles,"Super Purr","purr_race",side,Glass.Style.RACE,()->openPage(SuperPurr.class));
        body.addView(tiles,new LinearLayout.LayoutParams(-2,side));

        android.content.SharedPreferences prefs=getSharedPreferences("sprint",0);
        launchOnEntry=prefs.getBoolean(LaunchSession.AUTO,false);
        LinearLayout row=new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(px(12),0,px(12),0);
        LinearLayout description=column();
        TextView title=label("Включать Launch Control при входе в Super Purr",25,WHITE);
        TextView detail=label("Только на закрытой трассе. При выходе запросим выключение",20,Glass.SECONDARY);
        title.setGravity(Gravity.START);
        detail.setGravity(Gravity.START);
        description.addView(title,-1,-2);
        description.addView(detail,-1,-2);
        row.addView(description,new LinearLayout.LayoutParams(0,-2,1));
        Switch auto=new Switch(this);
        Glass.toggle(screen,auto);
        auto.setContentDescription(title.getText());
        auto.setChecked(launchOnEntry);
        auto.setOnCheckedChangeListener((control,value)->{
            launchOnEntry=value;
            prefs.edit().putBoolean(LaunchSession.AUTO,value).apply();
        });
        row.addView(auto,-2,-2);
        row.setOnClickListener(v->auto.toggle());
        body.addView(row,new LinearLayout.LayoutParams(Math.min(body.getWidth(),Math.max(px(850),side*2+px(20))),px(104)));
    }

    private void tile(LinearLayout parent,String name,String icon,int side,Glass.Style style,Runnable action) {
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(Glass.tap(screen,style));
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
