package dev.univ.nyanplay;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static dev.univ.nyanui.NyanHome.*;

abstract class EqPage {
    // Keep the action row and Sony controls in place when the factory presets appear.
    private static final int CURVE_HEIGHT=320, FACTORY_HEIGHT=52;
    final PlaySettings host;
    final dev.univ.nyanui.NyanHome screen;
    final LinearLayout body;

    EqPage(PlaySettings host,dev.univ.nyanui.NyanHome screen){
        this.host=host;
        this.screen=screen;
        body=new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackground(new Glass(screen,Glass.Style.PANEL));
        body.setPadding(px(25),0,px(25),px(7));
    }

    private int px(int n){return screen.px(n);}
    private TextView label(String name,int size,int color){
        TextView view=screen.label(name,size,color);
        view.setTypeface(android.graphics.Typeface.DEFAULT);
        return view;
    }

    TextView status,undo,reload,active;
    EqCurve curve;
    private TextView[] tabs;
    private LinearLayout key;
    private TextView input,forecast;

    private void divider(){
        View rule=new View(host);
        rule.setBackgroundColor(Glass.DIVIDER);
        body.addView(rule,-1,Math.max(1,px(1)));
    }

    private TextView sample(String icon){
        TextView item=label("",18,0xffd9d3cf);
        android.graphics.drawable.Drawable wave=host.getDrawable(
                host.getResources().getIdentifier(icon,"drawable",host.getPackageName()));
        wave.setBounds(0,0,px(34),px(22));
        item.setCompoundDrawables(wave,null,null,null);
        item.setCompoundDrawablePadding(px(9));
        key.addView(item,-2,-2);
        return item;
    }

    final void legend(boolean visible,boolean compare,boolean showProfile){
        active.setVisibility(visible && !showProfile?View.GONE:View.VISIBLE);
        status.setVisibility(visible?View.GONE:View.VISIBLE);
        key.setVisibility(visible?View.VISIBLE:View.GONE);
        if(!visible)return;
        input.setText(compare?"Было":"До обработки");
        forecast.setText(compare?"Станет":"Прогноз после обработки");
    }

    final void editor(boolean pro,String[] names,java.util.function.IntConsumer preset,
                      EqCurve.Change change,Runnable restore,Runnable read){
        tabs=new TextView[names.length];
        LinearLayout strip=new LinearLayout(host);
        for(int i=0;i<tabs.length;i++){
            int index=i;
            TextView tab=label(names[i],21,Glass.SECONDARY);
            tab.setMaxLines(1);
            tab.setAutoSizeTextTypeUniformWithConfiguration(px(17),px(21),1,android.util.TypedValue.COMPLEX_UNIT_PX);
            tab.setOnClickListener(v->preset.accept(index));
            tab.setFocusable(true);
            strip.addView(tab,new LinearLayout.LayoutParams(0,-1,pro && i==0?1.68f:1f));
            tabs[i]=tab;
        }
        body.addView(strip,-1,px(57));
        divider();
        curve=new EqCurve(screen,pro,change);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,px(CURVE_HEIGHT)-(pro?0:px(FACTORY_HEIGHT)));
        body.addView(curve,size);
        divider();

        LinearLayout footer=new LinearLayout(host);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=new LinearLayout(host);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        active=label("",21,WHITE);
        active.setTypeface(android.graphics.Typeface.create("sans-serif-medium",android.graphics.Typeface.NORMAL));
        active.setMaxLines(1);
        active.setAutoSizeTextTypeUniformWithConfiguration(px(17),px(21),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        status=label("",18,Glass.SECONDARY);
        active.setGravity(Gravity.START);
        status.setGravity(Gravity.START);
        info.addView(active,-1,-2);
        info.addView(status,-1,-2);
        if(pro){
            key=new LinearLayout(host);
            key.setGravity(Gravity.CENTER_VERTICAL);
            input=sample("eq_input");
            forecast=sample("eq_forecast");
            forecast.setPadding(px(26),0,0,0);
            info.addView(key,-1,-2);
        }
        footer.addView(info,new LinearLayout.LayoutParams(0,-1,1));
        undo=Glass.button(screen,"Отменить",false,restore);
        reload=Glass.button(screen,pro?"Повторить":"Обновить",false,read);
        undo.setContentDescription("Отменить последнюю настройку эквалайзера");
        for(TextView button:new TextView[]{reload,undo}){
            boolean spectrum=pro && button==reload;
            button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(19));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(px(spectrum?182:140),px(50));
            lp.leftMargin=px(9);
            button.setPadding(0,0,0,0);
            footer.addView(button,lp);
        }
        body.addView(footer,-1,px(67));
    }

    private TextView[] factory;
    final void factoryPresets(java.util.function.IntConsumer pick){
        LinearLayout row=new LinearLayout(host);
        factory=new TextView[SoundEq.MODES.length];
        TextView title=label("Заводские",19,Glass.SECONDARY);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.addView(title,px(120),-1);
        for(int i=0;i<factory.length;i++){
            int index=i;
            TextView item=factory[i]=label(SoundEq.MODES[i],19,WHITE);
            item.setFocusable(true);
            item.setOnClickListener(v->pick.accept(index));
            row.addView(item,new LinearLayout.LayoutParams(0,-1,1));
        }
        body.addView(row,1,new LinearLayout.LayoutParams(-1,px(FACTORY_HEIGHT)));
    }
    final void selectFactory(int index,boolean ready){
        for(int i=0;i<factory.length;i++){
            TextView item=factory[i];
            enable(item,ready);
            Glass.profile(screen,item,index==i);
        }
    }

    static void enable(View view,boolean enabled){
        view.setEnabled(enabled);
        view.setAlpha(enabled?1f:.5f);
    }

    final void select(int i,boolean selected,boolean ready){
        TextView tab=tabs[i];
        Glass.profile(screen,tab,selected);
        enable(tab,ready);
    }
}
