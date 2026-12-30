package dev.univ.nyanplay;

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
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.LinkedHashMap;
import static android.view.WindowManager.LayoutParams.*;

/** Non-interactive, transient output of the connected wheel-key service. */
final class VoiceIsland {
    private static final int WARM=0xffffb568, COOL=0xff9edbff, OFF=0xff999999;
    private final WindowManager windows;
    private final LinearLayout row;
    private final float scale;
    private Meter meter;

    VoiceIsland(Context context){
        windows=context.getSystemService(WindowManager.class);
        DisplayMetrics m=context.getResources().getDisplayMetrics();
        scale=Math.min(m.widthPixels/1280f,m.heightPixels/640f);
        row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        row.setMinimumHeight(px(86));
        row.setPadding(px(32),px(12),px(32),px(12));
        GradientDrawable face=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xf0161616,0xf4090909});
        face.setCornerRadius(px(72));
        face.setStroke(Math.max(1,px(1)),0x38ffffff);
        row.setBackground(face);
    }

    private int px(int n){return Math.round(n*scale);}

    private void clear(){
        meter=null;
        row.removeAllViews();
    }

    private void show(){
        if(windows==null){clear();return;}
        row.setVisibility(View.VISIBLE);
        if(row.getParent()!=null)return;
        WindowManager.LayoutParams layout=new WindowManager.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,
                TYPE_ACCESSIBILITY_OVERLAY,FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT);
        layout.gravity=Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        layout.y=px(26);
        try{windows.addView(row,layout);}
        catch(RuntimeException failure){
            Log.w("Purragan","Voice overlay unavailable: "+failure.getClass().getSimpleName());
            hide();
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
        clear();
        meter=new Meter(row.getContext());
        row.addView(meter,px(200),px(62));
        show();
    }

    void level(float normalized){
        if(meter!=null)meter.push(normalized);
    }

    void processing(){
        clear();
        ProgressBar spinner=new ProgressBar(row.getContext());
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        row.addView(spinner,px(40),px(40));
        show();
    }

    void message(String text){
        clear();
        label(text);
        show();
    }

    private void label(String text){
        TextView title=new TextView(row.getContext());
        title.setTextColor(Color.WHITE);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(25));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setIncludeFontPadding(false);
        title.setMaxWidth(px(560));
        title.setText(text);
        if(row.getChildCount()>0)title.setPadding(px(20),0,0,0);
        row.addView(title);
    }

    void result(String packet,String text){
        clear();
        LinkedHashMap<String,Glyph> icons=new LinkedHashMap<>();
        int width=0;
        for(String action:packet.split(" ")){
            if(action.isEmpty())continue;
            String[] parts=action.split(":");
            String kind=parts[0],value=parts[parts.length-1];
            String place=parts.length==3?parts[1]:"";
            if(kind.equals("ventilation"))place="driver";
            if(kind.equals("seat") && value.equals("on"))value=String.valueOf(VoiceActions.maxLevel(place));
            String key=kind+":"+value;
            Glyph glyph=icons.get(key);
            if(glyph==null){
                glyph=new Glyph(row.getContext(),kind,value);
                icons.put(key,glyph);
                width+=glyph.width()+50;
            }
            glyph.places|=VoiceNluQuestion.region(place);
        }
        float size=Math.min(scale,px(1150)/(float)Math.max(width,1));
        for(Glyph glyph:icons.values()){
            if(row.getChildCount()>0){
                View divider=new View(row.getContext());
                divider.setBackgroundColor(0x36ffffff);
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(Math.max(1,px(1)),px(38));
                lp.leftMargin=lp.rightMargin=Math.round(24*size);
                row.addView(divider,lp);
            }
            row.addView(glyph,Math.round(glyph.width()*size),Math.round(58*size));
        }
        if(icons.isEmpty() || icons.size()==1 && Integer.bitCount(icons.values().iterator().next().places)<=1)
            label(text);
        show();
    }

    /** Redraw only on incoming samples, with no background timer. */
    private static final class Meter extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] history=new float[27];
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
        private int places;

        Glyph(Context context,String kind,String value){
            super(context);
            this.kind=kind;
            this.value=value;
            boolean off=value.equals("off") || value.equals("close") || value.equals("down") || value.equals("0");
            boolean cool=kind.equals("ventilation") || kind.equals("window") || kind.equals("ac")
                    || kind.equals("fan") || kind.equals("fan_delta") || kind.equals("delta") && value.startsWith("-");
            tone=off?OFF:cool?COOL:WARM;
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(3.3f);
        }

        int width(){return kind.equals("seat") || kind.equals("ventilation") || kind.equals("window")?90:58;}

        @Override protected void onDraw(Canvas c){
            c.save();
            c.scale(getHeight()/48f,getHeight()/48f);
            p.setColor(tone);
            p.setStyle(Paint.Style.STROKE);
            path.rewind();
            switch(kind){
                case "wheel":
                    c.drawCircle(24,24,19,p);
                    c.drawCircle(24,24,5,p);
                    path.moveTo(6,21);path.quadTo(24,15,42,21);
                    path.moveTo(5,24);path.quadTo(21,24,21,43);
                    path.moveTo(43,24);path.quadTo(27,24,27,43);
                    c.drawPath(path,p);
                    break;
                case "seat":case "ventilation":
                    chair(c);
                    break;
                case "windshield":case "defog":case "rear_glass":
                    if(kind.equals("rear_glass"))c.drawRoundRect(4,10,44,38,3,3,p);
                    else{
                        path.moveTo(4,12);path.quadTo(24,2,44,12);path.lineTo(38,40);
                        path.quadTo(24,36,10,40);path.close();c.drawPath(path,p);
                    }
                    waves(c,24,16,3);
                    break;
                case "window":
                    pane(c);
                    break;
                case "shade":
                    c.drawRoundRect(6,5,42,43,5,5,p);
                    c.drawLine(6,17,42,17,p);
                    c.drawLine(18,25,24,31,p);c.drawLine(24,31,30,25,p);
                    break;
                case "climate":case "delta":case "status":
                    c.drawRoundRect(16,5,28,34,6,6,p);
                    c.drawLine(22,16,22,32,p);c.drawLine(34,10,39,10,p);c.drawLine(34,18,37,18,p);
                    p.setStyle(Paint.Style.FILL);c.drawCircle(22,34,9,p);
                    break;
                case "auto":case "recirc":case "fan":case "fan_delta":case "direction":case "hvac":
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
            if(kind.equals("ventilation"))fan(c,32,16,1);
            else if(tone!=OFF)waves(c,32,9,value.equals("1")?1:value.equals("2")?2:3);
        }

        private void waves(Canvas c,float center,float top,int count){
            p.setStyle(Paint.Style.STROKE);
            path.rewind();
            for(int i=0;i<count;i++){
                float x=center+(i-(count-1)*.5f)*7;
                path.moveTo(x,top);path.cubicTo(x-5,top+6,x+5,top+9,x,top+15);
            }
            c.drawPath(path,p);
        }

        private void fan(Canvas c,float x,float y,float zoom){
            c.save();c.translate(x,y);c.scale(zoom,zoom);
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
