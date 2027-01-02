package dev.univ.nyanplay;

import android.graphics.*;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction;
import android.view.accessibility.AccessibilityNodeInfo.RangeInfo;
import android.os.Bundle;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.*;

final class EqCurve extends View {
    interface Change { void step(int band,int level); }
    private final Change change;
    private static final ProEq.Band[] BANDS=ProEq.Band.values();
    private static final String GUIDE="Коснись названия для подсказки или потяни точку вверх и вниз";
    private static final String[] NAMES={"Бас","Середина","Верх"};
    private static final int[] TICKS={7,4,0,-4,-7};
    private static final int[] DB_TICKS={12,6,0,-6,-12};
    private final String[] tickLabels;
    private final boolean pro;
    private final int count,limit;
    private final float[] x,y;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final NyanHome screen;
    private final int[] levels;
    private final String[] values;
    private Shader shade,lineLight,waveFill,waveEdge;
    private final Shader pearl;
    private final DashPathEffect dashes,gridDashes;
    private final float[] waveX,waveY;
    private final Path forecast=new Path(),axes=new Path();
    private final float scale;
    private final SpectrumPlot plot=new SpectrumPlot();
    private float middle,unit;
    private int drag=-1,selected=-1;
    private float captionSize;
    private float offset;
    private int start;
    private int changed=-1,previous;
    private boolean deferred,replacing,boosted;
    Runnable onCompare;
    boolean comparing(){return drag>=0 && levels[drag]!=start && !deferred;}
    void context(boolean delayed,boolean replace,boolean highBoost){
        if(deferred==delayed && replacing==replace && boosted==highBoost)return;
        deferred=delayed;
        replacing=replace;
        boosted=highBoost;
        redraw();
        if(pro)setContentDescription(known && isAccessibilityFocused()?bandLabel():caption);
    }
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
        int[] ticks=pro?DB_TICKS:TICKS;
        tickLabels=new String[ticks.length];
        for(int i=0;i<ticks.length;i++)tickLabels[i]=(ticks[i]>0?"+":"")+ticks[i];
        waveX=new float[count+2];
        waveY=new float[count+2];
        scale=px(100)/100f;
        dashes=new DashPathEffect(new float[]{3*scale,6*scale},0);
        gridDashes=new DashPathEffect(new float[]{1.5f*scale,4*scale},0);
        pearl=new LinearGradient(-px(4),-px(12),px(4),px(12),
                new int[]{Color.WHITE,0xfffffaf6,0xfff2d8c6,0xfffffaff},
                new float[]{0,.48f,.93f,1},Shader.TileMode.CLAMP);
        paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
    }

    // Reading the factory EQ can clear drag focus twice. Keep the spoken band stable.
    private int accessibleBand;
    private String caption=GUIDE;
    private float hintSize;
    private static final String BOOST_WARNING="Сильный подъём. На пиках возможны искажения.";
    private String bandLabel(){
        if(!pro)return NAMES[accessibleBand]+", "+values[accessibleBand];
        ProEq.Band band=BANDS[accessibleBand];
        String label=band.name+", "+band.frequency+", "+values[accessibleBand]+" дБ";
        if(replacing)label+=". Изменение заменит профиль «Свой».";
        else if(deferred)label+=". Изменение вступит в силу после Super Race.";
        if(boosted)label+=" "+BOOST_WARNING;
        return label;
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo node){
        super.onInitializeAccessibilityNodeInfo(node);
        if(!known || !isEnabled() || drag>=0)return;
        int n=levels[accessibleBand];
        float step=pro?.5f:1;
        node.setClassName(android.widget.SeekBar.class.getName());
        node.setContentDescription(bandLabel());
        node.setRangeInfo(RangeInfo.obtain(pro?RangeInfo.RANGE_TYPE_FLOAT:RangeInfo.RANGE_TYPE_INT,
                -limit*step,limit*step,n*step));
        node.setClickable(true);
        node.addAction(new AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,"Следующая полоса"));
        if(n<limit)node.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD);
        if(n>-limit)node.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD);
        node.addAction(AccessibilityAction.ACTION_SET_PROGRESS);
    }

    @Override public boolean performAccessibilityAction(int action,Bundle args){
        if(action!=AccessibilityNodeInfo.ACTION_CLICK && action!=AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                && action!=AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                && action!=AccessibilityAction.ACTION_SET_PROGRESS.getId())
            return super.performAccessibilityAction(action,args);
        if(!known || !isEnabled() || drag>=0)return false;
        if(action==AccessibilityNodeInfo.ACTION_CLICK){
            accessibleBand=(accessibleBand+1)%count;
            if(pro){
                selected=accessibleBand;
                redraw();
            }
            String label=bandLabel();
            setContentDescription(label);
            if(!isAccessibilityFocused())announceForAccessibility(label);
            return true;
        }
        int current=levels[accessibleBand],next;
        if(action==AccessibilityAction.ACTION_SET_PROGRESS.getId()){
            if(args==null)return false;
            float value=args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,Float.NaN);
            if(!Float.isFinite(value))return false;
            next=Math.round(pro?2*value:value);
        }else next=current+(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD?1:-1);
        if(next==current || next < -limit || next>limit)return false;
        change.step(accessibleBand,next);
        return true;
    }

    private int px(int n){return screen.px(n);}
    boolean hasSpectrum(){return plot.signal;}
    int plotBottom(){return (int)(middle*2);}
    void spectrum(SpectrumTap.Frame frame){
        if(!pro || !known)return;
        boolean joined=plot.signal && plot.joined;
        if(!plot.accept(frame))return;
        if(joined!=(plot.signal && plot.joined))redraw();
        else invalidate();
    }
    void clearSpectrum(){
        if(plot.clear())redraw();
    }

    // Monotone cubic interpolation through the measured samples. A local peak
    // or a shared bass reading gets a horizontal tangent, never an overshoot.
    private void envelope(Path target,boolean preview){
        float bottom=middle*2-px(4),range=bottom-px(12);
        waveY[0]=waveY[count+1]=bottom;
        for(int i=0;i<count;i++){
            int band=i==0 && plot.joined?1:i;
            waveY[i+1]=bottom-range*(preview?plot.preview(band):plot.marker(band));
        }
        target.rewind();
        target.moveTo(waveX[0],bottom);
        float slope=0;
        for(int i=1;i<waveX.length;i++){
            float span=waveX[i]-waveX[i-1];
            float next=0;
            if(i+1<waveX.length){
                float a=(waveY[i]-waveY[i-1])/span;
                float b=(waveY[i+1]-waveY[i])/(waveX[i+1]-waveX[i]);
                if(a*b>0)next=2*a*b/(a+b);
            }
            float step=span/3;
            target.cubicTo(waveX[i-1]+step,waveY[i-1]+slope*step,
                    waveX[i]-step,waveY[i]-next*step,waveX[i],waveY[i]);
            slope=next;
        }
    }

    private void drawSpectrum(Canvas canvas){
        if(!plot.signal)return;
        plot.prepare(levels,comparing()?drag:-1);
        envelope(forecast,true);
        envelope(path,false);
        // FILL implicitly closes the baseline. Both strokes remain open.
        paint.setColor(Color.WHITE);
        paint.setShader(waveFill);
        canvas.drawPath(forecast,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setShader(waveEdge);
        paint.setStrokeWidth(1.55f*scale);
        canvas.drawPath(forecast,paint);
        paint.setShader(null);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setPathEffect(dashes);
        paint.setStrokeWidth(1.75f*scale);
        paint.setColor(0x9cffeddc);
        if(plot.processed())canvas.drawPath(path,paint);
        paint.setPathEffect(null);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStyle(Paint.Style.FILL);
    }

    // The old handle stays in place until the gesture is committed or cancelled.
    private void drawDelta(Canvas canvas){
        if(drag<0 || levels[drag]==start)return;
        float from=middle-start*unit,to=y[drag];
        paint.setColor(0xc4ffeddc);
        paint.setStrokeWidth(px(3));
        canvas.drawLine(x[drag],from,x[drag],to,paint);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawCircle(x[drag],from,px(11),paint);
        canvas.drawLine(x[drag]+px(26),from,x[drag]+px(37),from,paint);
        paint.setStyle(Paint.Style.FILL);
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        hintSize=0;
        middle=(h-px(pro?66:48))/2f;
        if(w<=px(94) || middle<=0){unit=0;return;}
        unit=Math.max(1,(middle-px(33))/limit);
        axes.rewind();
        for(int i=0;i<count;i++){
            x[i]=pro?px(64)+(w-px(94))*(i+.5f)/count:w*(.18f+.32f*i);
            axes.moveTo(x[i],px(24));
            axes.lineTo(x[i],middle*2);
        }
        if(pro){
            paint.setTextSize(px(21));
            float widest=0;
            for(ProEq.Band band:BANDS)widest=Math.max(widest,paint.measureText(band.name));
            captionSize=px(21)*Math.max(0,Math.min(1,(x[1]-x[0]-px(6))/widest));
            waveX[0]=px(64);
            System.arraycopy(x,0,waveX,1,count);
            waveX[count+1]=w;
            float bottom=middle*2-px(4);
            waveFill=new LinearGradient(0,px(30),0,bottom,
                    new int[]{0x85ff8a2c,0x57ff7021,0x26fe4e16,0x03d44623},
                    new float[]{0,.34f,.72f,1},Shader.TileMode.CLAMP);
            waveEdge=new LinearGradient(0,px(35),0,bottom,
                    new int[]{0xa5ffbd79,0x8afe8630,0x71f77132,0x04f67a3a},
                    new float[]{0,.46f,.85f,1},Shader.TileMode.CLAMP);
        }
        lineLight=new LinearGradient(px(64),0,w,0,
                new int[]{0x0aff9957,0xffffb56f,0xffffcc90,0xffffb568,0x0affa15c},
                new float[]{0,.04f,.51f,.96f,1},Shader.TileMode.CLAMP);
        shade=new LinearGradient(0,0,0,middle*2,0x17ff6c20,0x00ff6c20,Shader.TileMode.CLAMP);
    }

    void levels(int[] steps,boolean ready){
        selected=changed=-1;
        known=steps!=null;
        if(known)System.arraycopy(steps,0,levels,0,count);
        if(!ready && drag>=0)endDrag();
        setEnabled(ready);
        setAlpha(ready?1:.5f);
        for(int i=0;i<count;i++)values[i]=!known?"—":pro?ProEq.db(steps[i]*.5f):(steps[i]>0?"+":"")+steps[i];
        if(!ready)clearSpectrum();
        redraw();
        if(known && ready && isAccessibilityFocused())setContentDescription(bandLabel());
        else if(pro)setContentDescription("Эквалайзер Bluetooth. "+caption);
        else setContentDescription("Бас "+values[0]+", середина "+values[1]+", верх "+values[2]);
    }

    // The text changes on edits and source transitions, not every FFT sample.
    private void redraw(){
        if(pro){
            String next=description();
            if(!next.equals(caption)){
                caption=next;
                hintSize=0;
            }
        }
        invalidate();
    }

    private String description(){
        if(selected<0)return boosted?BOOST_WARNING:GUIDE;
        ProEq.Band band=BANDS[selected];
        boolean shared=plot.signal && plot.joined && selected<=1;
        String bandName=band.name+"   ·   "+band.frequency+"     ";
        if(selected==drag || selected==changed){
            int old=selected==drag?start:previous;
            String end=selected==drag && replacing?"Отпустишь — заменишь «Свой»":
                    selected!=drag && boosted?BOOST_WARNING:deferred?"После Super Race":shared?"Общий замер для двух низких полос":
                    selected==drag?"Отпусти, чтобы сохранить":"";
            return bandName+ProEq.db(old*.5f)+" → "+values[selected]+" дБ     "+end;
        }
        return bandName+values[selected]+" дБ     "+band.hint+(shared?"     ·   Общий замер":"");
    }

    private void focusBand(int index){
        selected=index;
        redraw();
        setContentDescription(caption);
    }

    @Override public boolean onTouchEvent(MotionEvent event){
        if(!isEnabled())return false;
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(!known || unit<=0)return false;
                if(changed>=0){changed=-1;redraw();}
                // A caption gives a persistent hint without grabbing vertical scroll.
                if(pro && event.getY()>=middle*2 && event.getY()<getHeight()-px(18)){
                    for(int i=0;i<count;i++){
                        if(Math.abs(event.getX()-x[i])<=(x[1]-x[0])/2){
                            focusBand(i);
                            return true;
                        }
                    }
                    return false;
                }
                // Only grab a handle. Empty graph space scrolls the whole page.
                for(int i=0;i<count;i++){
                    if(Math.abs(event.getX()-x[i])>px(34))continue;
                    float dy=event.getY()-(middle-levels[i]*unit);
                    if(Math.abs(dy)>px(34))return false;
                    drag=i;
                    start=levels[i];
                    if(pro)focusBand(i);
                    offset=dy;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    invalidate();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                if(drag>=0)preview(start);
                endDrag();
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                if(drag<0)return true;
                int n=Math.round((middle-event.getY()+offset)/unit);
                int band=drag;
                preview(Math.max(-limit,Math.min(limit,n)));
                if(event.getActionMasked()==MotionEvent.ACTION_UP){
                    endDrag();
                    if(levels[band]!=start){
                        change.step(band,levels[band]);
                        if(pro){
                            // The controller reloaded the curve. Restore focus only for this gesture.
                            changed=band;
                            previous=start;
                            focusBand(band);
                        }
                    }
                }
                return true;
            default:return true;
        }
    }

    private void preview(int n){
        if(levels[drag]==n)return;
        boolean was=comparing();
        levels[drag]=n;
        if(was!=comparing() && onCompare!=null)onCompare.run();
        values[drag]=pro?ProEq.db(n*.5f):(n>0?"+":"")+n;
        redraw();
    }

    private void endDrag(){
        boolean was=comparing();
        drag=-1;
        if(was && onCompare!=null)onCompare.run();
        redraw();
        if(pro && selected>=0)setContentDescription(caption);
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
    }

    @Override protected void onDraw(Canvas canvas){
        if(unit<=0)return;
        paint.setStyle(Paint.Style.FILL);
        if(pro && known)drawSpectrum(canvas);
        paint.setTextSize(px(18));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeWidth(Math.max(1,px(1)));
        int[] ticks=pro?DB_TICKS:TICKS;
        for(int j=0;j<ticks.length;j++){
            int tick=ticks[j];
            float line=middle-unit*tick*(pro?2:1);
            paint.setColor(tick==0?0x22ffffff:0x0dffffff);
            canvas.drawLine(px(64),line,getWidth()-px(30),line,paint);
            paint.setColor(Glass.SECONDARY);
            canvas.drawText(tickLabels[j],px(34),line+px(6),paint);
        }
        paint.setColor(0x18ffffff);
        paint.setStyle(Paint.Style.STROKE);
        paint.setPathEffect(gridDashes);
        canvas.drawPath(axes,paint);
        paint.setPathEffect(null);
        paint.setStyle(Paint.Style.FILL);
        if(selected>=0){
            paint.setColor(0x80ffb078);
            canvas.drawLine(x[selected],px(24),x[selected],middle*2,paint);
        }
        for(int i=0;i<count;i++){
            if(known)y[i]=middle-levels[i]*unit;
            if(pro){
                paint.setTextAlign(Paint.Align.CENTER);
                paint.setTextSize(captionSize);
                paint.setColor(i==selected?Glass.ACCENT:WHITE);
                canvas.drawText(BANDS[i].name,x[i],getHeight()-px(43),paint);
                continue;
            }
            float baseline=getHeight()-px(16);
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(px(21));
            float nameWidth=paint.measureText(NAMES[i]);
            paint.setTextSize(px(32));
            float left=x[i]-(nameWidth+px(18)+paint.measureText(values[i]))/2;
            paint.setColor(WHITE);
            canvas.drawText(values[i],left+nameWidth+px(18),baseline,paint);
            paint.setTextSize(px(21));
            paint.setColor(Glass.SECONDARY);
            canvas.drawText(NAMES[i],left,baseline-px(4),paint);
        }
        if(pro){
            if(hintSize==0){
                hintSize=px(19);
                paint.setTextSize(hintSize);
                float available=getWidth()-px(40);
                float width=paint.measureText(caption);
                if(width>available)hintSize*=available/width;
            }
            paint.setTextSize(hintSize);
            paint.setColor(selected>=0?Glass.ACCENT:Glass.SECONDARY);
            canvas.drawText(caption,getWidth()/2f,getHeight()-px(11),paint);
        }
        if(!known)return;
        path.rewind();
        path.moveTo(px(64),y[0]);
        path.lineTo(x[0],y[0]);
        for(int i=1;i<count;i++){
            float mid=(x[i-1]+x[i])/2;
            path.cubicTo(mid,y[i-1],mid,y[i],x[i],y[i]);
        }
        path.lineTo(getWidth(),y[count-1]);
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(0x0dff681a);
        paint.setStrokeWidth(px(18));
        canvas.drawPath(path,paint);
        paint.setColor(0x19ff681a);
        paint.setStrokeWidth(px(10));
        canvas.drawPath(path,paint);
        paint.setColor(Color.WHITE);
        paint.setShader(lineLight);
        paint.setStrokeWidth(3.2f*scale);
        canvas.drawPath(path,paint);
        path.lineTo(getWidth(),middle*2);
        path.lineTo(px(64),middle*2);
        path.close();
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(shade);
        paint.setAlpha(plot.signal?96:255);
        canvas.drawPath(path,paint);
        paint.setShader(null);
        drawDelta(canvas);
        for(int i=0;i<count;i++)drawHandle(canvas,i);
    }

    private void drawHandle(Canvas canvas,int index){
        boolean held=index==drag;
        float radius=px(held?17:12);
        float cx=x[index],cy=y[index];
        int mark=canvas.save();
        canvas.translate(cx,cy);
        // The touch radius remains 34 in both modes.
        if(held){
            paint.setColor(0x48ff8b38);
            canvas.drawCircle(0,0,px(28),paint);
        }
        paint.setColor(0x86241005);
        canvas.drawCircle(0,px(2),radius+px(1),paint);
        paint.setColor(held?Glass.ACCENT:Color.WHITE);
        if(!held)paint.setShader(pearl);
        canvas.drawCircle(0,0,radius,paint);
        paint.setShader(null);
        canvas.restoreToCount(mark);
    }
}
