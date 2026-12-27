package dev.univ.nyanplay;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static dev.univ.nyanui.NyanHome.*;

abstract class EqPage {
    final PlaySettings host;
    final dev.univ.nyanui.NyanHome screen;
    final LinearLayout body;

    EqPage(PlaySettings host,dev.univ.nyanui.NyanHome screen){
        this.host=host;
        this.screen=screen;
        body=new LinearLayout(host);
        body.setOrientation(LinearLayout.VERTICAL);
    }

    private int px(int n){return screen.px(n);}
    private TextView label(String name,int size,int color){return screen.label(name,size,color);}

    TextView status,apply,undo,reload,active;
    EqCurve curve;
    private TextView[] tabs,modes;

    final void modeSelector(java.util.function.Consumer<ProEq.Mode> pick){
        ProEq.Mode[] choices=ProEq.Mode.values();
        modes=new TextView[choices.length];
        LinearLayout row=new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=label("Звук в салоне",20,DIM);
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.addView(title,px(180),-1);
        for(int i=0;i<choices.length;i++){
            ProEq.Mode mode=choices[i];
            TextView button=label(mode.label,20,DIM);
            button.setFocusable(true);
            button.setOnClickListener(v->pick.accept(mode));
            row.addView(button,new LinearLayout.LayoutParams(0,px(48),1));
            modes[i]=button;
        }
        body.addView(row,1,new LinearLayout.LayoutParams(-1,px(58)));
    }
    final void selectMode(ProEq.Mode mode){
        for(int i=0;i<modes.length;i++){
            boolean chosen=ProEq.Mode.values()[i]==mode;
            TextView button=modes[i];
            if(button.isSelected()==chosen)continue;
            button.setSelected(chosen);
            button.setTextColor(chosen?MINT:DIM);
            button.setBackground(chosen?CarMenu.panel(screen,0x1969efd5,0x1969efd5,0,17):null);
        }
    }

    final void editor(boolean pro,String[] names,java.util.function.IntConsumer preset,
                      EqCurve.Change change,Runnable save,Runnable restore,Runnable read){
        tabs=new TextView[names.length];
        LinearLayout strip=new LinearLayout(host);
        strip.setBackground(CarMenu.panel(screen,0x0affffff,0x0affffff,0,22));
        strip.setPadding(px(5),px(5),px(5),px(5));
        for(int i=0;i<tabs.length;i++){
            int index=i;
            TextView tab=label(names[i],21,DIM);
            tab.setOnClickListener(v->preset.accept(index));
            tab.setFocusable(true);
            strip.addView(tab,new LinearLayout.LayoutParams(0,-1,pro && i==0?1.38f:1f));
            tabs[i]=tab;
        }
        body.addView(strip,-1,px(58));
        curve=new EqCurve(screen,pro,change);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,px(272));
        size.setMargins(0,px(pro?0:10),0,px(8));
        body.addView(curve,size);

        LinearLayout footer=new LinearLayout(host);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=new LinearLayout(host);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        active=label("",21,WHITE);
        status=label("",18,DIM);
        active.setGravity(Gravity.START);
        status.setGravity(Gravity.START);
        info.addView(active,-1,-2);
        info.addView(status,-1,-2);
        footer.addView(info,new LinearLayout.LayoutParams(0,-1,1));
        apply=screen.button("Применить",true,save);
        undo=screen.button(pro?"Выключить":"Вернуть",false,restore);
        reload=screen.button("↻",false,read);
        reload.setContentDescription("Обновить");
        reload.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(32));
        undo.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(21));
        apply.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(22));
        undo.setContentDescription(pro?"Выключить Purragan":"Вернуть исходные настройки ГУ");
        for(TextView button:new TextView[]{reload,undo,apply}){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
                    px(button==reload?64:button==undo?150:189),px(66));
            lp.leftMargin=px(9);
            button.setPadding(0,0,0,0);
            footer.addView(button,lp);
        }
        body.addView(footer,-1,px(72));
    }

    static void enable(View view,boolean enabled){
        view.setEnabled(enabled);
        view.setAlpha(enabled?1f:.38f);
    }

    final void select(int i,boolean selected,boolean ready){
        TextView tab=tabs[i];
        if(tab.isSelected()!=selected){
            tab.setSelected(selected);
            tab.setTextColor(selected?0xff142030:DIM);
            tab.setBackground(selected?CarMenu.panel(screen,0xffdce8f5,0xffdce8f5,0,17):null);
        }
        enable(tab,ready);
    }
}
