package dev.univ.nyanplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;

/** The switch reflects the controller readback, never a request in flight or gearbox readiness. */
final class HorizonHeader {
    private static final int WHITE=0xfffbfbfd, MIST=0xffb8bdc7, PALE=0xffffb26b;
    private static final int[] STRIPES={0xffcf4521,0xffff772c,0xffffb46b};
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface normal=Typeface.create("sans-serif-medium",Typeface.NORMAL);
    private final Typeface bold=Typeface.create("sans-serif",Typeface.BOLD);
    private final Shader on=gradient(29,113,0xff4e3426,0xff291f1d);
    private final Shader off=gradient(29,113,0xff31343b,0xff202228);
    private final Shader back=gradient(35,107,0xff373940,0xff222429);
    private final Shader fins=gradient(-1,30,0xffffe2a4,0xffff5535);
    private final Shader flame=gradient(23,54,0xffffe2a4,0xffff5535);
    private final Path stripe=new Path(),wings=new Path(),fire=new Path(),core=new Path();
    private final Drawable rocket,arrow;

    HorizonHeader(Context context) {
        rocket=icon(context,"horizon_rocket");
        arrow=icon(context,"nav_back");
        arrow.setBounds(1799,50,1841,92);
        stripe.moveTo(0,0);
        stripe.lineTo(13,-28);
        stripe.lineTo(23,-28);
        stripe.lineTo(10,0);
        stripe.close();
        for(int s=-1;s<=1;s+=2){
            wings.moveTo(s*14,-1);
            wings.quadTo(s*30,6,s*29,30);
            wings.lineTo(s*14,20);
            wings.close();
        }
        fire.moveTo(-8,23);
        fire.quadTo(-11,38,0,54);
        fire.quadTo(11,38,8,23);
        fire.close();
        core.moveTo(-3.8f,23);
        core.lineTo(0,41);
        core.lineTo(3.8f,23);
        core.close();
    }

    private static Shader gradient(float top,float bottom,int from,int to) {
        return new LinearGradient(0,top,0,bottom,from,to,Shader.TileMode.CLAMP);
    }

    private static Drawable icon(Context c,String name) {
        return c.getDrawable(c.getResources().getIdentifier(name,"drawable",c.getPackageName())).mutate();
    }

    private void brand(Canvas c) {
        c.save();
        c.translate(62,84);
        for(int color:STRIPES){
            p.setColor(color);
            c.drawPath(stripe,p);
            c.translate(15,0);
        }
        c.translate(22,0);
        c.skew(-.195f,0);
        p.setColor(WHITE);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTypeface(bold);
        p.setTextSize(38);
        c.drawText("Super Purr",0,0,p);
        c.restore();
    }

    private void capsule(Canvas c,float left,float top,float right,float bottom,
                         Shader shade,int color,int border) {
        float r=(bottom-top)/2;
        p.setColor(color);
        p.setShader(shade);
        c.drawRoundRect(left,top,right,bottom,r,r,p);
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.5f);
        p.setColor(border);
        c.drawRoundRect(left,top,right,bottom,r,r,p);
        p.setStyle(Paint.Style.FILL);
    }

    private void rocket(Canvas c,int x,boolean active) {
        c.save();
        c.translate(x+28,71);
        c.rotate(43);
        c.scale(56f/96,56f/96);
        p.setColor(active?WHITE:0xffa6aebc);
        if(active)p.setShader(fins);
        c.drawPath(wings,p);
        if(active){
            p.setShader(flame);
            c.drawPath(fire,p);
            p.setShader(null);
            p.setColor(0xfffff6c1);
            c.drawPath(core,p);
        }
        p.setColor(active?0xffff9a49:0xff9da7b7);
        c.drawCircle(0,-14,6.3f,p);
        c.restore();
        rocket.setBounds(x,43,x+56,99);
        rocket.draw(c);
    }

    private void label(Canvas c,String s,float x,float y,float max,float size,int color,
                       Paint.Align alignment,Typeface font) {
        p.setColor(color);
        p.setTextAlign(alignment);
        p.setTypeface(font);
        p.setTextSize(size);
        float width=p.measureText(s);
        if(width>max)p.setTextSize(size*max/width);
        c.drawText(s,x,y,p);
    }

    boolean disabled;
    void draw(Canvas c,int raw,boolean pending,boolean compact,String note) {
        brand(c);
        capsule(c,1779,35,1861,107,back,WHITE,0x25ffffff);
        arrow.draw(c);

        boolean known=!pending && (raw==1 || raw==2);
        boolean active=known && raw==1;
        int left=compact?(known?1402:1328):1298;
        if(!compact) capsule(c,left,29,1753,113,active?on:off,WHITE,active?0x5bffaf65:0x21ffffff);
        rocket(c,left+22,active);
        label(c,"Launch Control",left+88,81,174,27,WHITE,Paint.Align.LEFT,normal);
        if(known){
            label(c,active?"Вкл.":"Выкл.",compact?1753:1638,81,compact?78:66,25,
                    active?PALE:0xffdce1ea,Paint.Align.RIGHT,bold);
            if(!compact && disabled){
                label(c,"—",1690,81,62,28,MIST,Paint.Align.CENTER,normal);
            }else if(!compact){
                capsule(c,1651,49.5f,1729,92.5f,null,active?0xffff9b50:0xff54575f,0x24ffffff);
                p.setColor(0xfffafaf8);
                c.drawCircle(active?1707.5f:1672.5f,71,17,p);
            }
        }else{
            String caption=pending?"Проверяем…":(compact?"Нет данных":"Проверить");
            label(c,caption,compact?1753:1729,81,145,24,pending || compact?MIST:PALE,Paint.Align.RIGHT,normal);
        }
        if(!compact){
            if(note==null || note.isEmpty()){
                if(pending)note="Ждём подтверждения";
                else if(!known)note="Состояние неизвестно";
                else note=active?"Готовность коробки неизвестна":"Только на закрытой трассе";
            }
            label(c,note,1535,151,362,23,MIST,Paint.Align.CENTER,normal);
        }
    }
}
