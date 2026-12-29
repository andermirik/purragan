package dev.univ.nyanplay;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

/** Visual layer only. The caller owns the feed and the 1920 × 720 coordinate transform. */
final class HorizonScene {
    private static final float CX=960, CY=402, FOCAL=943, HEIGHT=1.49f;
    private static final float NEAR=FOCAL*HEIGHT/(720-CY), FAR=340;
    private static final int AMBER=0xffff984d;
    private static final String[] MARKS={"100","200","300","400"};
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint image=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF rect=new RectF();
    private final Path path=new Path();
    private final Path clouds=new Path();
    private final float[] streaks=new float[4*285];
    private final Bitmap car,blink;
    // The 640 × 320 nodpi artwork includes the raised blade. Draw that strip
    // separately so its lower edge tracks the OEM position without a second wing.
    private final Rect roof=new Rect(0,0,640,78),body=new Rect(0,105,640,320);
    private final Rect blade=new Rect(132,78,508,91);
    float spoiler=-1;
    private final Shader sky=vertical(0,410,
            new int[]{0xff090e19,0xff242238,0xff683544,0xffbb533e,0xfffc944c,0xffffe283},
            0,.36f,.57f,.69f,.85f,1);
    private final Shader sun=vertical(246,420,new int[]{0xfffff3bc,0xffffbf6a,0xffff774f},0,.6f,1);
    private final Shader halo=new RadialGradient(0,0,1,
            new int[]{0xffffb964,0x54ff7826,0x00ff5e05},new float[]{0,.45f,1},Shader.TileMode.CLAMP);
    private final Shader sunset=light(0xffff943d), lamp=light(0xffffb458), red=light(0xfff52c17), shadow=light(0xff000000);
    private final Shader asphalt=vertical(402,720,
            new int[]{0xffe48b65,0xff75493f,0xff42303a,0xff221d28,0xff0e1018},0,.028f,.09f,.28f,1);
    private final Shader tail=vertical(550,720,new int[]{0x9eff401d,0x56f52816,0x00e12514},0,.47f,1);
    private final Shader edges=new LinearGradient(0,0,1920,0,
            new int[]{0xff080b12,0xfc090b13,0xdd0d0f17,0x300d0f17,0x000d0f17,
                      0x000d0f17,0x300d0f17,0xdd0d0f17,0xfc090b13,0xff080b12},
            new float[]{0,.18f,.285f,.39f,.465f,.535f,.61f,.715f,.82f,1},Shader.TileMode.CLAMP);

    private final Path farRidge=ridge(450,302,555,340,704,289,740,303,763,304,829,347,
            876,351,914,368,964,374,1083,312,1100,312,1147,282,1239,314,1280,311,1385,352);
    private final Path midRidge=ridge(418,294,553,255,579,255,616,272,649,264,706,316,
            727,314,763,333,820,359,901,380,924,390,1029,365,1079,362,1205,268,1281,241,
            1306,232,1425,296);
    private final Path nearRidge=ridge(465,211,640,346,707,327,750,358,831,376,882,398,
            1095,398,1146,370,1250,344,1330,285,1390,309);

    HorizonScene(Context context) {
        Resources res=context.getResources();
        String pkg=context.getPackageName();
        car=BitmapFactory.decodeResource(res,res.getIdentifier("horizon_car","drawable",pkg));
        blink=BitmapFactory.decodeResource(res,res.getIdentifier("horizon_blink","drawable",pkg));
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        for(int i=0;i<18;i++){
            float x=380+i*367%1000,y=245+i*127%115,w=20+i*14;
            clouds.moveTo(x,y);
            clouds.lineTo(x+w,y-2.6f);
            clouds.lineTo(x+w*1.25f,y-1);
            clouds.close();
        }
    }

    private static Shader vertical(float top,float bottom,int[] colors,float... stops) {
        return new LinearGradient(0,top,0,bottom,colors,stops,Shader.TileMode.CLAMP);
    }

    private static Shader light(int color) {
        return new RadialGradient(0,0,1,color,color&0xffffff,Shader.TileMode.CLAMP);
    }

    private static Path ridge(int... points) {
        Path shape=new Path();
        shape.moveTo(-CX,0);
        shape.lineTo(-CX,points[1]-CY);
        for(int i=0;i<points.length;i+=2)shape.lineTo(points[i]-CX,points[i+1]-CY);
        shape.lineTo(CX,points[points.length-1]-CY);
        shape.lineTo(CX,0);
        shape.close();
        return shape;
    }

    private void mountain(Canvas c,Path ridge,int color,float zoom) {
        c.save();
        c.translate(CX,CY);
        c.scale(zoom,zoom);
        p.setColor(color);
        c.drawPath(ridge,p);
        c.restore();
    }

    private void fill(Canvas c,Shader shade,float top,float bottom) {
        p.setColor(0xffffffff);
        p.setShader(shade);
        c.drawRect(0,top,1920,bottom,p);
        p.setShader(null);
    }

    private void glow(Canvas c,Shader shade,float x,float y,float w,float h,int alpha) {
        c.save();
        c.translate(x,y);
        c.scale(w,h);
        p.setColor(0xffffffff);
        p.setAlpha(alpha);
        p.setShader(shade);
        c.drawRect(-1,-1,1,1,p);
        p.setShader(null);
        c.restore();
    }

    private void background(Canvas c,float metres) {
        fill(c,sky,0,CY);
        glow(c,halo,CX,345,442,260,255);
        p.setColor(0xffffffff);
        p.setShader(sun);
        c.drawCircle(CX,362,116,p);
        p.setShader(null);
        // Keep parallax bounded on long drives and independent of measurement resets.
        float drift=metres/(1+metres/650f)-160;
        c.save();
        c.translate(drift*.04f,0);
        p.setColor(0x34ffcb94);
        c.drawPath(clouds,p);
        c.restore();
        mountain(c,farRidge,0xff85403d,1+drift/12800);
        mountain(c,midRidge,0xff492938,1+drift/5200);
        mountain(c,nearRidge,0xff1b192a,1+drift/2200);
        glow(c,sunset,CX,403,216,39,84);
        p.setColor(0xff191826);
        c.drawRect(0,CY,1920,720,p);
        path.moveTo(CX-18,CY);
        path.lineTo(CX+18,CY);
        path.lineTo(1920,494);
        path.lineTo(1920,720);
        path.lineTo(0,720);
        path.lineTo(0,494);
        path.close();
        p.setShader(asphalt);
        flush(c,0xffffffff);
        p.setShader(null);
    }

    // Project longitudinal paint and kerbs in metres onto a single, flat road plane.
    private void strip(float left,float right,float from,float to) {
        if(from>=FAR || to<=NEAR)return;
        float a=FOCAL/Math.max(NEAR,from), b=FOCAL/Math.min(FAR,to);
        path.moveTo(CX+left*a,CY+HEIGHT*a);
        path.lineTo(CX+left*b,CY+HEIGHT*b);
        path.lineTo(CX+right*b,CY+HEIGHT*b);
        path.lineTo(CX+right*a,CY+HEIGHT*a);
        path.close();
    }

    private void flush(Canvas c,int color) {
        p.setColor(color);
        c.drawPath(path,p);
        path.rewind();
    }

    private void roadEdge(Canvas c,int sign,float camera) {
        strip(sign*3.2f,sign*25,NEAR,FAR);flush(c,0xff101019);
        strip(sign*3.23f,sign*4.59f,NEAR,FAR);flush(c,0xff302833);
        strip(sign*2.94f,sign*3.015f,NEAR,FAR);flush(c,0xffffc980);
        strip(sign*2.83f,sign*2.88f,NEAR,FAR);flush(c,0xb3f47935);
        strip(sign*1.21f,sign*1.81f,NEAR,FAR);flush(c,0x28130d16);
        strip(sign*3.04f,sign*3.49f,NEAR,FAR);flush(c,0xffd6b7a3);
        // Above ~85 m the kerb changes by less than a pixel. Batch the visible stripes.
        for(float z=-2.65f-camera%5.3f;z<85;z+=5.3f)
            strip(sign*3.04f,sign*3.49f,z,z+2.65f);
        flush(c,0xffe96136);
        for(float z=-7-camera%7;z<98;z+=7)strip(sign*2.16f,sign*2.227f,z,z+2.7f);
        flush(c,0x98ffecdb);
        strip(sign*3.55f,sign*3.64f,NEAR,FAR);flush(c,0xffac654e);
    }

    private void rail(Canvas c,int sign,float lo,float hi,int color) {
        float a=FOCAL/4,b=FOCAL/FAR,x=sign*4.57f;
        path.moveTo(CX+x*a,CY+(HEIGHT-lo)*a);
        path.lineTo(CX+x*b,CY+(HEIGHT-lo)*b);
        path.lineTo(CX+x*b,CY+(HEIGHT-hi)*b);
        path.lineTo(CX+x*a,CY+(HEIGHT-hi)*a);
        path.close();
        flush(c,color);
    }

    // Two batches of road grain. The exposure length follows speed, the phase follows travel.
    private void texture(Canvas c,float camera,float speed) {
        int dark=0,light=streaks.length;
        for(int i=0;i<streaks.length/4;i++){
            float z=4+((i*15.3627f-camera)%43+43)%43;
            if(z<NEAR)continue;
            float x=(i*3.3179f)%5.58f-2.79f;
            float a=FOCAL/z,b=FOCAL/(z+.075f+(i%9)*.053f+speed/304);
            int offset;
            if(i%3==0){offset=dark;dark+=4;}
            else{light-=4;offset=light;}
            streaks[offset]=CX+x*a;
            streaks[offset+1]=CY+HEIGHT*a;
            streaks[offset+2]=CX+x*b;
            streaks[offset+3]=CY+HEIGHT*b;
        }
        p.setStrokeWidth(1);
        p.setColor(0x27060413);
        c.drawLines(streaks,0,dark,p);
        p.setColor(0x14aea6ac);
        c.drawLines(streaks,light,streaks.length-light,p);
    }

    private void roadside(Canvas c,int sign,float camera) {
        rail(c,sign,0,.82f,0xff171422);
        rail(c,sign,.28f,.65f,0xff352932);
        rail(c,sign,.71f,.75f,0xff835143);
        rail(c,sign,.8f,.844f,0xffffbe88);
        boolean reflector=true;
        for(float z=-12-camera%12;z<112;z+=6,reflector=!reflector){
            if(z<5)continue;
            float k=FOCAL/z,x=CX+sign*4.57f*k;
            p.setColor(0xff131420);
            c.drawRect(x-.06f*k,CY+.69f*k,x+.06f*k,CY+1.45f*k,p);
            if(!reflector)continue;
            p.setColor(0xffffb16b);
            c.drawRect(x-.08f*k,CY+.77f*k,x+.08f*k,CY+.87f*k,p);
        }
        // Far lamps first. At a fixed pitch the visible count is bounded.
        float offset=7-camera%22;
        for(float z=offset+22*(float)Math.floor((FAR-offset)/22);z>4;z-=22){
            float k=FOCAL/z,x=CX+sign*5.06f*k,y=CY-2.25f*k;
            float lampX=x-sign*.81f*k,lampY=y-.16f*k;
            p.setColor(0xff15141c);
            p.setStrokeWidth(Math.max(.8f,k*.074f));
            c.drawLine(x,CY+.99f*k,x,y,p);
            c.drawLine(x,y,lampX,lampY,p);
            glow(c,lamp,lampX,lampY,.60f*k+2,.52f*k+2,112);
            p.setColor(0xffffe5b2);
            p.setStrokeWidth(Math.max(1,.06f*k));
            c.drawLine(lampX-.115f*k,lampY,lampX+.115f*k,lampY+.025f*k,p);
        }
    }

    private void distanceMarks(Canvas c,float camera) {
        for(int n=0;n<=4;n++){
            float z=n*100-camera;
            if(z<NEAR-2 || z>200)continue;
            if(n==0){
                strip(-2.95f,2.95f,z-.12f,z+.08f);
                flush(c,0xd0f5e1c7);
                continue;
            }
            if(n==4){
                for(int parity=0;parity<2;parity++){
                    for(int row=0;row<4;row++){
                        float from=z+row*.38f;
                        for(int col=(row+parity)%2;col<16;col+=2){
                            float left=(col-8)*.37f;
                            strip(left,left+.372f,from,from+.38f);
                        }
                    }
                    flush(c,parity==0?0xe8181722:0xd9fdf2dc);
                }
            }else{
                strip(-2.9f,-1.55f,z,z+.43f);
                strip(1.55f,2.9f,z,z+.43f);
                flush(c,0xccffbd77);
            }
            if(z<4.2f)continue;
            float k=FOCAL/z;
            for(int side=-1;side<=1;side+=2){
                float x=CX+side*(n==4?4.99f:4.52f)*k,y=CY+(HEIGHT-1.42f)*k;
                if(n==4 && z<170)finishPost(c,side,k);
                // Fade the small signs out before they pass behind the two main readouts.
                float fade=Math.min((200-z)/80,(425-Math.abs(x-CX))/120);
                if(fade<=0)continue;
                int alpha=((int)(255*Math.min(1,fade)))<<24;
                p.setColor(alpha|0x222431);
                c.drawRect(x-.048f*k,y,x+.048f*k,y+.65f*k,p);
                p.setColor(alpha|0x13131b);
                c.drawRect(x-.55f*k,y-.5f*k,x+.55f*k,y+.18f*k,p);
                p.setColor(alpha|(AMBER&0xffffff));
                c.drawRect(x-.55f*k,y-.5f*k,x+.55f*k,y-.433f*k,p);
                if(k>=10){
                    p.setColor(alpha|0xfff8ee);
                    p.setTextSize(.448f*k);
                    c.drawText(MARKS[n-1],x,y+.018f*k,p);
                }
            }
        }
    }

    private void finishPost(Canvas c,int side,float k) {
        float x=CX+side*3.85f*k,y=CY-2.25f*k;
        p.setColor(0xff16161e);
        c.drawRect(x-.24f*k,y,x+.24f*k,y+3.74f*k,p);
        p.setColor(AMBER);
        c.drawRect(x-.038f*k,y,x+.038f*k,y+3.74f*k,p);
        p.setColor(0xff171923);
        c.drawRect(x-.36f*k,y,x+.36f*k,y+2.88f*k,p);
        p.setColor(0xffffebd4);
        for(int row=0;row<12;row++){
            float top=y+row*.24f*k;
            for(int col=1-row%2;col<3;col+=2){
                float left=x+(col-1.5f)*.24f*k;
                c.drawRect(left,top,left+.24f*k,top+.24f*k,p);
            }
        }
    }

    private void drawCar(Canvas c,float cx,float y,float k){
        rect.set(cx-320*k,y,cx+320*k,y+320*k);
        rect.bottom=y+78*k;
        c.drawBitmap(car,roof,rect,image);
        rect.top=y+105*k;
        rect.bottom=y+320*k;
        c.drawBitmap(car,body,rect,image);
        c.save();
        c.translate(cx,y);
        c.scale(k,k);
        path.moveTo(-155,77);
        path.lineTo(155,77);
        path.lineTo(166,106);
        path.lineTo(-166,106);
        path.close();
        flush(c,0xff191b26);
        float lift=Math.max(0,spoiler)*.01f;
        float top=98-20*lift;
        for(int side=-1;side<=1;side+=2){
            path.moveTo(side*154,77);
            path.lineTo(side*174,106);
            path.lineTo(side*162,106);
            path.lineTo(side*149,77);
            path.close();
            flush(c,0xff545366);
            if(spoiler<0)continue;
            path.moveTo(side*92,top+6);
            path.lineTo(side*132,top+6);
            path.lineTo(side*116,106);
            path.lineTo(side*95,106);
            path.close();
            flush(c,0xff080911);
        }
        if(spoiler>=0){
            float half=169+19*lift;
            rect.set(-half,top,half,106-15*lift);
            c.drawBitmap(car,blade,rect,image);
        }
        c.restore();
    }

    private void chase(Canvas c,float speed,float travel,float d,long now) {
        float k=FOCAL/d*.00504f,deck=CY+HEIGHT*FOCAL/d;
        float u=Math.min(1,speed/130);
        float y=deck-250*k+(float)(.38*Math.sin(travel*.41)+.72*Math.sin(travel*.17))*u;
        float cx=CX+(float)(1.5*Math.sin(travel*.042)+1.7*Math.sin(travel*.019))*u;
        glow(c,red,cx,deck,314*k,70*k,98);
        for(int side=-1;side<=1;side+=2){
            path.moveTo(cx+side*49*k,y+142*k);
            path.lineTo(cx+side*183*k,y+142*k);
            path.lineTo(cx+side*330*k,720);
            path.lineTo(cx+side*82*k,720);
            path.close();
        }
        p.setShader(tail);
        flush(c,0xffffffff);
        p.setShader(null);
        glow(c,shadow,cx,deck,318*k,52*k,245);
        drawCar(c,cx,y-25*k,k);
        if(speed>0 && now%5700L<115){
            rect.set(cx-32*k,y+32*k,cx+32*k,y+52*k);
            c.drawBitmap(blink,null,rect,image);
        }
        double intensity=Math.max(0,Math.cos((travel-7)*2*Math.PI/22));
        int reflection=(int)(33*Math.pow(intensity,5));
        for(int side=-1;side<=1;side+=2){
            glow(c,red,cx+side*164*k,y+110*k,83*k,45*k,20);
            if(reflection>0)glow(c,lamp,cx+side*104*k,y+10*k,56*k,14*k,reflection);
        }
    }

    void draw(Canvas c,float speedKmh,float travelMetres,float raceMetres,long nowMillis) {
        float speed=Float.isFinite(speedKmh)?Math.max(0,speedKmh):0;
        float travel=Float.isFinite(travelMetres)?Math.max(0,travelMetres):0;
        float t=Math.min(1,speed/115);
        float d=5.56f+.61f*t*t*(3-2*t);
        float camera=travel-d-4.68f;
        background(c,travel);
        for(int side=-1;side<=1;side+=2){
            roadEdge(c,side,camera);
            roadside(c,side,camera);
        }
        texture(c,camera,speed);
        // The start line is relative to the measured run. A reset must not jerk the road.
        if(raceMetres>=0)distanceMarks(c,raceMetres-d-4.68f);
        fill(c,edges,0,720);
        chase(c,speed,travel,d,nowMillis);
    }
}
