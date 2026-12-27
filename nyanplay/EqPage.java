package dev.univ.nyanplay;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static dev.univ.nyanui.NyanHome.*;

abstract class EqPage extends CarMenu {
    TextView status,apply,undo,reload,active;
    EqCurve curve;
    private TextView[] tabs;

    final void editor(boolean pro,String[] names,java.util.function.IntConsumer preset,
                      EqCurve.Change change,Runnable save,Runnable restore,Runnable read){
        tabs=new TextView[names.length];
        View back=header.getChildAt(1);
        header.removeView(back);
        header.addView(back,0,new LinearLayout.LayoutParams(px(164),px(62)));
        header.getChildAt(1).setPadding(px(22),0,0,0);
        LinearLayout strip=new LinearLayout(this);
        strip.setBackground(panel(screen,0x0affffff,0x0affffff,0,22));
        strip.setPadding(px(5),px(5),px(5),px(5));
        for(int i=0;i<tabs.length;i++){
            int index=i;
            TextView tab=label(names[i],21,DIM);
            tab.setOnClickListener(v->preset.accept(index));
            tab.setFocusable(true);
            strip.addView(tab,px(132),-1);
            tabs[i]=tab;
        }
        header.addView(strip,-2,px(62));
        curve=new EqCurve(screen,pro,change);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,0,1);
        size.setMargins(0,px(14),0,px(14));
        body.addView(curve,size);

        LinearLayout footer=new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout info=column();
        info.setGravity(Gravity.CENTER_VERTICAL);
        active=label("",23,WHITE);
        status=label("",19,DIM);
        active.setGravity(Gravity.START);
        status.setGravity(Gravity.START);
        info.addView(active,-1,-2);
        info.addView(status,-1,-2);
        footer.addView(info,new LinearLayout.LayoutParams(0,-1,1));
        apply=screen.button("Применить",true,save);
        undo=screen.button(pro?"Выключить":"Вернуть исходное",false,restore);
        reload=screen.button("↻",false,read);
        reload.setContentDescription("Обновить");
        reload.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(32));
        undo.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,px(21));
        for(TextView button:new TextView[]{reload,undo,apply}){
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(
                    px(button==reload?66:button==undo?240:224),px(66));
            lp.leftMargin=px(14);
            button.setPadding(0,0,0,0);
            footer.addView(button,lp);
        }
        body.addView(footer,-1,px(84));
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
            tab.setBackground(selected?panel(screen,0xffdce8f5,0xffdce8f5,0,17):null);
        }
        enable(tab,ready);
    }
}
