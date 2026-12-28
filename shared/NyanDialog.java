package dev.univ.nyanui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import dev.univ.nyanplay.Glass;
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
    private static final int WHITE=NyanHome.WHITE, ACCENT=NyanHome.AMBER, MUTED=NyanHome.DIM;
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
        this(a,title,message,null);
    }

    // A list scrolls on its own. Leave the header and actions fixed around it.
    public NyanDialog(Activity a,String title,String message,LinearLayout list) {
        super(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        host=a;
        int w=a.getResources().getDisplayMetrics().widthPixels;
        int h=a.getResources().getDisplayMetrics().heightPixels;
        scale=Math.min(1f,(w-48f)/880f);
        Window window=getWindow();
        window.requestFeature(Window.FEATURE_NO_TITLE);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setDimAmount(.58f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        panel=new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(px(42),px(list==null?35:18),px(42),px(list==null?38:20));
        panel.setBackground(new Glass(scale,Glass.Style.DIALOG));
        LinearLayout row=new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView mark=new ImageView(a);
        mark.setImageDrawable(a.getApplicationInfo().loadIcon(a.getPackageManager()));
        row.addView(mark,px(56),px(56));
        TextView brand=text("Purragan",25,ACCENT,true);
        brand.setPadding(px(17),0,0,0);
        row.addView(brand,new LinearLayout.LayoutParams(0,-2,1));
        TextView close=text("×",42,MUTED,false);
        close.setGravity(Gravity.CENTER);
        close.setContentDescription("Закрыть");
        close.setBackground(Glass.buttonBackground(scale,false));
        close.setOnClickListener(v->cancel());
        row.addView(close,px(64),px(64));
        panel.addView(row);
        TextView heading=text(title,40,WHITE,true);
        heading.setPadding(0,px(list==null?24:8),0,px(list==null?13:0));
        panel.addView(heading);
        if (!message.isEmpty()) {
            TextView detail=text(message,26,MUTED,false);
            detail.setLineSpacing(px(5),1);
            panel.addView(detail);
        }
        if(list!=null)panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        actions=new LinearLayout(a);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setVisibility(View.GONE);
        actions.setPadding(0,px(list==null?35:12),0,0);
        panel.addView(actions);
        if(list!=null){
            setContentView(panel);
        }else{
            ScrollView scroll=new ScrollView(a);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            scroll.addView(panel);
            setContentView(scroll);
        }
        setCanceledOnTouchOutside(false);
        setOnShowListener(d->{
            window.setLayout(px(880),list==null?WindowManager.LayoutParams.WRAP_CONTENT:Math.min(px(684),h-px(32)));
            panel.setAlpha(0f);
            panel.setTranslationY(px(12));
            panel.animate().translationY(0).alpha(1).setDuration(175).start();
        });
    }
    public void field(EditText input) {
        input.setTextColor(WHITE);
        input.setHintTextColor(MUTED);
        input.setHighlightColor(0x66ff9b4c);
        input.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(26));
        input.setPadding(px(23),0,px(23),0);
        GradientDrawable box=shape(0xff1c1c1f,19);
        input.setBackground(box);
        box.setStroke(px(2),input.hasFocus()?ACCENT:0x27f6e5db);
        input.setOnFocusChangeListener((v,active)->box.setStroke(px(2),active?ACCENT:0x27f6e5db));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(76));
        lp.topMargin=px(16);
        panel.addView(input,panel.indexOfChild(actions),lp);
    }
    public void waiting() {
        ProgressBar progress=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,px(12));
        lp.topMargin=px(25);
        panel.addView(progress,panel.indexOfChild(actions),lp);
    }
    public void action(String label, boolean primary, Runnable task) {
        actions.setVisibility(View.VISIBLE);
        TextView button=text(label,25,primary?ACCENT:WHITE,true);
        button.setGravity(Gravity.CENTER);
        button.setFocusable(true);
        button.setBackground(Glass.buttonBackground(scale,primary));
        button.setOnClickListener(v->task.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,px(84),1);
        if(actions.getChildCount()>0) lp.setMarginStart(px(14));
        actions.addView(button,lp);
    }
}
