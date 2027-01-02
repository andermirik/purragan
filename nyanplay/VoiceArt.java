package dev.univ.nyanplay;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;

/** Native 48-unit artwork selected in the island gallery. No assets or allocations per frame. */
final class VoiceArt {
    static final int WARM=0xffffb36b, COOL=0xffa1dbff, OFF=0xff999999;
    private static final int NEUTRAL=0xfff5f6f7, RED=0xffff4545;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();

    VoiceArt(){
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
    }

    private static float unit(float n){return Math.max(0,Math.min(1,n));}
    private static int mix(int a,int b,float f){
        int rgb=0xff000000;
        for(int shift=0;shift<24;shift+=8){
            int x=(a>>shift)&255,y=(b>>shift)&255;
            rgb|=Math.round(x+(y-x)*f)<<shift;
        }
        return rgb;
    }

    // Same visual scale as the preview. 120 is the stock warning's clear boundary,
    // not a substitute for the instrument cluster warning or a new vehicle alarm.
    static float level(boolean engine,float degrees){
        return unit(engine?(degrees+48)/168:(degrees-18)/14);
    }
    static int temperature(boolean engine,float degrees){
        float level=level(engine,degrees);
        float heat=engine?unit((level-.3f)/.6f):level;
        int base=heat<.5f?mix(COOL,NEUTRAL,2*heat):mix(NEUTRAL,WARM,2*heat-1);
        return engine?mix(base,RED,unit(10*level-9)):base;
    }

    static int width(String kind){
        switch(kind){
            case "window":return 76;
            case "auto":return 68;
            case "recirc":case "spoiler":case "trunk":return 80;
            default:return 48;
        }
    }

    private void stroke(float width){p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);}
    private void fill(){p.setStyle(Paint.Style.FILL);}
    private void line(Canvas c){c.drawPath(path,p);path.rewind();}
    private void badge(Canvas c,float x,float y,float zoom){
        c.save();c.translate(x,y);c.scale(zoom,zoom);
        fill();
        path.moveTo(-5,-3);path.lineTo(0,1);path.lineTo(5,-3);path.lineTo(0,5);path.close();
        line(c);c.restore();
    }

    private void waves(Canvas c,float x,float y,float zoom,int count,float progress){
        c.save();c.translate(x,y+3*(1-progress));c.scale(zoom,zoom);
        stroke(3);
        for(int i=0;i<3;i++){
            int dx=(i-1)*7;
            p.setAlpha(i<count?255:46);
            path.moveTo(dx,8);path.cubicTo(dx+5,2,dx-5,-2,dx,-8);
            line(c);
        }
        p.setAlpha(255);c.restore();
    }

    private void wheel(Canvas c,boolean off,float progress){
        stroke(3.7f);
        if(off){
            path.moveTo(15,6);path.lineTo(33,6);path.cubicTo(39,6,45,15,45,23);
        }else{
            waves(c,24,9,.78f,3,progress);
            stroke(3.7f);
            path.moveTo(37,7.3f);path.cubicTo(41.5f,10,45,17,45,23);
        }
        path.cubicTo(45,31,39,42,32,42);path.lineTo(16,42);path.cubicTo(9,42,3,31,3,23);
        if(off){path.cubicTo(3,15,9,6,15,6);path.close();}
        else path.cubicTo(3,17,6.5f,10,11,7.3f);
        line(c);
        fill();p.setAlpha(66);
        path.moveTo(4,20);path.lineTo(13,21);path.lineTo(17,19);path.lineTo(31,19);
        path.lineTo(35,21);path.lineTo(44,20);path.lineTo(40,27);path.lineTo(33,27);
        path.lineTo(29,32);path.lineTo(19,32);path.lineTo(15,27);path.lineTo(8,27);path.close();
        line(c);p.setAlpha(255);stroke(2.75f);
        path.moveTo(5,24);path.lineTo(15,24);path.lineTo(20,31);path.lineTo(28,31);
        path.lineTo(33,24);path.lineTo(43,24);path.moveTo(17,20);path.lineTo(31,20);
        path.moveTo(20,31);path.lineTo(17,41);path.moveTo(28,31);path.lineTo(31,41);
        line(c);badge(c,24,25,.82f);
    }

    private void fan(Canvas c,float x,float y,float zoom,float angle){
        c.save();c.translate(x,y);c.scale(zoom,zoom);c.rotate(angle,24,24);
        fill();
        path.moveTo(20,18);path.cubicTo(9,7,24,0,29,5);path.cubicTo(34,10,25,10,27,17);path.close();
        for(int i=0;i<4;i++){c.drawPath(path,p);c.rotate(90,24,24);}
        path.rewind();stroke(2.75f);c.drawCircle(24,24,3.8f,p);c.restore();
    }

    private void chair(Canvas c,String kind,int level,float angle,float progress){
        path.moveTo(6,4);path.quadTo(12,1,14,6);path.lineTo(15,12);path.lineTo(6,13);
        path.lineTo(4,7);path.quadTo(3,5,6,4);path.close();
        path.moveTo(6,18);path.lineTo(14,17);path.lineTo(20,32);path.lineTo(38,30);
        path.quadTo(44,30,43,38);path.lineTo(17,38);path.quadTo(12,38,11,34);path.close();
        path.moveTo(17,43);path.lineTo(38,43);line(c);
        if(kind.equals("recall")){
            path.moveTo(23,23);path.lineTo(23,10);path.lineTo(31,19);
            path.lineTo(39,10);path.lineTo(39,23);line(c);
        }else if(kind.equals("ventilation")){
            fan(c,18,1,.6f,angle);
        }else waves(c,31,17,1,level,progress);
    }

    // Window 03. The top edge travels from the top of the aperture to the sill.
    private void pane(Canvas c,int places,float percent){
        c.save();
        if(places==2 || places==4)c.scale(-1,1,38,24);
        path.moveTo(6,38);path.lineTo(24,11);path.quadTo(28,6,36,6);
        path.lineTo(68,6);path.lineTo(63,38);path.close();
        c.save();c.clipPath(path);
        float top=6+32*percent/100;
        fill();p.setAlpha(56);
        c.drawRect(0,top,76,48,p);
        p.setAlpha(255);stroke(2);
        if(percent>0 && percent<100)c.drawLine(0,top+1,76,top+1,p);
        c.drawLine(43,top+5,33,top+20,p);
        c.restore();stroke(2.75f);line(c);c.restore();
    }

    private void thermometer(Canvas c,boolean engine,float degrees){
        c.save();
        if(engine){c.translate(4.32f,-1);c.scale(.82f,.82f);}
        path.moveTo(19,29);path.lineTo(19,9);
        path.cubicTo(19,2.333f,29,2.333f,29,9);path.lineTo(29,29);
        path.cubicTo(36.4f,34,32.9f,45.48f,24,45.48f);
        path.cubicTo(15.1f,45.48f,11.6f,34,19,29);path.close();line(c);
        fill();c.drawCircle(24,36.5f,3.875f,p);
        c.drawRect(22.625f,31.5f-22.5f*level(engine,degrees),25.375f,36.5f,p);
        c.restore();
        if(engine){
            stroke(2.75f);
            path.moveTo(4,42);path.quadTo(9,38,14,42);path.quadTo(19,46,24,42);
            path.quadTo(29,38,34,42);path.quadTo(39,46,44,42);line(c);
        }
    }

    private void defog(Canvas c){
        path.moveTo(10,35);path.lineTo(3,13);path.quadTo(24,1,45,13);path.lineTo(38,35);line(c);
        fill();p.setAlpha(122);
        path.moveTo(10,34);path.quadTo(24,30,38,34);path.lineTo(38,36);path.quadTo(24,32,10,36);path.close();
        line(c);p.setAlpha(255);
        for(int x=15;x<=33;x+=9){
            c.save();c.translate(x,x==24?41:43);
            stroke(2.75f);path.moveTo(0,0);path.cubicTo(5,-8,-4,-10,0,-19);line(c);
            fill();path.moveTo(-4,-17);path.lineTo(0,-25);path.lineTo(4,-17);path.close();line(c);
            c.restore();
        }
    }

    private void outlet(Canvas c,float x,float y,boolean down){
        c.save();c.translate(x,y);
        if(down){c.rotate(90);c.scale(.86f,.86f);}
        fill();path.moveTo(-7,-2);path.lineTo(0,-2);path.lineTo(0,-5);path.lineTo(7,0);
        path.lineTo(0,5);path.lineTo(0,2);path.lineTo(-7,2);path.close();line(c);c.restore();
    }

    private void direction(Canvas c,String value){
        fill();c.drawCircle(38,9,5.175f,p);
        path.moveTo(33,18);path.quadTo(34,14,39,16);path.quadTo(42,17,40,21);path.lineTo(34,34);
        path.quadTo(33,36,29,36);path.lineTo(17,34);path.lineTo(9,42);path.quadTo(6,45,4,41);
        path.quadTo(3,39,6,36);path.lineTo(14,28);path.quadTo(15,27,18,27);path.lineTo(28,29);
        path.close();line(c);
        if(value.contains("face"))outlet(c,21,14,false);
        if(value.contains("feet"))outlet(c,7,value.equals("feet_glass")?22:21,true);
        if(value.equals("feet_glass")){
            c.save();c.translate(5,1);c.scale(.54f,.54f);stroke(2.75f);
            path.moveTo(3,11);path.quadTo(24,1,45,11);path.lineTo(38,35);path.quadTo(24,31,10,35);path.close();
            for(int x=17;x<=31;x+=7){
                path.moveTo(x,33);path.lineTo(x,17);path.moveTo(x-3,20);path.lineTo(x,17);path.lineTo(x+3,20);
            }
            line(c);c.restore();
        }
    }

    private void recirc(Canvas c,boolean off){
        stroke(3.1f);path.moveTo(3,31);path.lineTo(4,25);path.quadTo(5,21,22,19);
        path.lineTo(32,12);path.cubicTo(40,7,52,9,61,13);path.lineTo(75,19);
        path.lineTo(76,31);path.quadTo(76,34,68,34);path.cubicTo(66,42,55,42,54,35);
        path.lineTo(25,35);path.cubicTo(24,42,13,42,12,35);path.lineTo(5,34);path.close();line(c);
        stroke(4);
        if(off){
            path.moveTo(19,4);path.quadTo(20,21,38,24);line(c);
            path.moveTo(36,18);path.lineTo(45,26);path.lineTo(33,29);
        }else{
            c.translate(3,2);c.scale(.92f,.92f);
            path.moveTo(49,15);path.cubicTo(28,15,25,34,51,24);line(c);
            path.moveTo(45,20);path.lineTo(57,22);path.lineTo(49,31);
        }
        fill();path.close();line(c);
    }

    // Gallery silhouette only. The equipment checks and trunk filter remain in force.
    private void liftback(Canvas c,boolean closed){
        c.save();c.translate(84,5);c.scale(-.094f,.094f);
        fill();p.setAlpha(closed?255:214);
        path.moveTo(313,105);path.cubicTo(374,96,486,98,528,116);path.quadTo(565,131,660,182);
        path.quadTo(805,198,875,231);path.lineTo(868,268);path.lineTo(877,329);path.quadTo(855,342,811,343);
        path.cubicTo(817,213,657,207,658,339);path.lineTo(302,336);path.cubicTo(304,208,139,211,140,326);
        path.lineTo(83,311);path.lineTo(60,290);path.lineTo(68,268);path.lineTo(59,251);
        path.lineTo(78,232);path.lineTo(67,187);
        if(closed){path.lineTo(73,177);path.lineTo(128,160);path.quadTo(243,116,313,105);}
        else{path.lineTo(119,181);path.lineTo(174,172);path.lineTo(227,144);path.quadTo(260,119,313,105);}
        path.close();path.moveTo(195,163);path.cubicTo(299,188,493,185,626,197);
        path.quadTo(517,124,467,120);path.cubicTo(355,111,254,122,195,163);path.close();
        path.moveTo(785,221);path.lineTo(827,245);path.lineTo(856,248);path.lineTo(865,233);path.close();
        path.moveTo(76,190);path.lineTo(88,215);path.lineTo(112,218);path.close();
        path.moveTo(306,307);path.lineTo(646,319);path.lineTo(411,294);path.close();line(c);
        path.moveTo(398,115);path.lineTo(412,196);path.lineTo(433,196);path.lineTo(419,115);path.close();line(c);
        stroke(26);c.drawCircle(222,309,46,p);c.drawCircle(737,309,46,p);
        c.restore();
        if(closed)return;
        fill();p.setAlpha(255);path.moveTo(54,14);path.quadTo(63,7,73,7);path.lineTo(77,10);
        path.lineTo(72,10);path.quadTo(64,10,56,16);path.close();line(c);
        stroke(1.35f);c.drawLine(63,11,68,21,p);
    }

    private void spoiler(Canvas c,boolean off){
        p.setAlpha(148);
        path.moveTo(14,21);path.lineTo(21,10);path.quadTo(23,7,28,7);path.lineTo(52,7);
        path.quadTo(57,7,59,10);path.lineTo(66,21);path.moveTo(9,22);path.lineTo(5,28);
        path.lineTo(5,40);path.lineTo(11,43);path.lineTo(69,43);path.lineTo(75,40);
        path.lineTo(75,28);path.lineTo(71,22);path.close();path.moveTo(11,38);path.lineTo(22,36);
        path.lineTo(58,36);path.lineTo(69,38);line(c);
        fill();p.setAlpha(255);
        for(int i=0;i<2;i++){
            path.moveTo(7,30);path.lineTo(12,25);path.lineTo(21,27);path.lineTo(35,27);
            path.lineTo(35,30);path.lineTo(18,30);path.lineTo(10,32);path.close();line(c);
            c.scale(-1,1,40,24);
        }
        badge(c,40,29,.85f);
        if(off)return;
        p.setAlpha(166);
        path.moveTo(26,17);path.lineTo(29,17);path.lineTo(28,22);path.lineTo(25,22);path.close();
        path.moveTo(54,17);path.lineTo(51,17);path.lineTo(52,22);path.lineTo(55,22);path.close();line(c);
        p.setAlpha(255);path.moveTo(16,18);path.lineTo(19,16);path.lineTo(61,16);
        path.lineTo(64,18);path.lineTo(64,19);path.lineTo(16,19);path.close();line(c);
    }

    private void auto(Canvas c){
        c.translate(2,17);c.scale(.64f,.64f);fill();
        path.moveTo(0,21);path.lineTo(9,0);path.lineTo(17,0);path.lineTo(26,21);path.lineTo(20,21);
        path.lineTo(18,17);path.lineTo(8,17);path.lineTo(6,21);path.close();
        path.moveTo(10,12);path.lineTo(16,12);path.lineTo(13,5);path.close();
        path.moveTo(26,0);path.lineTo(32,0);path.lineTo(32,13);path.quadTo(32,16,35,16);path.lineTo(40,16);
        path.quadTo(43,16,43,13);path.lineTo(43,0);path.lineTo(49,0);path.lineTo(49,14);
        path.quadTo(49,21,42,21);path.lineTo(33,21);path.quadTo(26,21,26,14);path.close();
        path.moveTo(51,0);path.lineTo(73,0);path.lineTo(73,5);path.lineTo(65,5);path.lineTo(65,21);
        path.lineTo(59,21);path.lineTo(59,5);path.lineTo(51,5);path.close();line(c);
        stroke(5.5f);c.drawRoundRect(77,2.75f,96,18.25f,4.5f,4.5f,p);
    }

    void draw(Canvas c,String kind,String value,int color,int places,float amount,float angle,float progress){
        c.save();
        path.rewind();stroke(2.75f);p.setColor(color);
        boolean off=color==OFF;
        switch(kind){
            case "wheel":wheel(c,off,progress);break;
            case "seat":case "ventilation":case "recall":chair(c,kind,(int)amount,angle,progress);break;
            case "window":pane(c,places,amount);break;
            case "defog":defog(c);break;
            case "windshield":case "rear_glass":
                if(kind.equals("windshield")){
                    path.moveTo(3,11);path.quadTo(24,1,45,11);path.lineTo(38,39);path.quadTo(24,35,10,39);
                }else{path.moveTo(9,8);path.lineTo(39,8);path.lineTo(45,39);path.lineTo(3,39);}
                path.close();line(c);waves(c,24,23,1,off?0:3,progress);break;
            case "engine":case "climate":thermometer(c,kind.equals("engine"),amount);break;
            case "fan":fan(c,0,0,1,angle);break;
            case "hvac":c.drawRoundRect(3,5,45,43,10,10,p);fan(c,7,7,.71f,0);break;
            case "direction":direction(c,value);break;
            case "auto":auto(c);break;
            case "recirc":recirc(c,off);break;
            case "ac":
                for(int i=0;i<6;i++){
                    c.drawLine(24,4,24,24,p);c.drawLine(19,8,24,13,p);c.drawLine(24,13,29,8,p);
                    c.rotate(60,24,24);
                }
                break;
            case "spoiler":spoiler(c,off);break;
            case "trunk":liftback(c,off);break;
            case "roof":
                if(off){path.moveTo(4,31);path.quadTo(24,23,44,31);path.moveTo(13,21);path.lineTo(35,21);}
                else{path.moveTo(4,30);path.quadTo(24,24,44,30);path.moveTo(10,26);path.lineTo(37,11);path.lineTo(37,23);}
                line(c);break;
            case "shade":
                c.drawRoundRect(8,4,40,44,8,8,p);
                fill();p.setAlpha(71);c.drawRect(10,10,38,20,p);p.setAlpha(255);stroke(2.75f);
                c.drawLine(9,19,39,19,p);c.drawLine(20,15,28,15,p);
                if(off)c.rotate(180,24,31);
                c.drawLine(21,29,24,26,p);c.drawLine(24,26,27,29,p);c.drawLine(24,26,24,36,p);break;
            case "range":
                c.drawRoundRect(7,6,29,42,3,3,p);c.drawRoundRect(13,12,23,20,1,1,p);
                c.drawLine(3,42,32,42,p);path.moveTo(29,23);path.quadTo(35,23,35,29);
                path.lineTo(35,32);path.cubicTo(35,37.33f,43,37.33f,43,32);
                path.lineTo(43,16);path.lineTo(36,8);line(c);break;
            case "camera":
                path.moveTo(4,16);path.lineTo(13,16);path.lineTo(17,10);path.lineTo(31,10);
                path.lineTo(35,16);path.lineTo(44,16);path.lineTo(44,39);path.lineTo(4,39);path.close();
                path.moveTo(19,25);path.quadTo(19,20,24,20);line(c);c.drawCircle(24,25,10,p);break;
            case "carplay":
                c.drawRoundRect(4,8,44,40,7,7,p);fill();path.moveTo(19,14);path.lineTo(34,24);
                path.lineTo(19,34);path.close();line(c);break;
            case "chat":
                stroke(2.6f);
                c.rotate((progress-1)*48,24,24);
                for(int i=0;i<6;i++){
                    path.moveTo(18,27.46f);path.lineTo(18,15.34f);path.lineTo(27.37f,9.93f);
                    path.cubicTo(32.4f,7.03f,38.85f,8.75f,41.75f,13.78f);
                    path.cubicTo(43.55f,16.9f,43.6f,20.8f,41.78f,24);
                    line(c);c.rotate(60,24,24);
                }
                break;
            case "mic":
                c.drawRoundRect(17,4,31,29,7,7,p);c.drawArc(11,8,37,34,0,180,false,p);
                c.drawLine(24,34,24,43,p);c.drawLine(18,43,30,43,p);break;
            case "audio":
                path.moveTo(5,18);path.lineTo(13,18);path.lineTo(24,9);path.lineTo(24,39);
                path.lineTo(13,30);path.lineTo(5,30);path.close();path.moveTo(31,17);path.quadTo(37,24,31,31);
                path.moveTo(37,11);path.quadTo(48,24,37,37);line(c);break;
            case "info":
                fill();c.drawCircle(24,11,3,p);stroke(2.75f);path.moveTo(19,20);path.lineTo(24,20);
                path.lineTo(24,37);path.moveTo(19,37);path.lineTo(29,37);line(c);break;
            case "close":c.drawLine(10,10,38,38,p);c.drawLine(38,10,10,38,p);break;
            default:path.moveTo(6,24);path.lineTo(18,36);path.lineTo(42,12);line(c);
        }
        c.restore();
    }
}
