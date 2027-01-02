package dev.univ.nyanplay;

import android.content.res.ColorStateList;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import dev.univ.nyanui.NyanHome;
import java.util.function.IntConsumer;
import static dev.univ.nyanui.NyanHome.*;

final class GainSlider extends LinearLayout {
    private final int min;
    private final TextView minus,plus,value;
    private final SeekBar bar;
    private boolean dragging,cancelled;
    private int before;
    GainSlider(NyanHome screen,String title,int min,int max,IntConsumer change){
        super(screen.getContext());
        this.min=min;
        setGravity(Gravity.CENTER_VERTICAL);
        TextView name=screen.label(title,23,WHITE);
        name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        addView(name,screen.px(124),-1);
        bar=new SeekBar(getContext());
        bar.setMax(max-min);
        bar.setContentDescription(title);
        bar.setProgressTintList(ColorStateList.valueOf(Glass.ACCENT));
        bar.setThumbTintList(ColorStateList.valueOf(Glass.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0x55c4bdba));
        IntConsumer commit=n->{
            show(n,true);
            change.accept(n);
        };
        minus=Glass.button(screen,"−",false,()->commit.accept(min+bar.getProgress()-1));
        plus=Glass.button(screen,"+",false,()->commit.accept(min+bar.getProgress()+1));
        for(TextView step:new TextView[]{minus,plus}){
            step.setPadding(0,0,0,0);
            step.setContentDescription(title+(step==minus?" меньше":" больше"));
        }
        int side=screen.px(60);
        addView(minus,side,side);
        addView(bar,new LayoutParams(0,-1,1));
        addView(plus,side,side);
        value=screen.label("",29,Glass.ACCENT);
        addView(value,screen.px(82),-1);
        bar.setOnTouchListener((v,event)->{
            cancelled=event.getActionMasked()==android.view.MotionEvent.ACTION_CANCEL;
            return false;
        });
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){before=min+bar.getProgress();dragging=true;}
            public void onStopTrackingTouch(SeekBar bar){
                dragging=false;
                if(cancelled)show(before,true);
                else change.accept(min+bar.getProgress());
            }
            public void onProgressChanged(SeekBar bar,int progress,boolean user){
                if(!user)return;
                if(dragging)show(min+progress,true);
                else commit.accept(min+progress);
            }
        });
    }

    boolean isDragging(){return dragging;}

    void show(int step,boolean enabled){
        boolean known=step>=min && step<=min+bar.getMax();
        bar.setProgress(known?step-min:0);
        bar.setEnabled(enabled);
        minus.setEnabled(enabled && known && step>min);
        plus.setEnabled(enabled && known && step<min+bar.getMax());
        minus.setAlpha(minus.isEnabled()?1f:.35f);
        plus.setAlpha(plus.isEnabled()?1f:.35f);
        value.setText(known?(min<0 && step>0?"+":"")+step:"—");
        bar.setAlpha(known?1f:.4f);
    }
}
