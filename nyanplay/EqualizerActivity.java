package dev.univ.nyanplay;

import dev.univ.nyanplay.SoundEq.State;
import dev.univ.nyanplay.SoundEq.Profile;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.provider.Settings;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static dev.univ.nyanui.NyanHome.*;

/** A short-lived editor. Only explicit Apply/Restore actions can write to the car. */
public final class EqualizerActivity extends CarMenu {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CarServiceAdapter adapter;
    private volatile int request;
    private long observed=-1;
    private boolean busy,writing;
    private TextView status,apply,undo,reload;
    private TextView active;
    private State current,original;

    @Override protected String title(){return "Эквалайзер";}

    @Override protected void content(){
        View back=header.getChildAt(1);
        header.removeView(back);
        header.addView(back,0,new LinearLayout.LayoutParams(px(164),px(62)));
        header.getChildAt(1).setPadding(px(22),0,0,0);
        LinearLayout strip=new LinearLayout(this);
        strip.setBackground(panel(screen,0x0affffff,0x0affffff,0,22));
        strip.setPadding(px(5),px(5),px(5),px(5));
        for(int i=0;i<tabs.length;i++){
            Profile profile=profiles[i];
            TextView tab=label(profile.label,21,DIM);
            tab.setOnClickListener(v->{steps=profile.levels();edited();});
            tab.setFocusable(true);
            strip.addView(tab,px(132),-1);
            tabs[i]=tab;
        }
        header.addView(strip,-2,px(62));
        curve=new EqCurve(screen,(band,n)->{
            if(steps[band]!=n){steps[band]=n;edited();}
        });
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
        apply=screen.button("Применить",true,()->run(draft()));
        undo=screen.button("Вернуть исходное",false,()->run(original));
        reload=screen.button("↻",false,this::refresh);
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

    private static void enable(View view,boolean enabled){
        view.setEnabled(enabled);
        view.setAlpha(enabled?1f:.38f);
    }

    private void update(){
        boolean ready=!busy && current!=null;
        enableControls(ready);
        enable(apply,ready && !current.same(draft()));
        enable(undo,ready && original!=null && !current.same(original));
        enable(reload,!busy);
    }

    @Override protected void onResume(){super.onResume();refresh();}
    @Override protected void onPause(){
        request++;
        if(adapter!=null)adapter.close();
        adapter=null;
        current=null;
        observed=-1;
        super.onPause();
    }
    @Override protected void onDestroy(){worker.shutdownNow();super.onDestroy();}

    private void refresh(){
        if(adapter!=null && adapter.isConnected()){run(null);return;}
        if(adapter!=null)adapter.close();
        current=null;
        busy=true;
        writing=false;
        active.setText("Подключаемся…");
        status.setText("");
        update();
        int id=++request;
        adapter=CarServiceAdapter.open(this,this::connectionChanged);
        body.postDelayed(()->{if(id==request)failed(false);},8000);
    }

    private void connectionChanged(){
        if(adapter==null)return;
        if(!adapter.isConnected()){
            if(adapter.status()!=CarServiceAdapter.Status.CONNECTING)failed(busy && writing);
        }else if(observed!=adapter.generation()){
            current=null;
            observed=adapter.generation();
            run(null);
        }
    }

    private final class Session {
        final CarServiceAdapter car=adapter;
        final int id=++request;
        final long generation=observed;
        void check(){
            if(id!=request || !car.isConnected() || generation!=car.generation())
                throw new IllegalStateException("Car disconnected");
        }
    }

    private void run(State target){
        if(adapter==null || !adapter.isConnected() || adapter.generation()!=observed){
            failed(target!=null);
            return;
        }
        Session session=new Session();
        State expected=current;
        busy=true;
        writing=target!=null;
        status.setText(target==null?"Читаем настройки…":"Проверяем результат…");
        update();
        worker.execute(()->{
            try {
                session.check();
                State value=exchange(session,expected,target);
                session.check();
                runOnUiThread(()->{
                    if(request!=session.id)return;
                    if(!adapter.isConnected() || observed!=adapter.generation()){failed(target!=null);return;}
                    if(original==null || original.part!=value.part)original=value;
                    current=value;
                    busy=false;
                    loaded(value);
                    if(target!=null)status.setText(value.same(original)?"Исходные настройки возвращены.":"ГУ подтвердило настройку.");
                    update();
                });
            }catch(Exception | LinkageError failure){
                runOnUiThread(()->{if(request==session.id)failed(target!=null);});
            }
        });
    }

    private void failed(boolean writing){
        request++;
        busy=false;
        current=null;
        active.setText(writing?"Нет подтверждения":"Нет данных");
        status.setText(writing?"Настройки могли измениться. Нажмите «Обновить» перед новой попыткой.":"Нажмите «Обновить» или откройте штатный эквалайзер через «Баланс салона».");
        update();
    }

    private EqCurve curve;
    private final Profile[] profiles=Profile.values();
    private final TextView[] tabs=new TextView[profiles.length];
    private int[] steps=new int[3];

    private State draft(){return current.custom(steps);}
    private void loaded(State value){
        steps=value.levels();
        active.setText("На ГУ · "+value.name());
        status.setText(value.mode==SoundEq.CUSTOM?"Потяните точку вверх или вниз.":
                "На графике сохранённый ручной профиль. «Применить» включит его вместо заводского.");
    }

    private void edited(){
        if(current.same(draft()))loaded(current);
        else status.setText("Нажмите «Применить», чтобы услышать изменения.");
        update();
    }

    private void enableControls(boolean ready){
        curve.levels(current==null?null:steps,ready);
        for(int i=0;i<tabs.length;i++){
            boolean selected=current!=null && profiles[i].matches(steps);
            TextView tab=tabs[i];
            if(tab.isSelected()!=selected){
                tab.setSelected(selected);
                tab.setTextColor(selected?0xff142030:DIM);
                tab.setBackground(selected?panel(screen,0xffdce8f5,0xffdce8f5,0,17):null);
            }
            enable(tab,ready);
        }
    }

    private State exchange(Session session,State expected,State target)throws Exception {
        android.car.media.CarAudioManager audio=session.car.manager("audio",android.car.media.CarAudioManager.class);
        SoundEq.Port port=new SoundEq.Port(){
            public int part(){
                session.check();
                return Settings.Global.getInt(getContentResolver(),"car.vehicle.hard.part",-1);
            }
            public int mode()throws Exception {session.check();return audio.getEqMode();}
            public float read(int band)throws Exception {session.check();return audio.getEqBandFreq(band);}
            public void mode(int mode)throws Exception {session.check();audio.setEqMode(mode);}
            public void write(int band,int value)throws Exception {session.check();audio.setEqBandFreq(band,value);}
            public void waitForCallback()throws Exception {Thread.sleep(60);}
        };
        return target==null?SoundEq.read(port):SoundEq.apply(port,expected,target);
    }
}
