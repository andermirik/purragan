package dev.univ.nyanplay;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.view.Gravity;
import android.widget.*;
import static dev.univ.nyanui.NyanHome.*;

/** Performance screen. Timing acquisition is a future feature, not sample data. */
public final class SuperPurr extends CarMenu {
    @Override protected String title() { return "Super Purr"; }

    @Override protected void content() {
        LinearLayout timings=new LinearLayout(this);
        timing(timings,"0–100 км/ч");
        timing(timings,"0–400 м");
        body.addView(timings,new LinearLayout.LayoutParams(-1,px(216)));
        TextView pending=label("Замеры и анимации появятся позже",20,DIM);
        LinearLayout.LayoutParams hint=new LinearLayout.LayoutParams(-1,px(42));
        hint.topMargin=px(10);
        body.addView(pending,hint);
        TextView launch=screen.button("Launch Control  ›",true,this::openLaunchControl);
        LinearLayout.LayoutParams button=new LinearLayout.LayoutParams(px(460),px(78));
        button.gravity=Gravity.CENTER_HORIZONTAL;
        button.topMargin=px(22);
        body.addView(launch,button);
        message=label("Состояние и штатный переключатель",20,DIM);
        LinearLayout.LayoutParams note=new LinearLayout.LayoutParams(-1,px(40));
        note.topMargin=px(8);
        body.addView(message,note);
    }

    private TextView message;

    private void timing(LinearLayout parent,String name) {
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);
        surface(tile);
        tile.addView(label(name,26,DIM));
        TextView value=label("—  с",64,WHITE);
        LinearLayout.LayoutParams time=new LinearLayout.LayoutParams(-1,px(100));
        time.topMargin=px(14);
        tile.addView(value,time);
        LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(0,-1,1);
        size.setMargins(px(10),0,px(10),0);
        parent.addView(tile,size);
    }

    static Intent launchControlIntent() {
        return new Intent().setClassName("dev.univ.nyanplay","dev.univ.nyanplay.LaunchControl")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    private void openLaunchControl() {
        try { startActivity(launchControlIntent()); }
        catch(ActivityNotFoundException | SecurityException unavailable) {
            message.setText("Экран Launch Control недоступен");
        }
    }
}
