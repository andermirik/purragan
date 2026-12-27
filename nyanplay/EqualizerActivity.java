package dev.univ.nyanplay;

import dev.univ.nyanplay.SoundEq.State;
import dev.univ.nyanplay.SoundEq.Profile;
import android.provider.Settings;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A short-lived editor. Only explicit Apply/Restore actions can write to the car. */
public final class EqualizerActivity extends EqPage {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CarServiceAdapter adapter;
    private volatile int request;
    private long observed=-1;
    private boolean busy,writing;
    private State current,original;

    @Override protected String title(){return "Штатный EQ";}

    @Override protected void content(){
        String[] names=new String[profiles.length];
        for(int i=0;i<names.length;i++)names[i]=profiles[i].label;
        editor(false,names,i->{steps=profiles[i].levels();edited();},
                (band,n)->{if(steps[band]!=n){steps[band]=n;edited();}},
                ()->run(draft()),()->run(original),this::refresh);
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

    private final Profile[] profiles=Profile.values();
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
        for(int i=0;i<profiles.length;i++){
            boolean selected=current!=null && profiles[i].matches(steps);
            select(i,selected,ready);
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
