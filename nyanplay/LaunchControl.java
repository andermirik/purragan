package dev.univ.nyanplay;

import android.content.Context;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Super Purr and the legacy manual entry share the same instruments. */
public class LaunchControl extends CarMenu {
    private SprintPanel dashboard;
    private Instruments instruments;
    private View rocket;
    private LaunchSession session;
    private boolean entering;

    private static final class Vehicle implements LaunchSession.Port {
        private final Context app;
        Vehicle(Context app){this.app=app;}
        public long nowNanos(){return SystemClock.elapsedRealtimeNanos();}
        public void send(String action,JSONObject previous,long expiresMs,BooleanSupplier valid,Consumer<JSONObject> reply){
            LaunchControlBridge.request(app,action,previous,expiresMs,valid,reply);
        }
        public void warn(String message){Toast.makeText(app,message,Toast.LENGTH_LONG).show();}
        public void visible(boolean visible){SuperRaceService.launchUi(app,visible);}
    }

    @Override protected String title(){return "Super Purr";}

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        session=(LaunchSession)getLastNonConfigurationInstance();
        entering=this instanceof SuperPurr && state==null && session==null
                && LaunchSession.consume(getIntent().getStringExtra(LaunchSession.ENTRY))
                && getSharedPreferences("sprint",0).getBoolean(LaunchSession.AUTO,false);
    }

    @Override protected void content(){
        instruments=new Instruments();
        dashboard=new SprintPanel(this,instruments);
    }

    private final class Instruments extends View {
        final HorizonHeader artwork=new HorizonHeader(LaunchControl.this);
        int raw;
        boolean compact,pending=true;
        String note="";
        Instruments(){super(LaunchControl.this);}
        @Override protected void onDraw(Canvas canvas){
            canvas.save();
            canvas.scale(getWidth()/1920f,getHeight()/720f);
            artwork.draw(canvas,raw,pending,compact,note);
            canvas.restore();
        }
    }

    private View target(String title,Runnable action){
        View view=new View(this);
        view.setContentDescription(title);
        view.setFocusable(true);
        view.setOnClickListener(v->action.run());
        view.setBackgroundResource(android.R.drawable.list_selector_background);
        return view;
    }

    void mount(View display,View comparison,View top,TextView retry,TextView scores){
        screen.removeAllViews();
        screen.addView(display,-1,-1);
        screen.addView(top,-1,-1);
        rocket=target("Launch Control",()->{if(session!=null)session.press();});
        View back=target("Назад",this::onBackPressed);
        for(View v:new View[]{comparison,rocket,back,retry,scores}){
            screen.addView(v,0,0);
        }
        screen.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l==or-ol && b-t==ob-ot)return;
            place(rocket,1298,23,455,96);
            place(back,1770,21,112,100);
            place(retry,730,29,460,84);
            place(scores,400,29,218,84);
            place(comparison,470,166,980,530);
        });
    }

    private void place(View view,int x,int y,int width,int height){
        float sx=screen.getWidth()/1920f,sy=screen.getHeight()/720f;
        FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(Math.round(width*sx),Math.round(height*sy));
        box.leftMargin=Math.round(x*sx);
        box.topMargin=Math.round(y*sy);
        view.setLayoutParams(box);
    }

    void updateLaunch(){
        if(session==null || !session.attached())return;
        session.checkEntry();
        reflect();
    }

    private void reflect(){
        Sprint run=dashboard.model();
        boolean moving=run.measuring() || run.kmh>0;
        // A brief nudge before the start threshold must not resize the header.
        boolean compact=moving && !run.starting();
        int raw=session.raw();
        boolean pending=session.pending();
        String note=session.note();
        dashboard.switchReading(pending?0:raw);
        boolean writable=session.writable();
        rocket.setEnabled(!moving && session.canPress());
        // Freshness may alternate at every on-change zero. Keep the OFF
        // readback visually neutral, independent of the command gate above.
        boolean disabled=raw==1 && !writable;
        if(compact==instruments.compact && raw==instruments.raw && pending==instruments.pending
                && instruments.artwork.disabled==disabled && instruments.note.equals(note))return;
        instruments.artwork.disabled=disabled;
        instruments.compact=compact;
        instruments.pending=pending;
        instruments.raw=raw;
        instruments.note=note;
        rocket.setContentDescription("Launch Control. "+(pending?"Проверка":raw==1?"Включён":raw==2?"Выключен":"Проверить")+". "+note);
        instruments.invalidate();
    }

    @Override protected void onResume(){
        super.onResume();
        dashboard.open();
        if(session==null)session=new LaunchSession(new Vehicle(getApplicationContext()));
        session.resume(dashboard.model(),entering,this::reflect);
        entering=false;
    }

    @Override protected void onPause(){
        session.pause();
        dashboard.close();
        super.onPause();
    }

    @Override public Object onRetainNonConfigurationInstance(){return session;}

    @Override protected void onStop(){
        if(session!=null && !isChangingConfigurations()){
            session.close();
            session=null;
        }
        super.onStop();
    }

    @Override public void onBackPressed(){
        if(dashboard==null || !dashboard.dismissComparison())super.onBackPressed();
    }
}
