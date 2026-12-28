package dev.univ.nyanplay;

import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.widget.Switch;
import android.widget.TextView;
import dev.univ.nyanui.NyanHome;
import static dev.univ.nyanui.NyanHome.WHITE;

/** Matte surfaces use a diffuse tint without sampling or copying the window behind them. */
public final class Glass extends Drawable {
    static final int ACCENT=NyanHome.AMBER, SECONDARY=NyanHome.DIM;
    static final int DIVIDER=0x1afbf1ea, RIPPLE=0x21ff9b4c;
    public enum Style {
        RAIL(27,0xf638383c,0xf12d2d31,0xf127272b),
        CURRENT(20,0xf4565352,0xf04b494a,0xf046464a),
        TRACK(36,0xff17171a,0xff17171a,0xff19191c),
        LENS(32,0xf95a5858,0xf9505054,0xf94a4a4e),
        BUTTON(32,0xee434347,0xee3d3d41,0xee3a3a3e),
        ACTION(32,0xf049484a,0xf0434245,0xf0404043),
        PLOT(20,0xff1c1c1f,0xff19191c,0xff17171a),
        HEADER(27,0xf63c3b3e,0xf2323236,0xf22e2e32),
        PANEL(27,0xff2b2b2e,0xff252528,0xff222225),
        MENU(32,0xff323235,0xff29292d,0xff252528),
        RACE(32,0xff393233,0xff2f2c2e,0xff272629),
        DIALOG(38,0xff37373b,0xff303034,0xff2a2a2e),
        TAB(12,0,0,0),
        CLEAR(12,0,0,0);

        final int radius;
        final int[] fill;
        Style(int radius,int top,int center,int bottom){
            this.radius=radius;
            fill=new int[]{top,center,bottom};
        }
    }

    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    private final RectF area=new RectF();
    private final Style style;
    private final float edge,round,markHeight;
    private float halfMark;
    private final float scale;
    private Shader face,rim;
    private int opacity=255;
    private boolean focused;
    private static final int[] SOFT_EDGE={0x27ffffff,0x0cffffff};
    private static final int[] AMBER_EDGE={0x8affb078,0x61ffb078};

    public Glass(NyanHome screen,Style style){
        this(screen.px(100)/100f,style);
    }

    public Glass(float scale,Style style){
        this.style=style;
        this.scale=scale;
        edge=Math.max(1,scale);
        markHeight=Math.round(3*scale);
        round=Math.round(style.radius*scale);
    }

    private boolean isButton(){
        return style==Style.ACTION || style==Style.BUTTON || style==Style.LENS;
    }

    @Override protected void onBoundsChange(Rect b){
        area.set(b);
        area.inset(edge*.5f,edge*.5f);
        if(area.isEmpty() || style==Style.CLEAR)return;
        if(style==Style.TAB){
            halfMark=Math.min(88*scale,(b.right-b.left)*.39f);
            return;
        }
        face=new LinearGradient(b.left,b.top,b.right,b.bottom,style.fill,null,Shader.TileMode.CLAMP);
        if(style!=Style.TRACK && style!=Style.PLOT && style!=Style.PANEL){
            boolean accent=style==Style.ACTION || style==Style.LENS;
            rim=new LinearGradient(b.left,b.top,b.left,b.bottom,
                    accent?AMBER_EDGE:SOFT_EDGE,null,Shader.TileMode.CLAMP);
        }
    }

    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] states){
        boolean focus=false;
        for(int state:states)if(state==android.R.attr.state_focused)focus=true;
        if(focus==focused)return false;
        focused=focus;
        invalidateSelf();
        return true;
    }

    @Override public void draw(Canvas canvas){
        if(area.isEmpty())return;
        if(style==Style.TAB){
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(null);
            paint.setColor(0xffff974d);
            paint.setAlpha(opacity);
            float x=area.centerX(),y=area.bottom;
            canvas.drawRoundRect(x-halfMark,y-markHeight,x+halfMark,y,markHeight,markHeight,paint);
        }else if(face!=null){
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(face);
            paint.setAlpha(opacity);
            canvas.drawRoundRect(area,round,round,paint);
        }
        if(focused || rim!=null){
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(focused?edge*2.5f:edge);
            paint.setShader(focused?null:rim);
            paint.setColor(Color.WHITE);
            paint.setAlpha(opacity);
            canvas.drawRoundRect(area,round,round,paint);
        }
    }
    @Override public void getOutline(Outline outline){outline.setRoundRect(getBounds(),round);}
    @Override public void setAlpha(int alpha){opacity=alpha;invalidateSelf();}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}

    static Drawable tap(NyanHome screen,Style style){
        return new Glass(screen,style).ripple();
    }

    public static Drawable buttonBackground(float scale,boolean primary){
        return new Glass(scale,primary?Style.ACTION:Style.BUTTON).ripple();
    }

    private Drawable ripple(){
        GradientDrawable mask=new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(round);
        int flash=isButton()?0x1cfff3e7:RIPPLE;
        return new RippleDrawable(ColorStateList.valueOf(flash),this,mask);
    }

    public static TextView button(NyanHome screen,String title,boolean primary,Runnable click){
        return screen.button(title,primary,click);
    }

    static void select(NyanHome screen,TextView view,boolean selected){
        select(screen,view,selected,Style.LENS);
    }

    static void profile(NyanHome screen,TextView view,boolean selected){
        select(screen,view,selected,Style.TAB);
    }

    private static void select(NyanHome screen,TextView view,boolean selected,Style active){
        if(view.isSelected()==selected && view.getBackground()!=null)return;
        boolean animate=selected && active==Style.LENS && view.getBackground()!=null && view.isShown()
                && view.hasWindowFocus() && ValueAnimator.areAnimatorsEnabled();
        view.setSelected(selected);
        view.setTextColor(selected?WHITE:0xffd2cfcf);
        if(active==Style.TAB)view.setTypeface(selected?
                Typeface.create("sans-serif-medium",Typeface.NORMAL):Typeface.DEFAULT);
        view.setBackground(tap(screen,selected?active:Style.CLEAR));
        if(animate){
            view.setScaleX(.985f);
            view.setScaleY(.955f);
            view.animate().scaleX(1).scaleY(1).setDuration(130).start();
        }
    }

    static void toggle(NyanHome screen,Switch control){
        int h=screen.px(42),w=screen.px(76);
        control.setSwitchMinWidth(w);
        control.setShowText(false);
        control.setSplitTrack(false);
        StateListDrawable rail=new StateListDrawable();
        rail.addState(new int[]{android.R.attr.state_checked},track(w,h,0xffff973d,0xffed571d));
        rail.addState(new int[]{},track(w,h,0xff525154,0xff444346));
        control.setTrackTintList(null);
        control.setTrackDrawable(rail);
        GradientDrawable knob=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.WHITE,0xffffede2});
        knob.setSize(screen.px(36),screen.px(36));
        knob.setShape(GradientDrawable.OVAL);
        control.setThumbTintList(null);
        control.setThumbDrawable(new android.graphics.drawable.InsetDrawable(knob,screen.px(3)));
    }

    private static GradientDrawable track(int w,int h,int top,int bottom){
        GradientDrawable track=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{top,bottom});
        track.setSize(w,h);
        track.setCornerRadius(h*.5f);
        track.setStroke(Math.max(1,h/42),0x38ffffff);
        return track;
    }
}
