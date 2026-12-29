package dev.univ.nyanplay;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import static android.graphics.Paint.Align.*;

/** Instrument overlay in 1920 × 720 design units. Only the speed and distance readouts are filtered. */
final class HorizonHud {
    private static final int WHITE=0xfffbfbfd, MIST=0xffb8bdc7, ICE=0xffdce1ea;
    private static final int AMBER=0xffff984d, PALE=0xffffb26b, GOOD=0xff78e5ae;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface normal=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final Typeface bold=Typeface.create("sans-serif",Typeface.BOLD);
    private final Path[] glyphs=figures();
    private final int[] digits=new int[22];
    private final Split first=new Split(), rolling=new Split(), finish=new Split();
    private String progress="",remaining="",exitText="";
    boolean retry,lastZero;
    SprintTelemetry gauges;
    private boolean staleRevs,staleSide,staleAlong;
    private int revs=-2,water,side,along,wing=-2;
    private String rpmText,waterText,sideText,alongText,wingText;
    private int shownMetres=-1,exit=-1;

    /** Only format a label when a split or its baseline changes, never on a ticking clock. */
    private static final class Split {
        private double value=-1,old=-1;
        String note="",past="";
        int color=MIST;
        void update(double current,double previous){
            if(!Double.isFinite(previous) || previous<=0)previous=0;
            if(current==value && previous==old)return;
            value=current;
            old=previous;
            note=old>0?SprintPanel.delta(current,old):"";
            past=old>0?"Прошлый замер "+SprintPanel.seconds(old):"";
            long change=Math.round(current*10)-Math.round(old*10);
            color=old<=0 || current<=0 || change==0?MIST:change<0?GOOD:PALE;
        }
    }

    void draw(Canvas c,Sprint run,int speedTenths,int distanceTenths,double oldFirst,
              double oldRolling,double oldFinish,String status,int statusColor){
        boolean timed=run.phase==Sprint.Phase.RUNNING,done=run.phase==Sprint.Phase.FINISHED;
        boolean stopped=run.phase==Sprint.Phase.STOPPED;
        boolean standing=timed || done || stopped;
        boolean approximate=standing && run.estimated;
        boolean late=standing && run.lateStart, firstApproximate=standing && run.hundredEstimated();
        boolean live=SprintReadout.showRolling(run);
        first.update(run.hundred,firstApproximate?0:oldFirst);
        finish.update(done?run.elapsed:0,approximate?0:oldFinish);
        rolling.update(run.twoHundred,run.rollingEstimated?0:oldRolling);
        distance(c,run,distanceTenths,status,statusColor);

        label(c,lastZero?"Последняя скорость · км/ч":"Скорость · км/ч",91,202,450,32,MIST,LEFT,false);
        number(c,lastZero?0:speedTenths<0?-1:speedTenths/10,false,87,352,120,440,false);
        if(gauges!=null)instruments(c);

        label(c,late?"400 м с первого отсчёта":stopped?"Время замера":"Время на 400 м",
                1829,202,465,32,MIST,RIGHT,false);
        long timer=standing?Math.round(run.elapsed*10):run.atRestDisplay()?0:-1;
        float width=number(c,timer,true,1765,339,110,approximate?320:380,true);
        if(approximate)label(c,"≈",1752-width,307,58,56,ICE,RIGHT,false);
        if(timer>=0)label(c,"с",1829,339,50,50,ICE,RIGHT,false);
        if(done && exit!=Math.round(run.exitKmh)){
            exit=(int)Math.round(run.exitKmh);
            exitText="На финише "+exit+" км/ч";
        }
        label(c,done?exitText:stopped?"Прервано":finish.past,1829,381,445,26,ICE,RIGHT,false);

        p.setColor(0x9a71717e);
        p.setStrokeWidth(1);
        c.drawLine(90,494,537,494,p);
        c.drawLine(1383,494,1830,494,p);
        label(c,late?"До 100 с первого отсчёта":"0–100 км/ч",91,559,449,31,ICE,LEFT,false);
        long elapsed=run.hundred>0?Math.round(run.hundred*10):run.hundredEligible && timed?timer:-1;
        float start=90;
        if(firstApproximate && elapsed>=0){
            label(c,"≈",start,641,33,38,ICE,LEFT,false);
            start+=40;
        }
        float end=start+number(c,elapsed,true,start,652,60,182,false);
        if(elapsed>=0)label(c,"с",end+18,652,32,32,MIST,LEFT,false);
        float noteX=Math.max(295,end+69);
        String firstNote=done && run.hundred<=0 && run.hundredEligible?"Не достигнуто":first.note;
        label(c,firstNote,noteX,646,537-noteX,run.hundred>0?34:26,first.color,LEFT,run.hundred>0);

        label(c,run.rollingEstimated && (live || run.twoHundred>0)?"≈ 100–200 км/ч":"100–200 км/ч",1829,559,445,31,ICE,RIGHT,false);
        long second=live?Math.round(run.rollingTime*10):
                run.twoHundred>0?Math.round(run.twoHundred*10):-1;
        number(c,second,true,1786,652,60,184,true);
        if(second>=0)label(c,"с",1829,652,32,32,MIST,RIGHT,false);
        if(live){
            stopwatch(c);
            label(c,"Идёт замер",1455,643,135,27,PALE,LEFT,false);
        }else{
            String note=second<0 && rolling.note.isEmpty()?"От 100 км/ч":rolling.note;
            label(c,note,1580,646,200,second<0?26:34,rolling.color,RIGHT,second>=0);
        }
    }

    private static String gravity(int value){
        if(value==SprintTelemetry.UNKNOWN)return "— g";
        int n=Math.abs(value);
        return (value<0?"−":value>0?"+":"")+(n/100)+","+(n/10%10)+(n%10)+" g";
    }

    private void instruments(Canvas c){
        if(gauges.rpm!=revs || staleRevs!=gauges.rpmStale()){
            staleRevs=gauges.rpmStale();
            revs=gauges.rpm;
            rpmText=(staleRevs?"посл. ":"")+(revs<0?"—":Integer.toString(revs))+" об/мин";
        }
        if(waterText==null || water!=gauges.coolant){
            water=gauges.coolant;
            waterText="ОЖ  "+(water==SprintTelemetry.UNKNOWN?"—":Integer.toString(water))+" °C";
        }
        label(c,rpmText,91,414,259,32,staleRevs?MIST:WHITE,LEFT,true);
        label(c,waterText,537,414,181,29,ICE,RIGHT,false);
        // Forty ticks, 200 rpm each, major divisions every 1000 rpm.
        for(int i=0;i<40;i++){
            int x=91+i*11;
            p.setColor(revs>i*200?(staleRevs?MIST:AMBER):0xff3d414d);
            c.drawRect(x,449-(i%5==0?11:0),x+8,465,p);
        }

        if(sideText==null || side!=gauges.lateral || staleSide!=gauges.lateralStale()){
            staleSide=gauges.lateralStale();
            side=gauges.lateral;
            sideText=(staleSide?"посл. ":"")+gravity(side);
        }
        if(alongText==null || along!=gauges.longitudinal || staleAlong!=gauges.longitudinalStale()){
            staleAlong=gauges.longitudinalStale();
            along=gauges.longitudinal;
            alongText=(staleAlong?"посл. ":"")+gravity(along);
        }
        label(c,"Продольная",1383,424,166,25,MIST,LEFT,false);
        label(c,alongText,1383,466,166,33,staleAlong?MIST:WHITE,LEFT,true);
        label(c,"Боковая",1829,424,166,25,MIST,RIGHT,false);
        label(c,sideText,1829,466,166,33,staleSide?MIST:WHITE,RIGHT,true);
        p.setColor(0xff515766);
        c.drawCircle(1606,436,43,p);
        p.setColor(0xff151923);
        c.drawCircle(1606,436,41,p);
        p.setColor(0xff515766);
        p.setStrokeWidth(2);
        c.drawLine(1566,436,1646,436,p);
        c.drawLine(1606,396,1606,476,p);
        if(side!=SprintTelemetry.UNKNOWN && along!=SprintTelemetry.UNKNOWN){
            float scale=34f/(float)Math.max(100,Math.sqrt(side*side+along*along));
            p.setColor(staleSide || staleAlong?MIST:AMBER);
            c.drawCircle(1606+side*scale,436-along*scale,8,p);
        }
        if(wing!=gauges.spoiler){
            wing=gauges.spoiler;
            wingText="Спойлер  "+(wing<0?"—":wing+" %");
        }
        label(c,wingText,960,698,384,27,wing>0?PALE:ICE,CENTER,false);
    }

    private void distance(Canvas c,Sprint run,int tenths,String status,int statusColor){
        boolean done=run.phase==Sprint.Phase.FINISHED,stopped=run.phase==Sprint.Phase.STOPPED;
        boolean idle=run.phase==Sprint.Phase.IDLE;
        if(done)tenths=4000;
        else if(stopped)tenths=(int)(run.metres*10);
        else if(idle)tenths=run.atRestDisplay()?0:-1;
        else tenths=Math.min(tenths,3999);
        if(tenths>=0 && shownMetres!=tenths/10){
            shownMetres=tenths/10;
            progress=shownMetres+" из 400 м";
            remaining="Осталось "+(400-shownMetres)+" м";
        }
        String title=done?"Финиш 400 м":idle?run.atRestDisplay()?"Автозамер":run.fromRoll && (SprintReadout.showRolling(run) || run.twoHundred>0)?"С хода":"Замер 400 м":
                tenths<0?"400 м":progress;
        if(!retry)label(c,title,960,100,620,42,WHITE,CENTER,true);
        int color=done?GOOD:AMBER;
        float x=582+756*Math.max(0,tenths)/4000f;
        p.setColor(0xff505363);
        p.setStrokeWidth(7);
        c.drawLine(582,143,1338,143,p);
        if(tenths>0){
            p.setColor(color);
            c.drawLine(582,143,x,143,p);
        }
        p.setStrokeWidth(3);
        for(int i=0;i<=4;i++){
            int mark=582+189*i;
            p.setColor(i*1000<=tenths?color:0xff96a0b4);
            c.drawLine(mark,135,mark,152,p);
        }
        if(tenths>=0){
            p.setColor(0x22ffffff & color);
            c.drawCircle(x,143,18,p);
            p.setColor(done?GOOD:PALE);
            c.drawCircle(x,143,10,p);
        }
        String note;
        if(!status.isEmpty())note=status;
        else{
            statusColor=ICE;
            if(done){
                note=run.lateStart?"≈ С первого отсчёта":run.estimated?"≈ Восстановлен разрыв":finish.note;
                statusColor=finish.color;
            }else if(stopped)note=run.reason.isEmpty()?"Замер прерван":run.reason;
            else if(idle && run.atRestDisplay())note="Замер с начала движения";
            else if(run.fromRoll && SprintReadout.showRolling(run))note="Замер 100–200 км/ч";
            else note=tenths<0?"":remaining;
        }
        label(c,note,960,205,755,29,statusColor,CENTER,false);
    }

    private void label(Canvas c,String s,float x,float y,float max,float size,int color,
                       Paint.Align align,boolean heavy){
        if(s.isEmpty() || max<=0)return;
        p.setTextAlign(align);
        p.setColor(color);
        p.setTypeface(heavy?bold:normal);
        p.setTextSize(size);
        float w=p.measureText(s);
        if(w>max)p.setTextSize(size*max/w);
        c.drawText(s,x,y,p);
    }

    private void stopwatch(Canvas c){
        p.setColor(PALE);
        p.setStrokeWidth(3);
        c.drawLine(1426,617,1434,617,p);
        c.drawLine(1430,618,1430,622,p);
        c.drawLine(1440,625,1443,622,p);
        c.drawCircle(1430,635,14,p);
        p.setColor(0xff191821);
        c.drawCircle(1430,635,11,p);
        p.setColor(PALE);
        c.drawLine(1430,627,1430,635,p);
        c.drawLine(1429,634,1435,638,p);
    }

    /** Value is either integer km/h or tenths of a second. A negative value draws dashes.
     * Fixed cells anchor the decimal separator. Only long times shrink to fit the instrument. */
    private float number(Canvas c,long value,boolean time,float x,float baseline,float height,
                         float maxWidth,boolean right){
        int n=0;
        if(value<0){
            digits[n++]=11;
            digits[n++]=11;
        }else{
            if(time){
                digits[n++]=(int)(value%10);
                digits[n++]=10;
                value/=10;
            }
            do{
                digits[n++]=(int)(value%10);
                value/=10;
            }while(value>0);
        }
        float units=-9;
        for(int i=n-1;i>=0;i--)units+=cell(digits[i],i==n-1)+9;
        float sy=height/100f,sx=Math.min(maxWidth/(units+14),sy*(time?1f:1.12f));
        float width=units*sx;
        c.save();
        c.translate(right?x-width:x,baseline);
        c.scale(sx,sy);
        c.skew(-.14054f,0);
        c.translate(0,-100);
        p.setColor(WHITE);
        for(int i=n-1;i>=0;i--){
            int d=digits[i],size=cell(d,i==n-1);
            float pad=d==1?(size-43)/2f:0;
            c.translate(pad,0);
            c.drawPath(glyphs[d],p);
            c.translate(size+9-pad,0);
        }
        c.restore();
        return width;
    }

    private static int cell(int d,boolean leading){
        return d==10?20:d==11?60:d==1 && leading?43:73;
    }

    // Horizon's original outlines, traced in the same 100-unit coordinate system as the mock.
    private static Path[] figures(){
        Path[] paths=new Path[12];
        for(int i=0;i<paths.length;i++){
            paths[i]=new Path();
            paths[i].setFillType(Path.FillType.EVEN_ODD);
        }
        Path p;
        p=paths[0]; p.moveTo(16,0); p.lineTo(56,0); p.quadTo(72,0,72,16); p.lineTo(72,84);
        p.quadTo(72,100,56,100); p.lineTo(16,100); p.quadTo(0,100,0,84); p.lineTo(0,16);
        p.quadTo(0,0,16,0); p.close(); p.moveTo(24,18); p.quadTo(21,18,21,22); p.lineTo(21,78);
        p.quadTo(21,82,24,82); p.lineTo(48,82); p.quadTo(51,82,51,78); p.lineTo(51,22);
        p.quadTo(51,18,48,18); p.close();
        p=paths[1]; p.moveTo(0,12); p.lineTo(27,0); p.lineTo(43,0); p.lineTo(43,100); p.lineTo(21,100);
        p.lineTo(21,23); p.lineTo(0,30); p.close();
        p=paths[2]; p.moveTo(1,30); p.lineTo(1,17); p.quadTo(1,0,18,0); p.lineTo(56,0);
        p.quadTo(72,0,72,16); p.lineTo(72,43); p.quadTo(72,59,56,59); p.lineTo(25,59);
        p.quadTo(21,59,21,63); p.lineTo(21,82); p.lineTo(72,82); p.lineTo(72,100); p.lineTo(0,100);
        p.lineTo(0,57); p.quadTo(0,41,16,41); p.lineTo(47,41); p.quadTo(51,41,51,37); p.lineTo(51,22);
        p.quadTo(51,18,47,18); p.lineTo(26,18); p.quadTo(22,18,22,22); p.lineTo(22,30); p.close();
        p=paths[3]; p.moveTo(1,0); p.lineTo(56,0); p.quadTo(72,0,72,16); p.lineTo(72,36);
        p.quadTo(72,46,63,49); p.quadTo(72,52,72,63); p.lineTo(72,84); p.quadTo(72,100,56,100);
        p.lineTo(0,100); p.lineTo(0,82); p.lineTo(47,82); p.quadTo(51,82,51,78); p.lineTo(51,62);
        p.quadTo(51,58,47,58); p.lineTo(11,58); p.lineTo(11,40); p.lineTo(47,40);
        p.quadTo(51,40,51,36); p.lineTo(51,22); p.quadTo(51,18,47,18); p.lineTo(1,18); p.close();
        p=paths[4]; p.moveTo(33,0); p.lineTo(55,0); p.lineTo(22,61); p.lineTo(46,61); p.lineTo(46,34);
        p.lineTo(66,34); p.lineTo(66,61); p.lineTo(77,61); p.lineTo(77,79); p.lineTo(66,79);
        p.lineTo(66,100); p.lineTo(46,100); p.lineTo(46,79); p.lineTo(0,79); p.lineTo(0,61); p.close();
        p=paths[5]; p.moveTo(1,0); p.lineTo(70,0); p.lineTo(70,18); p.lineTo(22,18); p.lineTo(22,39);
        p.lineTo(56,39); p.quadTo(72,39,72,55); p.lineTo(72,84); p.quadTo(72,100,56,100);
        p.lineTo(0,100); p.lineTo(0,82); p.lineTo(47,82); p.quadTo(51,82,51,78); p.lineTo(51,61);
        p.quadTo(51,57,47,57); p.lineTo(1,57); p.close();
        p=paths[6]; p.moveTo(70,0); p.lineTo(70,18); p.lineTo(25,18); p.quadTo(21,18,21,22);
        p.lineTo(21,39); p.lineTo(56,39); p.quadTo(72,39,72,55); p.lineTo(72,84);
        p.quadTo(72,100,56,100); p.lineTo(16,100); p.quadTo(0,100,0,84); p.lineTo(0,16);
        p.quadTo(0,0,16,0); p.close(); p.moveTo(21,57); p.lineTo(21,78); p.quadTo(21,82,25,82);
        p.lineTo(47,82); p.quadTo(51,82,51,78); p.lineTo(51,61); p.quadTo(51,57,47,57); p.close();
        p=paths[7]; p.moveTo(0,0); p.lineTo(72,0); p.lineTo(72,18); p.lineTo(37,100); p.lineTo(14,100);
        p.lineTo(50,18); p.lineTo(0,18); p.close();
        p=paths[8]; p.moveTo(17,0); p.lineTo(55,0); p.quadTo(71,0,71,16); p.lineTo(71,36);
        p.quadTo(71,46,63,49); p.quadTo(72,52,72,63); p.lineTo(72,84); p.quadTo(72,100,56,100);
        p.lineTo(16,100); p.quadTo(0,100,0,84); p.lineTo(0,63); p.quadTo(0,52,9,49);
        p.quadTo(1,46,1,36); p.lineTo(1,16); p.quadTo(1,0,17,0); p.close(); p.moveTo(26,18);
        p.quadTo(22,18,22,22); p.lineTo(22,36); p.quadTo(22,40,26,40); p.lineTo(46,40);
        p.quadTo(50,40,50,36); p.lineTo(50,22); p.quadTo(50,18,46,18); p.close(); p.moveTo(25,58);
        p.quadTo(21,58,21,62); p.lineTo(21,78); p.quadTo(21,82,25,82); p.lineTo(47,82);
        p.quadTo(51,82,51,78); p.lineTo(51,62); p.quadTo(51,58,47,58); p.close();
        p=paths[9]; p.moveTo(2,100); p.lineTo(2,82); p.lineTo(47,82); p.quadTo(51,82,51,78);
        p.lineTo(51,61); p.lineTo(16,61); p.quadTo(0,61,0,45); p.lineTo(0,16); p.quadTo(0,0,16,0);
        p.lineTo(56,0); p.quadTo(72,0,72,16); p.lineTo(72,84); p.quadTo(72,100,56,100); p.close();
        p.moveTo(51,43); p.lineTo(51,22); p.quadTo(51,18,47,18); p.lineTo(25,18);
        p.quadTo(21,18,21,22); p.lineTo(21,39); p.quadTo(21,43,25,43); p.close();
        p=paths[10]; p.moveTo(0,80); p.lineTo(20,80); p.lineTo(20,99); p.lineTo(9,113);
        p.lineTo(0,113); p.lineTo(6,100); p.lineTo(0,100); p.close();
        p=paths[11]; p.moveTo(0,43); p.lineTo(60,43); p.lineTo(60,58); p.lineTo(0,58); p.close();
        return paths;
    }
}
