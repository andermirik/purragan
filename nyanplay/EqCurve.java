package dev.univ.nyanplay;

import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

final class EqCurve extends View {
    interface Change { void step(int band,int level); }
    private final Change change;
    private static final String[] NAMES={"Бас","Середина","Верх"};
    private static final int[] COLORS={0xffff914f,0xffff644e,0xffff436c};
    private static final int[] TICKS={7,4,0,-4,-7};
    private static final int[] DB_TICKS={12,6,0,-6,-12};
    private final boolean pro;
    private final int count,limit;
    private final float[] x,y;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final NyanHome screen;
    private final int[] levels;
    private final String[] values;
    private Shader tint,shade;
    private float middle,unit;
    private int drag=-1;
    private boolean known;

    EqCurve(NyanHome screen,boolean pro,Change change){
        super(screen.getContext());
        this.screen=screen;
        this.change=change;
        this.pro=pro;
        count=pro?ProEq.COUNT:NAMES.length;
        limit=pro?ProEq.LIMIT:SoundEq.LIMIT;
        x=new float[count];y=new float[count];
        levels=new int[count];values=new String[count];
        setBackground(CarMenu.panel(screen,0xff142032,0xff0f1926,0x21b1c9de,28));
        setClipToOutline(true);
        paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
    }

    private int px(int n){return screen.px(n);}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        middle=(h-px(94))/2f;
        unit=Math.max(1,(middle-px(32))/limit);
        for(int i=0;i<count;i++)x[i]=pro?px(64)+(w-px(94))*(i+.5f)/count:w*(.18f+.32f*i);
        tint=new LinearGradient(0,0,w,0,COLORS,null,Shader.TileMode.CLAMP);
        shade=new LinearGradient(0,0,0,middle*2,0x80ff6539,0x00fa3746,Shader.TileMode.CLAMP);
    }

    void levels(int[] steps,boolean ready){
        known=steps!=null;
        if(known)System.arraycopy(steps,0,levels,0,count);
        if(!ready)drag=-1;
        setEnabled(ready);
        setAlpha(ready?1:.5f);
        for(int i=0;i<count;i++)values[i]=!known?"—":pro?ProEq.db(steps[i]*.5f):(steps[i]>0?"+":"")+steps[i];
        if(pro)setContentDescription("Эквалайзер Bluetooth, 10 полос в децибелах");
        else setContentDescription("Бас "+values[0]+", середина "+values[1]+", верх "+values[2]);
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event){
        if(!isEnabled())return false;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(event.getY()>middle*2)return false;
                drag=0;
                while(drag+1<count && event.getX()>(x[drag]+x[drag+1])/2)drag++;
                break;
            case MotionEvent.ACTION_MOVE:break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:drag=-1;invalidate();return true;
            default:return true;
        }
        if(drag<0)return false;
        int n=Math.round((middle-event.getY())/unit);
        change.step(drag,Math.max(-limit,Math.min(limit,n)));
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas canvas){
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(px(18));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeWidth(Math.max(1,px(1)));
        for(int tick:pro?DB_TICKS:TICKS){
            float line=middle-unit*tick*(pro?2:1);
            paint.setColor(tick==0?0x38ffffff:0x12ffffff);
            canvas.drawLine(px(64),line,getWidth()-px(30),line,paint);
            paint.setColor(DIM);
            canvas.drawText((tick>0?"+":"")+tick,px(34),line+px(6),paint);
        }
        for(int i=0;i<count;i++){
            paint.setColor(0x20ffffff);
            canvas.drawLine(x[i],px(24),x[i],middle*2,paint);
            if(known)y[i]=middle-levels[i]*unit;
            if(pro){
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(px(21));
                paint.setColor(i==drag?WHITE:DIM);
                canvas.drawText(ProEq.LABELS[i],x[i],getHeight()-px(64),paint);
                paint.setColor(i==drag?MINT:WHITE);
                paint.setTextSize(px(28));
                canvas.drawText(values[i],x[i],getHeight()-px(26),paint);
                continue;
            }
            float baseline=getHeight()-px(42);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(px(21));
            float nameWidth=paint.measureText(NAMES[i]);
            paint.setTextSize(px(32));
            float left=x[i]-(nameWidth+px(18)+paint.measureText(values[i]))/2;
            paint.setColor(WHITE);
            canvas.drawText(values[i],left+nameWidth+px(18),baseline,paint);
            paint.setTextSize(px(21));
            paint.setColor(DIM);
            canvas.drawText(NAMES[i],left,baseline-px(4),paint);
        }
        if(pro){
            paint.setTextSize(px(17));
            paint.setColor(DIM);
            canvas.drawText("Гц",px(34),getHeight()-px(64),paint);
            canvas.drawText("дБ",px(34),getHeight()-px(26),paint);
        }
        if(!known)return;
        path.rewind();
        path.moveTo(0,y[0]);
        path.lineTo(x[0],y[0]);
        for(int i=1;i<count;i++){
            float mid=(x[i-1]+x[i])/2;
            path.cubicTo(mid,y[i-1],mid,y[i],x[i],y[i]);
        }
        path.lineTo(getWidth(),y[count-1]);
        paint.setColor(Color.WHITE);
        paint.setShader(tint);
        paint.setStrokeWidth(px(5));
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(path,paint);
        path.lineTo(getWidth(),middle*2);
        path.lineTo(0,middle*2);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shade);
        canvas.drawPath(path,paint);
        paint.setShader(null);
        for(int i=0;i<count;i++){
            paint.setColor(COLORS[Math.round(2f*i/(count-1))]);
            paint.setAlpha(i==drag?95:52);
            canvas.drawCircle(x[i],y[i],px(i==drag?34:29),paint);
            paint.setColor(COLORS[Math.round(2f*i/(count-1))]);
            canvas.drawCircle(x[i],y[i],px(18),paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(x[i],y[i],px(13),paint);
        }
    }
}
