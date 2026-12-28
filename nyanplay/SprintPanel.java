package dev.univ.nyanplay;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Locale;
import static dev.univ.nyanui.NyanHome.WHITE;
import static dev.univ.nyanplay.Glass.ACCENT;
import static dev.univ.nyanplay.Glass.SECONDARY;

/** Presentation and lifetime of the three splits. No commands to the vehicle. */
final class SprintPanel {
    private static final int CORAL=0xffff906c;
    private final LaunchControl host;
    private final View controls;
    private final Sprint run=new Sprint(this::recordSplits);
    private final SharedPreferences history;
    private final Display display,comparison;
    private final TextView button,toggle;
    private AutoCloseable feed;
    private double oldFirst,oldFinish,oldExit,oldRolling;
    private int oldSwitch,attempt,rollingAttempt,distanceAttempt=-1;
    private boolean savedFirst,savedFinish,savedRolling,active,showControls;
    private SprintReadout readout=new SprintReadout();
    private SprintReadout distanceReadout=new SprintReadout();
    private long nextMetrics;
    private String speedText="—";
    private boolean lastWarning,lastReady,lastStarting,lastQuiet;
    private boolean comparisonChanged;
    private Sprint.Phase lastPhase;
    private String lastBlock,lastReason;
    private boolean lastRolling;
    private int lastAttempt;
    private final Runnable tick=new Runnable(){
        public void run(){
            if(!active)return;
            run.expire(SystemClock.elapsedRealtimeNanos());
            refresh();
            display.postDelayed(this,readout.moving || distanceReadout.moving?33:100);
        }
    };

    SprintPanel(LaunchControl host,View controls){
        this.host=host;
        this.controls=controls;
        history=host.getSharedPreferences("sprint",0);
        loadStanding();
        oldRolling=history.getFloat("rolling",0);
        LinearLayout row=new LinearLayout(host);
        row.setPadding(0,host.px(8),0,0);
        host.body.addView(row,new LinearLayout.LayoutParams(-1,-1));
        FrameLayout left=new FrameLayout(host);
        display=new Display(false);
        left.addView(display,-1,-1);
        button=Glass.button(host.screen,"Повторить подключение",false,()->{if(active && run.retry())connect();});
        left.addView(button,new FrameLayout.LayoutParams(-2,host.px(72),Gravity.BOTTOM|Gravity.END));
        button.setMinimumWidth(host.px(325));
        row.addView(left,new LinearLayout.LayoutParams(0,-1,58));
        row.addView(new Space(host),host.px(38),0);
        FrameLayout right=new FrameLayout(host);
        right.addView(controls,-1,-1);
        comparison=new Display(true);
        host.surface(comparison);
        right.addView(comparison,-1,-1);
        toggle=Glass.button(host.screen,"Launch Control",false,()->{showControls=!showControls;refresh();});
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,host.px(60));
        params.rightMargin=host.px(18);
        host.header.addView(toggle,1,params);
        row.addView(right,new LinearLayout.LayoutParams(0,-1,42));
    }

    private void loadStanding(){
        oldFirst=history.getFloat("hundred",0);
        oldFinish=history.getFloat("finish",0);
        oldExit=history.getFloat("exit",0);
        oldSwitch=history.getInt("switch",0);
    }

    void open(){
        if(active)return;
        readout=new SprintReadout();
        speedText="—";
        active=true;
        connect();
        tick.run();
        display.invalidate();
    }

    private void connect(){
        disconnect();
        try{feed=new SprintSpeed(host,run);}
        catch(Exception | LinkageError error){
            run.unavailable(error instanceof SecurityException?"ГУ запретило доступ к скорости":"Служба скорости недоступна");
        }
    }

    private void disconnect(){
        if(feed!=null)try{feed.close();}catch(Exception | LinkageError error){
            android.util.Log.w("Purragan","Sprint feed close "+error.getClass().getSimpleName());
        }
        feed=null;
    }

    void close(){
        active=false;
        display.removeCallbacks(tick);
        run.stop("Экран закрыт");
        disconnect();
    }

    void switchReading(int value){run.switchReading=value;}

    private boolean done(){return run.phase==Sprint.Phase.FINISHED;}
    private boolean running(){return run.phase==Sprint.Phase.RUNNING;}
    private boolean stopped(){return run.phase==Sprint.Phase.STOPPED;}

    private void recordSplits(){
        if(run.attempt!=attempt){
            comparisonChanged=true;
            attempt=run.attempt;
            loadStanding();
            savedFirst=savedFinish=showControls=false;
        }
        if(run.rollingAttempt!=rollingAttempt){
            comparisonChanged=true;
            rollingAttempt=run.rollingAttempt;
            oldRolling=history.getFloat("rolling",0);
            savedRolling=showControls=false;
        }
        // Each split compares with its last completed counterpart, even after a partial run.
        if(run.hundred>0 && !savedFirst){
            if(!run.estimated)history.edit().putFloat("hundred",(float)run.hundred).apply();
            comparisonChanged=savedFirst=true;
        }
        if(done() && !savedFinish){
            if(!run.estimated)history.edit().putFloat("finish",(float)run.elapsed).putFloat("exit",(float)run.exitKmh)
                    .putInt("switch",run.launchSwitch).apply();
            comparisonChanged=savedFinish=true;
        }
        if(run.twoHundred>0 && !savedRolling){
            history.edit().putFloat("rolling",(float)run.twoHundred).apply();
            comparisonChanged=savedRolling=true;
        }
    }

    private void refresh(){
        if(!active)return;
        int previous=readout.tenths;
        long now=SystemClock.elapsedRealtime();
        readout.update(now,run.kmh,run.retry());
        int previousDistance=distanceReadout.tenths;
        if(distanceAttempt!=run.attempt){
            distanceAttempt=run.attempt;
            distanceReadout=new SprintReadout();
        }
        distanceReadout.update(now,run.metres,false);
        int v=readout.tenths;
        if(v!=previous)speedText=v<0?"—":v/10+","+v%10;
        boolean hasAttempt=attempt!=0 || rollingAttempt!=0;
        boolean compare=run.measuring() || (hasAttempt && !showControls);
        toggle.setVisibility(hasAttempt && !run.measuring()?View.VISIBLE:View.GONE);
        String action=showControls?"Сравнение":"Launch Control";
        if(!action.contentEquals(toggle.getText()))toggle.setText(action);
        comparison.setVisibility(compare?View.VISIBLE:View.GONE);
        controls.setVisibility(compare?View.GONE:View.VISIBLE);
        button.setVisibility(readout.warning?View.VISIBLE:View.GONE);
        if(lastPhase!=run.phase)comparisonChanged=true;
        if((run.measuring() && now>=nextMetrics) || (compare && comparisonChanged) || lastPhase!=run.phase || v!=previous
                || previousDistance!=distanceReadout.tenths || lastWarning!=readout.warning
                || lastReady!=run.ready() || lastStarting!=run.starting() || lastQuiet!=run.quietZero
                || !run.blocked().equals(lastBlock) || lastAttempt!=attempt || lastRolling!=run.rolling()
                || !run.reason.equals(lastReason)){
            nextMetrics=now+100;
            lastReason=run.reason;
            lastAttempt=attempt;
            lastRolling=run.rolling();
            lastPhase=run.phase;
            lastWarning=readout.warning;
            lastReady=run.ready();
            lastStarting=run.starting();
            lastQuiet=run.quietZero;
            lastBlock=run.blocked();
            display.invalidate();
        }
        if(compare && comparisonChanged){
            comparisonChanged=false;
            comparison.invalidate();
        }
    }

    private static String lc(int value){return value==1?"Вкл.":value==2?"Выкл.":"—";}
    private static String seconds(double t){return String.format(Locale.ROOT,"%.1f",t).replace('.',',')+" с";}
    private static String result(double t){return t>0?seconds(t):"—";}
    private String speedLabel(){return run.estimated?"До 100 с первого отсчёта":"0–100 км/ч";}
    private String distanceLabel(){return run.estimated?"400 м с первого отсчёта":"0–400 м";}
    private String standingPast(double value){return run.estimated?"Несопоставимо":result(value);}
    private boolean standingSwitchKnown(){return run.attempt!=0 && !run.estimated;}

    private String status(){
        if(!run.blocked().isEmpty())return run.blocked();
        if(run.ready())return "0–100 км/ч и 400 м · старт автоматически";
        if(run.quietZero)return "Нет свежих данных скорости · стоянка";
        if(run.starting())return "Начало движения · ждём 3 км/ч";
        if(run.rolling())return "Замер 100–200 км/ч";
        if(running())return run.estimated?"Замер с первого отсчёта":"Замер с места";
        if(stopped())return "Прервано · "+run.reason;
        if(done())return "Финиш  "+speed(run.exitKmh);
        if(!run.reason.isEmpty())return run.reason;
        if(run.twoHundred>0)return "100–200 за "+seconds(run.twoHundred);
        return readout.tenths<0?"Ждём данные ГУ":readout.tenths>0?
                "Для замера 400 м нужна полная остановка":"Ждём подтверждение остановки";
    }

    private String standing(double t){return t>0 && run.estimated?"≈ "+seconds(t):result(t);}
    private static String speed(double n){return Math.round(n)+" км/ч";}
    private static String delta(double value,double old){
        if(old<=0)return "";
        if(value<=0)return "Прошлый  "+seconds(old);
        long diff=Math.round(value*10)-Math.round(old*10);
        return diff==0?"Без изменений":(diff>0?"+":"−")+seconds(Math.abs(diff)/10.0);
    }

    private final class Display extends View {
        private final boolean table;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Typeface normal=Typeface.create("sans-serif-medium",Typeface.NORMAL);
        private final Typeface bold=Typeface.create("sans-serif",Typeface.BOLD_ITALIC);
        private final Drawable car;
        Display(boolean table){
            super(host);
            this.table=table;
            car=table?null:host.screen.artwork("purr_race",host.px(160),host.px(160)).getDrawable();
        }
        // Draw in 500-high design units. Fit individual labels on narrower aspect ratios.
        private void text(Canvas c,String s,float x,float y,float max,float size,int color,boolean right){
            if(max<=0)return;
            p.setColor(color);
            p.setTextAlign(right?Paint.Align.RIGHT:Paint.Align.LEFT);
            p.setTypeface(size>=40?bold:normal);
            p.setTextSize(size);
            float width=p.measureText(s);
            if(width>max)p.setTextSize(size*max/width);
            c.drawText(s,x,y,p);
        }
        private void row(Canvas c,float w,float y,String title,String now,String old){
            text(c,title,30,y,w*.39f,24,SECONDARY,false);
            text(c,now,w*.69f,y,w*.245f,24,WHITE,true);
            text(c,old,w-30,y,w*.235f,24,SECONDARY,true);
            p.setColor(0x33ffffff);
            c.drawRect(30,y+16,w-30,y+17,p);
        }
        protected void onDraw(Canvas c){
            if(getWidth()<=0 || getHeight()<=0)return;
            float scale=getHeight()/500f,w=getWidth()/scale;
            c.save();
            c.scale(scale,scale);
            if(table){
                text(c,"Предыдущие результаты",30,52,w-60,32,WHITE,false);
                row(c,w,103,"","Сейчас","Ранее");
                row(c,w,155,speedLabel(),standing(run.hundred),standingPast(oldFirst));
                row(c,w,207,"100–200 км/ч",result(run.twoHundred),result(oldRolling));
                row(c,w,259,stopped()?"Прервано · "+(int)run.metres+" м":distanceLabel(),
                        done() || stopped()?standing(run.elapsed):"—",standingPast(oldFinish));
                row(c,w,311,"На 400 м",done()?speed(run.exitKmh):"—",run.estimated?"Несопоставимо":oldExit>0?speed(oldExit):"—");
                row(c,w,363,"LC · с места",standingSwitchKnown()?lc(run.launchSwitch):"—",run.estimated?"Несопоставимо":oldFinish>0?lc(oldSwitch):"—");
                text(c,"LC по последнему чтению. Сравнение по отметкам.",30,426,w-60,21,SECONDARY,false);
                text(c,"Готовность коробки неизвестна",30,460,w-60,21,SECONDARY,false);
            }else{
                float col=w*.23f;
                String timer=running() || stopped()?standing(run.elapsed):"—";
                metric(c,0,col,"Скорость, км/ч",speedText,!run.blocked().isEmpty()?"Ждём подтверждение":run.measuring()?"Идёт замер":run.ready()?"Готов к замеру":"",ACCENT);
                metric(c,w*.27f,col,speedLabel(),run.hundred>0?standing(run.hundred):
                                !run.hundredEligible?"—":done()?"Не достигнуто":running()?timer:"—",
                        run.estimated?"":delta(run.hundred,oldFirst),run.hundred>0?ACCENT:SECONDARY);
                metric(c,w*.52f,col,"100–200 км/ч",run.rolling()?seconds(run.rollingTime):result(run.twoHundred),
                        delta(run.twoHundred,oldRolling),run.twoHundred>0?ACCENT:SECONDARY);
                metric(c,w*.77f,col,distanceLabel(),done()?standing(run.elapsed):timer,
                        stopped()?"Прервано":run.estimated?"":delta(done()?run.elapsed:0,oldFinish),done()?ACCENT:SECONDARY);
                float end=Math.max(0,w-24),progress=(float)Math.max(0,Math.min(1,distanceReadout.tenths/4000.)),mark=end*progress;
                c.save();
                c.translate(0,314);
                c.skew(-.3f,0);
                for(float x=4;x<end;x+=16){
                    p.setColor(x<=mark?ACCENT:SECONDARY & 0x60ffffff);
                    c.drawRect(x,0,x+12,14,p);
                }
                c.restore();
                for(int i=0;i<5;i++){
                    String label=i==4?"400 м":Integer.toString(i*100);
                    text(c,label,i==4?w:Math.max(0,i*end/4-16),364,99,21,SECONDARY,i==4);
                    for(int j=0;j<6;j++){
                        p.setColor((i+j)%2==0?WHITE:0xff18181a);
                        c.drawRect(w-50+10*i,270+j*10,w-40+10*i,280+j*10,p);
                    }
                }
                int left=Math.round(Math.max(0,w-150)*progress);
                car.setBounds(left,213,left+150,363);
                car.draw(c);
                String info=status();
                float available=readout.warning?w-button.getWidth()/scale-18:w;
                text(c,info,0,442,available,32,readout.warning?CORAL:WHITE,false);
                String distance=run.fromRoll?"С хода":run.attempt==0?"Старт с места":
                        (run.estimated?"≈ с первого отсчёта   ·   ":"")+(int)run.metres+" / 400 м";
                text(c,distance+"   ·   Оценка по скорости ГУ   ·   Только на закрытой трассе",0,483,available,20,SECONDARY,false);
            }
            c.restore();
        }
        private void metric(Canvas c,float x,float width,String caption,String value,String note,int color){
            text(c,caption,x,42,width,25,SECONDARY,false);
            if(x==0){
                p.setTypeface(bold);
                p.setTextSize(68);
                // Keep one size across 9,9 → 10,0 → 100,0.
                float size=Math.min(68,68*width/p.measureText("888,8"));
                text(c,value,x,143,width,size,WHITE,false);
            }else text(c,value,x,143,width,68,WHITE,false);
            text(c,note,x,186,width,21,color,false);
        }
    }
}
