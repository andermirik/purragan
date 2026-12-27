package dev.univ.nyanui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;

public final class NyanDialog extends Dialog {
    private final Activity host;
    private final float scale;
    private final LinearLayout panel, actions;
    private static final int WHITE=0xfff5faff, MINT=0xff68ebd8, MUTED=0xffc1cfdf;
    private int px(int v) { return Math.round(v*scale); }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(px(radius));
        return g;
    }
    private TextView text(String value, int size, int color, boolean medium) {
        TextView t=new TextView(host);
        t.setText(value);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(size));
        t.setTextColor(color);
        t.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }
    public NyanDialog(Activity a,String title,String message) {
        super(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        host=a;
        int w=a.getResources().getDisplayMetrics().widthPixels;
        scale=Math.min(1f,(w-48f)/880f);
        Window window=getWindow();
        window.requestFeature(Window.FEATURE_NO_TITLE);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.58f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ScrollView scroll=new ScrollView(a);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(42),px(35),px(42),px(38));
        GradientDrawable glass=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xfc203847,0xfa132133,0xfc101929});
        glass.setCornerRadius(px(38));
        glass.setStroke(px(1),0x526fa4bc);
        panel.setBackground(glass);
        LinearLayout row=new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark=new ImageView(a);
        mark.setImageDrawable(a.getApplicationInfo().loadIcon(a.getPackageManager()));
        row.addView(mark,px(56),px(56));
        TextView brand=text("Purragan",25,MINT,true);
        brand.setPadding(px(17),0,0,0);
        row.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=text("×",42,MUTED,false);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Закрыть");
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),shape(0x14ffffff,32),null));
        close.setOnClickListener(v->cancel());
        row.addView(close,px(64),px(64));
        panel.addView(row);
        TextView heading=text(title,40,WHITE,true);
        heading.setPadding(0,px(24),0,px(13));
        panel.addView(heading);
        if (!message.isEmpty()) {
            TextView detail=text(message,26,MUTED,false);
            detail.setLineSpacing(px(5),1);
            panel.addView(detail);
        }
        actions=new LinearLayout(a);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setVisibility(View.GONE);
        actions.setPadding(0,px(35),0,0);
        panel.addView(actions);
        scroll.addView(panel);
        setContentView(scroll);
        setCanceledOnTouchOutside(false);
        setOnShowListener(d->{
            window.setLayout(px(880),WindowManager.LayoutParams.WRAP_CONTENT);
            panel.setAlpha(0f);
            panel.setTranslationY(px(12));
            panel.animate().translationY(0).alpha(1).setDuration(175).start();
        });
    }
    public void field(EditText input) {
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(26));
        input.setPadding(px(23),0,px(23),0);
        GradientDrawable box=shape(0x6006101e,19);
        input.setBackground(box);
        input.setOnFocusChangeListener((v,active)->box.setStroke(px(2),active?MINT:0x275480a1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(76));
        lp.topMargin=px(16);
        panel.addView(input,panel.indexOfChild(actions),lp);
    }
    public void waiting() {
        ProgressBar progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(MINT));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(12));
        lp.topMargin=px(25);
        panel.addView(progress,panel.indexOfChild(actions),lp);
    }
    public void action(String label, boolean primary, Runnable task) {
        actions.setVisibility(View.VISIBLE);
        TextView button=text(label,25,primary?0xff042828:WHITE,true);
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x44ffffff),
                shape(primary?MINT:0x19ffffff,23),null));
        button.setOnClickListener(v->task.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,px(84),1);
        if(actions.getChildCount()>0) lp.setMarginStart(px(14));
        actions.addView(button,lp);
    }
}
