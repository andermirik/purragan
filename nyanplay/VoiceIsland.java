package dev.univ.nyanplay;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.function.IntConsumer;
import static android.view.WindowManager.LayoutParams.*;

/** Only a clarification in an existing wheel-key session accepts touch. */
final class VoiceIsland {
    private static final int WARM=0xffffb568, COOL=0xff9edbff, OFF=0xff999999;
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final WindowManager windows;
    private final LinearLayout row;
    private final float scale;
    private final int resultWidth;
    private final WindowManager.LayoutParams layout;
    private LinearLayout question;
    private ValueAnimator reveal;
    private Meter meter;

    VoiceIsland(Context context){
        windows=context.getSystemService(WindowManager.class);
        DisplayMetrics m=context.getResources().getDisplayMetrics();
        scale=Math.min(m.widthPixels/1280f,m.heightPixels/640f);
        resultWidth=m.widthPixels-px(130);
        row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        row.setMinimumHeight(px(86));
        row.setPadding(px(32),px(12),px(32),px(12));
        GradientDrawable face=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xe6202020,0xf0090909});
        face.setCornerRadius(px(43));
        face.setStroke(Math.max(1,px(1)),0x38ffffff);
        row.setBackground(face);
        layout=new WindowManager.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,
                TYPE_ACCESSIBILITY_OVERLAY,FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT);
        layout.gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        // Leave the OEM climate controls (bottom 105 px at 1920 × 720) visible.
        layout.y=px(106);
    }

    private int px(int n){return Math.round(n*scale);}

    private void stopMotion(){
        if(reveal!=null){reveal.cancel();reveal=null;}
    }

    private void clear(){
        stopMotion();
        question=null;
        meter=null;
        row.removeAllViews();
    }

    private boolean show(boolean touchable){
        if(windows==null){clear();return false;}
        row.setVisibility(View.VISIBLE);
        int flags=(layout.flags&~(FLAG_NOT_TOUCHABLE|FLAG_NOT_TOUCH_MODAL))
                | (touchable?FLAG_NOT_TOUCH_MODAL:FLAG_NOT_TOUCHABLE);
        boolean changed=layout.flags!=flags;
        layout.flags=flags;
        try{
            if(row.getParent()==null)windows.addView(row,layout);
            else if(changed)windows.updateViewLayout(row,layout);
            return true;
        }catch(RuntimeException failure){
            Log.w("Purragan","Voice overlay unavailable: "+failure.getClass().getSimpleName());
            hide();
            return false;
        }
    }

    void hide(){
        row.setVisibility(View.GONE);
        clear();
        if(row.getParent()==null)return;
        try{windows.removeViewImmediate(row);}
        catch(RuntimeException failure){
            Log.w("Purragan","Voice overlay release: "+failure.getClass().getSimpleName());
        }
    }

    void listening(){
        if(question!=null){
            stopMotion();
            meter.waiting=false;
            meter.invalidate();
            return;
        }
        clear();
        meter=new Meter(row.getContext());
        row.addView(meter,px(200),px(62));
        show(false);
    }

    void level(float normalized){
        if(meter!=null)meter.push(normalized);
    }

    void processing(){
        clear();
        waitingMeter(row);
        if(show(false))animateWait();
    }

    private void waitingMeter(LinearLayout parent){
        meter=new Meter(row.getContext());
        meter.waiting=true;
        parent.addView(meter,px(100),px(34));
    }

    private void animateWait(){
        if(!ValueAnimator.areAnimatorsEnabled())return;
        Meter target=meter;
        reveal=ValueAnimator.ofFloat(0,1);
        reveal.setDuration(960);
        reveal.setInterpolator(new android.view.animation.LinearInterpolator());
        reveal.setRepeatCount(ValueAnimator.INFINITE);
        reveal.addUpdateListener(animation->{
            target.phase=animation.getAnimatedFraction();
            target.invalidate();
        });
        reveal.start();
    }

    boolean message(String text){
        clear();
        label(text);
        return show(false);
    }

    private TextView title(String text,int size){
        return title(text,size,scale);
    }

    private TextView title(String text,int size,float zoom){
        TextView title=new TextView(row.getContext());
        title.setTextColor(Color.WHITE);
        title.setTypeface(MEDIUM);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,size*zoom);
        title.setGravity(Gravity.CENTER);
        title.setIncludeFontPadding(false);
        title.setText(text);
        return title;
    }

    boolean question(String text,boolean retry,String[] choices,IntConsumer select){
        clear();
        Context context=row.getContext();
        LinearLayout panel=new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER);
        if(retry){
            TextView hint=title("Не понял ответ. Попробуйте ещё раз",20);
            hint.setTextColor(0xffc7c7cc);
            panel.addView(hint);
        }
        LinearLayout header=new LinearLayout(context);
        header.setGravity(Gravity.CENTER);
        // Keep the touch targets fixed when the microphone opens.
        waitingMeter(header);
        TextView prompt=title(text,25);
        prompt.setMaxWidth(px(600));
        prompt.setPadding(px(16),px(8),0,px(8));
        header.addView(prompt);
        panel.addView(header);
        int columns=choices.length==4?2:choices.length;
        for(int i=0;i<choices.length;i+=columns){
            LinearLayout line=new LinearLayout(context);
            for(int j=0;j<columns;j++){
                int index=i+j;
                TextView button=title(choices[index],24);
                button.setBackground(Glass.buttonBackground(scale,false));
                button.setOnClickListener(v->{
                    // A queued click must not answer a replacement or repeated question.
                    if(question!=panel || !panel.isEnabled())return;
                    panel.setEnabled(false);
                    select.accept(index);
                });
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(660/columns),px(70));
                if(j>0)lp.leftMargin=px(12);
                lp.topMargin=px(10);
                line.addView(button,lp);
            }
            panel.addView(line);
        }
        question=panel;
        row.addView(panel);
        if(!show(choices.length>0))return false;
        animateWait();
        return true;
    }

    private void label(String text){
        TextView title=title(text,25);
        title.setMaxWidth(px(560));
        if(row.getChildCount()>0)title.setPadding(px(20),0,0,0);
        row.addView(title);
    }

    // Only the subject is known before dispatch. Relative levels and even
    // availability are resolved by the adapter against live vehicle state.
    void pending(String packet){
        String[] commands=packet.split(" ");
        String[] parts=commands[0].split(":");
        String kind=parts[0];
        String value=parts[parts.length-1];
        String subject;
        switch(kind){
            case "status":subject="Состояние автомобиля";break;
            case "window":subject="Окна";break;
            case "seat":
                int region=parts.length==3?VoiceNluQuestion.region(parts[1]):0;
                subject=region==0?"Подогрев кресла":"Подогрев · "+VoiceNluQuestion.seatLabel(region);
                break;
            case "camera":subject="Камера";break;
            case "carplay":subject="CarPlay";break;
            case "spoiler":subject="Спойлер";break;
            case "shade":subject="Шторка";break;
            default:
                if(kind.equals("delta"))kind="climate";
                if(kind.equals("fan_delta"))kind="fan";
                Glyph glyph=new Glyph(row.getContext(),kind,parts[parts.length-1]);
                if(parts.length==3)glyph.places=VoiceNluQuestion.region(parts[1]);
                glyph.describe();
                subject=glyph.caption;
        }
        if(subject!=null){
            if(value.equals("on"))subject+=" → вкл";
            else if(value.equals("off"))subject+=" → выкл";
            else if(value.equals("up"))subject+=" → поднять";
            else if(value.equals("down"))subject+=" → опустить";
            else if(value.equals("open"))subject+=" → открыть";
            else if(value.equals("close"))subject+=" → закрыть";
            else if(kind.equals("window") && value.matches("[0-9]+"))subject+=" → "+value+"%";
            else if(parts[0].equals("climate"))subject+=" → "+value.replace('.',',')+" °C";
        }
        String more=commands.length>1?"  +"+(commands.length-1):"";
        clear();
        waitingMeter(row);
        label(subject==null?"Проверяю команду…":subject+more+"…");
        if(show(false))animateWait();
    }

    void result(String packet,String text){result(packet,text,false);}

    void result(String packet,String text,boolean partial){
        clear();
        LinkedHashMap<String,Glyph> icons=new LinkedHashMap<>();
        boolean reading=false;
        for(String action:packet.split(" ")){
            if(action.isEmpty())continue;
            String[] parts=action.split(":");
            String kind=parts[0],value=parts[parts.length-1];
            if(kind.equals("status"))reading=true;
            String place=parts.length==3?parts[1]:"";
            if(kind.equals("ventilation"))place="driver";
            String key=kind+":"+value;
            Glyph glyph=icons.get(key);
            if(glyph==null){
                glyph=new Glyph(row.getContext(),kind,value);
                icons.put(key,glyph);
            }
            glyph.places|=VoiceNluQuestion.region(place);
        }
        int width=0;
        for(Glyph glyph:icons.values()){
            if(width>0)width+=42;
            width+=glyph.width()+glyph.describe();
        }
        int available=resultWidth;
        if(partial){
            TextView note=title("Частично",21);
            note.setTextColor(0xffffb765);
            note.setPadding(0,0,px(18),0);
            row.addView(note);
            available-=px(145);
        }
        if(reading){
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setTypeface(MEDIUM);
            paint.setTextSize(25*scale);
            available-=Math.min(px(560),px(22)+(int)Math.ceil(paint.measureText(text)));
        }
        float size=Math.min(scale,available/(float)Math.max(width,1));
        for(Glyph glyph:icons.values()){
            if(row.getChildCount()>(partial?1:0)){
                View divider=new View(row.getContext());
                divider.setBackgroundColor(0x36ffffff);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(Math.max(1,px(1)),px(38));
                lp.leftMargin=lp.rightMargin=Math.round(20*size);
                row.addView(divider,lp);
            }
            row.addView(glyph,Math.round(glyph.width()*size),Math.round(58*size));
            if(glyph.caption!=null){
                LinearLayout copy=new LinearLayout(row.getContext());
                copy.setOrientation(LinearLayout.VERTICAL);
                copy.setPadding(Math.round(15*size),0,0,0);
                TextView caption=title(glyph.caption,19,size);
                caption.setTextColor(0xffc7c7cc);
                TextView detail=title(glyph.detail,26,size);
                if(glyph.tone==OFF)detail.setTextColor(0xffc7c7cc);
                copy.addView(caption,WRAP_CONTENT,WRAP_CONTENT);
                copy.addView(detail,WRAP_CONTENT,WRAP_CONTENT);
                row.addView(copy);
            }
        }
        if(reading || icons.isEmpty())label(text);
        else if(icons.size()==1){
            Glyph only=icons.values().iterator().next();
            if(only.caption==null){
                if(Integer.bitCount(only.places)<=1)label(text);
                else if(only.kind.equals("window"))
                    label(only.value.equals("0")?"Окна закрыты":"Открыто на "+only.value+"%");
            }
        }
        if(!show(false) || icons.isEmpty() || !ValueAnimator.areAnimatorsEnabled())return;
        // One finite animation for the whole packet, independent of the microphone.
        reveal=ValueAnimator.ofFloat(0,1);
        reveal.setDuration(240);
        reveal.addUpdateListener(animation->{
            float fraction=animation.getAnimatedFraction();
            for(Glyph glyph:icons.values())glyph.enter(fraction);
        });
        reveal.start();
    }

    /** Amber is waiting. The white microphone uses real samples only. */
    private static final class Meter extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] history=new float[27];
        private boolean waiting;
        private float phase;
        Meter(Context context){
            super(context);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
        }
        void push(float sample){
            System.arraycopy(history,1,history,0,history.length-1);
            history[history.length-1]=Float.isFinite(sample)?Math.max(0,Math.min(1,sample)):0;
            invalidate();
        }
        @Override protected void onDraw(Canvas c){
            c.save();
            c.scale(getWidth()/200f,getHeight()/62f);
            if(waiting){
                p.setColor(WARM);
                p.setStrokeWidth(7);
                for(int i=-5;i<=5;i++){
                    float x=100+16*i;
                    float envelope=1-i*i/30f;
                    float pulse=(float)Math.cos(2*Math.PI*(phase-i*.095));
                    float dy=3+envelope*(12+9*pulse);
                    c.drawLine(x,31-dy,x,31+dy,p);
                }
                c.restore();
                return;
            }
            p.setColor(Color.WHITE);
            p.setStrokeWidth(3.2f);
            c.drawRoundRect(9,14,23,36,7,7,p);
            c.drawArc(4,17,28,41,0,180,false,p);
            c.drawLine(16,41,16,48,p);
            c.drawLine(11,48,21,48,p);
            p.setStrokeWidth(3.8f);
            for(int i=0;i<history.length;i++){
                float x=48+5.7f*i,dy=27*history[i]+.1f;
                c.drawLine(x,31-dy,x,31+dy,p);
            }
            c.restore();
        }
    }

    private static final class Glyph extends View {
        private final String kind,value;
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path=new Path();
        private final int tone;
        private String caption,detail;
        private int places;
        private float progress=1;

        Glyph(Context context,String kind,String value){
            super(context);
            this.kind=kind;
            this.value=value;
            boolean off=value.equals("off") || value.equals("close") || value.equals("down") || value.equals("0");
            boolean cool=kind.equals("ventilation") || kind.equals("window") || kind.equals("ac")
                    || kind.equals("fan") || kind.equals("direction") || kind.equals("defog");
            tone=off?OFF:cool?COOL:WARM;
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(3.3f);
        }

        int width(){return kind.equals("seat") || kind.equals("ventilation") || kind.equals("window")?90:58;}

        // The adapter has resolved relative requests and per-seat maxima before this point.
        int describe(){
            boolean off=tone==OFF;
            detail=off?"Выкл.":"Включён";
            switch(kind){
                case "wheel":caption="Обогрев руля";break;
                case "recall":caption="Профиль кресла "+value;detail="Команда принята";break;
                case "seat":
                    caption=VoiceNluQuestion.seatLabel(places);
                    detail=off?"Подогрев выкл.":"Подогрев "+value;
                    break;
                case "ventilation":caption="Вентиляция";detail=off?"Выкл.":"Уровень "+value;break;
                case "windshield":caption="Лобовое стекло";detail=off?"Выкл.":"Обогрев";break;
                case "rear_glass":caption="Заднее стекло";detail=off?"Выкл.":"Обогрев";break;
                case "defog":caption="Обдув лобового";break;
                case "climate":caption="Температура";detail=value.replace('.',',')+" °C";break;
                case "fan":caption="Вентилятор";detail="Скорость "+value;break;
                case "direction":
                    caption="Обдув";
                    detail=value.equals("face")?"В лицо":value.equals("feet")?"В ноги":
                            value.equals("feet_face")?"В ноги и лицо":"В ноги и на стекло";
                    break;
                case "ac":caption="Кондиционер";break;
                case "hvac":caption="Климат";break;
                case "auto":caption="Авторежим";break;
                case "recirc":caption="Рециркуляция";detail=off?"Выкл.":"Включена";break;
                default:return 0;
            }
            p.setTypeface(MEDIUM);
            p.setTextSize(19);
            float small=p.measureText(caption);
            p.setTextSize(26);
            return 17+(int)Math.ceil(Math.max(small,p.measureText(detail)));
        }

        void enter(float amount){
            // Labels are fully visible from frame zero, even in long packets.
            float next=.72f+.28f*amount;
            if(progress==next)return;
            progress=next;
            setAlpha(progress);
            setTranslationY((1-amount)*getHeight()*.06f);
            invalidate();
        }

        @Override protected void onDraw(Canvas c){
            c.save();
            c.scale(getHeight()/48f,getHeight()/48f);
            p.setColor(tone);
            p.setStyle(Paint.Style.STROKE);
            path.rewind();
            switch(kind){
                case "wheel":
                    c.drawArc(5,5,43,43,-90,360*progress,false,p);
                    c.drawCircle(24,24,5,p);
                    path.moveTo(6,21);path.quadTo(24,15,42,21);
                    path.moveTo(5,24);path.quadTo(21,24,21,43);
                    path.moveTo(43,24);path.quadTo(27,24,27,43);
                    c.drawPath(path,p);
                    break;
                case "seat":case "ventilation":
                    chair(c);
                    break;
                case "recall":
                    chair(c);
                    p.setStyle(Paint.Style.STROKE);
                    arrow(c,23,15,42,15);
                    arrow(c,42,15,23,15);
                    break;
                case "windshield":case "defog":case "rear_glass":
                    if(kind.equals("rear_glass"))c.drawRoundRect(4,10,44,38,3,3,p);
                    else{
                        path.moveTo(4,12);path.quadTo(24,2,44,12);path.lineTo(38,40);
                        path.quadTo(24,36,10,40);path.close();c.drawPath(path,p);
                    }
                    if(kind.equals("defog")){
                        for(int x=17;x<=31;x+=7)arrow(c,x,31,x,17);
                    }else waves(c,24,16,3);
                    break;
                case "window":
                    pane(c);
                    break;
                case "shade":
                    c.drawRoundRect(6,5,42,43,5,5,p);
                    c.drawLine(6,17,42,17,p);
                    c.drawLine(18,25,24,31,p);c.drawLine(24,31,30,25,p);
                    break;
                case "spoiler":
                    path.moveTo(4,8);path.lineTo(44,8);path.lineTo(40,14);path.lineTo(8,14);path.close();
                    c.drawPath(path,p);
                    c.drawLine(14,14,14,26,p);c.drawLine(34,14,34,26,p);
                    c.drawRoundRect(5,26,43,38,4,4,p);
                    break;
                case "status":
                    if(value.equals("range")){
                        c.drawRoundRect(6,6,26,41,3,3,p);
                        c.drawLine(6,20,26,20,p);c.drawLine(3,41,29,41,p);
                        path.moveTo(26,25);path.quadTo(33,25,33,32);
                        path.cubicTo(33,40,42,40,42,32);path.lineTo(42,16);
                        path.lineTo(34,8);c.drawPath(path,p);
                        break;
                    }
                    // Engine temperature uses the same thermometer as climate.
                case "climate":
                    c.drawRoundRect(16,5,28,34,6,6,p);
                    c.drawLine(22,16,22,32,p);c.drawLine(34,10,39,10,p);c.drawLine(34,18,37,18,p);
                    p.setStyle(Paint.Style.FILL);c.drawCircle(22,34,9,p);
                    break;
                case "auto":
                    c.drawCircle(24,24,20,p);
                    path.moveTo(15,34);path.lineTo(24,13);path.lineTo(33,34);
                    path.moveTo(18,28);path.lineTo(30,28);c.drawPath(path,p);
                    break;
                case "recirc":
                    c.drawArc(5,10,43,38,0,180,false,p);
                    c.drawArc(5,10,43,38,180,180,false,p);
                    arrow(c,16,10,30,10);arrow(c,32,38,18,38);
                    break;
                case "hvac":
                    c.drawArc(6,7,42,43,-55,290,false,p);
                    c.drawLine(24,4,24,23,p);
                    break;
                case "direction":
                    c.drawCircle(36,9,5,p);
                    path.moveTo(36,19);path.lineTo(33,30);path.lineTo(20,30);path.lineTo(16,43);
                    c.drawPath(path,p);
                    if(value.contains("face"))arrow(c,5,14,24,14);
                    if(value.contains("feet"))arrow(c,5,22,12,34);
                    if(value.equals("feet_glass"))arrow(c,14,16,7,6);
                    break;
                case "fan":
                    fan(c,24,24,1.9f);
                    break;
                case "ac":
                    for(int i=0;i<6;i++){
                        c.drawLine(24,24,24,5,p);c.drawLine(24,14,18,9,p);c.drawLine(24,14,30,9,p);
                        c.rotate(60,24,24);
                    }
                    break;
                case "camera":
                    c.drawRoundRect(4,12,44,39,5,5,p);c.drawCircle(24,25,8,p);
                    c.drawLine(16,7,32,7,p);
                    break;
                case "carplay":
                    c.drawRoundRect(3,8,45,40,5,5,p);
                    path.moveTo(20,16);path.lineTo(32,24);path.lineTo(20,32);path.close();
                    p.setStyle(Paint.Style.FILL);c.drawPath(path,p);
                    break;
                default:
                    c.drawCircle(24,24,19,p);
                    path.moveTo(14,24);path.lineTo(21,31);path.lineTo(34,17);c.drawPath(path,p);
            }
            if(places!=0){
                p.setStyle(Paint.Style.FILL);
                for(int i=0;i<4;i++){
                    int x=54+11*(i%2),y=13+12*(i/2);
                    p.setColor((places&(1<<i))!=0?tone:0x35ffffff);
                    c.drawRoundRect(x,y,x+9,y+10,2.5f,2.5f,p);
                }
            }
            c.restore();
        }

        private void arrow(Canvas c,float x,float y,float endX,float endY){
            c.save();
            c.translate(endX,endY);
            c.rotate((float)Math.toDegrees(Math.atan2(endY-y,endX-x)));
            c.drawLine(-(float)Math.hypot(endX-x,endY-y),0,0,0,p);
            c.drawLine(-4,-3,0,0,p);c.drawLine(-4,3,0,0,p);
            c.restore();
        }

        private void pane(Canvas c){
            c.save();
            if(places==2 || places==8)c.scale(-1,1,24,24);
            path.moveTo(4,36);path.quadTo(12,11,30,11);path.lineTo(44,11);
            path.lineTo(44,36);path.close();
            c.drawPath(path,p);
            c.clipPath(path);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(170);
            // The empty part of the opening is above the glass.
            c.drawRect(4,11+25*Integer.parseInt(value)/100f,44,36,p);
            c.restore();
        }

        private void chair(Canvas c){
            p.setStyle(Paint.Style.FILL);
            c.save();
            c.rotate(-14,10,8);
            c.drawRoundRect(4,3,15,13,3,3,p);
            c.restore();
            path.moveTo(7,17);path.lineTo(14,15);path.quadTo(17,14,18,18);
            path.lineTo(21,28);path.quadTo(22,32,27,31);path.lineTo(38,30);
            path.quadTo(44,29,44,36);path.quadTo(44,39,41,39);path.lineTo(22,39);
            path.quadTo(13,39,11,30);path.close();
            c.drawPath(path,p);
            p.setAlpha(165);c.drawRoundRect(17,42,41,45,1.5f,1.5f,p);
            p.setColor(tone);
            if(kind.equals("ventilation")){
                fan(c,32,13,.83f);
                if(tone!=OFF){
                    int level=Integer.parseInt(value);
                    for(int i=0;i<3;i++){
                        p.setColor(i<level?tone:0x45ffffff);
                        c.drawCircle(25+7*i,25,2.1f,p);
                    }
                }
            }else if(kind.equals("seat") && tone!=OFF)waves(c,32,9,value.equals("1")?1:value.equals("2")?2:3);
        }

        private void waves(Canvas c,float center,float top,int count){
            p.setStyle(Paint.Style.STROKE);
            path.rewind();
            top+=4*(1-progress);
            for(int i=0;i<count;i++){
                float x=center+(i-(count-1)*.5f)*7;
                path.moveTo(x,top);path.cubicTo(x-5,top+6,x+5,top+9,x,top+15);
            }
            c.drawPath(path,p);
        }

        private void fan(Canvas c,float x,float y,float zoom){
            c.save();c.translate(x,y);c.scale(zoom,zoom);
            if(tone!=OFF)c.rotate(120*(progress-1));
            p.setStyle(Paint.Style.FILL);
            c.drawCircle(0,0,2,p);
            path.rewind();
            path.moveTo(-1,-3);path.quadTo(-6,-10,0,-10.5f);path.cubicTo(6,-11,5,-9,3,-7);
            path.lineTo(1,-3);path.close();
            for(int i=0;i<5;i++){c.drawPath(path,p);c.rotate(72);}
            c.restore();
        }
    }
}
