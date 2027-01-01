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
import java.util.Map;
import java.util.function.IntConsumer;
import static dev.univ.nyanplay.VoiceArt.*;
import static android.view.WindowManager.LayoutParams.*;

/** Only a clarification in an existing wheel-key session accepts touch. */
final class VoiceIsland {
    private static final Typeface MEDIUM=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final WindowManager windows;
    private final LinearLayout row;
    private final float scale;
    private final int resultWidth;
    private final WindowManager.LayoutParams layout;
    private LinearLayout question;
    private ValueAnimator reveal, rotation;
    private Meter meter;

    VoiceIsland(Context context){
        windows=context.getSystemService(WindowManager.class);
        DisplayMetrics m=context.getResources().getDisplayMetrics();
        // 1920 x 720: 129 px high, 87 px artwork. Keep the climate strip independent.
        scale=Math.min(m.widthPixels/1280f,m.heightPixels/480f);
        resultWidth=m.widthPixels-px(130);
        row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        row.setMinimumHeight(px(86));
        row.setPadding(px(32),px(12),px(32),px(12));
        GradientDrawable face=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xeb1a1b1e,0xf00e0f11});
        face.setCornerRadius(px(43));
        face.setStroke(Math.max(1,px(1)),0x38ffffff);
        row.setBackground(face);
        layout=new WindowManager.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,
                TYPE_ACCESSIBILITY_OVERLAY,FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT);
        layout.gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        // Leave the OEM climate controls (bottom 105 px at 1920 × 720) visible.
        layout.y=Math.round(m.heightPixels*119f/720);
    }

    private int px(int n){return Math.round(n*scale);}

    private void stopMotion(){
        if(reveal!=null){reveal.cancel();reveal=null;}
        if(rotation!=null){rotation.cancel();rotation=null;}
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
        row.addView(new Glyph(row.getContext(),"info",""),px(46),px(46));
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
        return question(text,retry,choices,select,false);
    }

    boolean question(String text,boolean retry,String[] choices,IntConsumer select,boolean speech){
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
        meter.speaking=speech;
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
        result(packet,text,partial,java.util.Collections.emptyMap());
    }

    void result(String packet,String text,boolean partial,Map<String,Number> samples){
        clear();
        LinkedHashMap<String,Glyph> icons=new LinkedHashMap<>();
        boolean reading=false;
        for(String action:packet.split(" ")){
            if(action.isEmpty())continue;
            String[] parts=action.split(":");
            String kind=parts[0],value=parts[parts.length-1];
            if(kind.equals("status")){reading=true;kind=value;}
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
        boolean spins=false,travel=false;
        for(Glyph glyph:icons.values()){
            glyph.bind(samples);
            spins|=glyph.turns>0;
            travel|=glyph.start!=glyph.target;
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
        float size=Math.min(scale,Math.max(1,available)/(float)Math.max(width,1));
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
        // One clock for every visible fan. Whole turns keep the loop seamless.
        if(spins){
            rotation=ValueAnimator.ofFloat(0,1);
            rotation.setDuration(5000);
            rotation.setRepeatCount(ValueAnimator.INFINITE);
            rotation.setInterpolator(new android.view.animation.LinearInterpolator());
            rotation.addUpdateListener(animation->{
                for(Glyph glyph:icons.values())if(glyph.turns>0){
                    glyph.angle=360*glyph.turns*animation.getAnimatedFraction();
                    glyph.invalidate();
                }
            });
            rotation.start();
        }
        reveal=ValueAnimator.ofFloat(0,1);
        reveal.setDuration(travel?480:240);
        reveal.addUpdateListener(animation->{
            float fraction=animation.getAnimatedFraction();
            for(Glyph glyph:icons.values())glyph.enter(fraction);
        });
        reveal.start();
    }

    /** Amber is waiting. The white microphone uses real samples only. */
    private static final class Meter extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final VoiceArt art=new VoiceArt();
        private final float[] history=new float[27];
        private boolean waiting, speaking;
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
                if(speaking){
                    c.save();c.translate(-4,7);
                    art.draw(c,"audio","",Color.WHITE,0,0,0,1);
                    c.restore();c.translate(49,0);c.scale(.75f,1);
                }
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
            c.save();c.translate(-4,10);c.scale(.88f,.88f);
            art.draw(c,"mic","",Color.WHITE,0,0,0,1);
            c.restore();
            p.setColor(Color.WHITE);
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
        private final VoiceArt art=new VoiceArt();
        private int tone,turns;
        private float start,target,angle;
        private String caption,detail;
        private int places;
        private float progress=1;

        Glyph(Context context,String kind,String value){
            super(context);
            this.kind=kind;
            this.value=value;
            boolean off=value.equals("off") || value.equals("close") || value.equals("down") || value.equals("0");
            boolean cool=kind.equals("ventilation") || kind.equals("ac")
                    || kind.equals("fan") || kind.equals("direction") || kind.equals("defog");
            tone=kind.equals("window")?COOL:off?OFF:cool?COOL:WARM;
            if(kind.equals("info"))tone=0xffc7c7cc;
        }

        void bind(Map<String,Number> samples){
            switch(kind){
                case "seat":case "ventilation":case "fan":
                    target=tone==OFF?0:Integer.parseInt(value);
                    if(!kind.equals("seat") && target>0)turns=1+(int)target;
                    break;
                case "engine":
                    Number coolant=samples.get("engine");
                    if(coolant==null){tone=OFF;return;}
                    target=coolant.floatValue();
                    break;
                case "window":case "climate":target=Float.parseFloat(value);break;
                default:return;
            }
            start=target;
            if(kind.equals("climate") && samples.containsKey("climate"))start=samples.get("climate").floatValue();
            if(kind.equals("window")){
                // A shared icon cannot truthfully animate from different initial positions.
                Number from=null;
                int matched=0;
                for(Map.Entry<String,Number> entry:samples.entrySet()){
                    int mask=VoiceNluQuestion.region(entry.getKey());
                    if((places&mask)==0)continue;
                    if(from!=null && !entry.getValue().equals(from))return;
                    matched|=mask;
                    from=entry.getValue();
                }
                if(from!=null && matched==places)start=from.floatValue();
            }
        }

        int width(){
            int units=VoiceArt.width(kind)+(places!=0?28:0);
            return (int)Math.ceil(units*58/48f);
        }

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
            if(progress==amount)return;
            progress=amount;
            setAlpha(.72f+.28f*amount);
            setTranslationY((1-amount)*getHeight()*.06f);
            invalidate();
        }

        @Override protected void onDraw(Canvas c){
            c.save();
            c.scale(getHeight()/48f,getHeight()/48f);
            float amount=start+(target-start)*progress;
            int color=tone;
            if(kind.equals("climate") || kind.equals("engine") && tone!=OFF)
                color=VoiceArt.temperature(kind.equals("engine"),amount);
            art.draw(c,kind,value,color,places,amount,angle,progress);
            if(places!=0){
                p.setStyle(Paint.Style.FILL);
                for(int i=0;i<4;i++){
                    int x=VoiceArt.width(kind)+6+11*(i%2),y=13+12*(i/2);
                    p.setColor((places&(1<<i))!=0?tone:0x35ffffff);
                    c.drawRoundRect(x,y,x+9,y+10,2.5f,2.5f,p);
                }
            }
            c.restore();
        }
    }
}
