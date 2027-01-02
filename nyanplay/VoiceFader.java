package dev.univ.nyanplay;

import android.graphics.*;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import dev.univ.nyanui.NyanHome;
import java.util.function.IntConsumer;

/** Drag preview is local. One commit on release, none on cancellation. */
final class VoiceFader extends View {
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final NyanHome screen;
    private final int low,high;
    private final IntConsumer save;
    private final String label;
    private int level,start;
    private Shader grip;
    VoiceFader(NyanHome screen,String label,int low,int high,int level,IntConsumer save){
        super(screen.getContext());
        this.screen=screen;
        this.label=label;
        this.low=low;
        this.high=high;
        this.level=level;
        this.save=save;
        setFocusable(true);
        setContentDescription(label);
        setMinimumHeight(screen.px(330));
    }
    private int px(int n){return screen.px(n);}
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        grip=new LinearGradient(0,-px(32),0,px(32),new int[]{0xff696a70,0xff48494e,0xff2e2f34},null,Shader.TileMode.CLAMP);
    }
    @Override protected void onDraw(Canvas c){
        float x=getWidth()/2f, r=Math.min(x-px(32),px(63)), top=px(33),bottom=getHeight()-px(88);
        float y=bottom-(bottom-top)*(level-low)/(high-low);
        brush.setColor(0xff68696e);
        brush.setStrokeWidth(Math.max(1,px(2)));
        for(int i=0;i<=17;i++){
            float mark=top+(bottom-top)*i/17;
            c.drawLine(x-r-px(22),mark,x+r+px(22),mark,brush);
        }
        brush.setColor(0xff121315);
        c.drawRoundRect(x-r,0,x+r,bottom+top,top,top,brush);
        brush.setColor(0xffff9748);
        float width=r-px(5);
        c.drawRoundRect(x-width,y-px(24),x+width,bottom+px(28),px(26),px(26),brush);
        c.save();
        c.translate(x,y);
        brush.setShader(grip);
        c.drawRoundRect(-r-px(12),-px(32),r+px(12),px(32),px(18),px(18),brush);
        brush.setShader(null);
        brush.setColor(0xffffcb91);
        c.drawRoundRect(-r+px(10),-px(2),r-px(10),px(2),px(2),px(2),brush);
        c.restore();
        brush.setColor(NyanHome.WHITE);
        brush.setTextAlign(Paint.Align.CENTER);
        brush.setTextSize(px(23));
        if(brush.measureText(label)>getWidth()-px(6))
            brush.setTextSize(brush.getTextSize()*(getWidth()-px(6))/brush.measureText(label));
        c.drawText(label,x,getHeight()-px(12),brush);
    }
    private void commit(int n){
        level=Math.max(low,Math.min(high,n));
        invalidate();
        save.accept(level);
        sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_SELECTED);
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        if(!isEnabled())return false;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            start=level;
            getParent().requestDisallowInterceptTouchEvent(true);
            setPressed(true);
        }
        if(!isPressed())return false;
        if(action==MotionEvent.ACTION_CANCEL){
            level=start;
            setPressed(false);
        }else{
            float ratio=(getHeight()-px(88)-event.getY())/(getHeight()-px(121));
            level=low+Math.round((high-low)*Math.max(0,Math.min(1,ratio)));
            if(action==MotionEvent.ACTION_UP){
                setPressed(false);
                if(start!=level)commit(level);
            }
        }
        invalidate();
        return true;
    }
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName("android.widget.SeekBar");
        info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,low,high,level));
        if(isEnabled()){
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
            if(level>low)info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            if(level<high)info.addAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
        }
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args){
        if(!isEnabled())return false;
        if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)commit(level-1);
        else if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)commit(level+1);
        else if(args!=null && action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId())
            commit(Math.round(args.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE,level)));
        else return super.performAccessibilityAction(action,args);
        return true;
    }
}
