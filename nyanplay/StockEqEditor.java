package dev.univ.nyanplay;

import dev.univ.nyanplay.SoundEq.State;
import dev.univ.nyanplay.SoundEq.Profile;
import android.provider.Settings;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A short-lived editor. Only explicit Apply/Restore actions can write to the car. */
final class StockEqEditor extends EqPage {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CarServiceAdapter adapter;
    private volatile int request;
    private long observed=-1;
    private int dspRevision;

    void refreshDsp(){
        if(visible && !busy && !uncertain && dspRevision!=ProfileDsp.finished()){
            dspRevision=ProfileDsp.finished();
            refresh();
        }
    }
    private boolean busy,writing,dirty,visible,uncertain;
    private State draftBase;
    private State current,original;

    StockEqEditor(PlaySettings host,dev.univ.nyanui.NyanHome screen){
        super(host,screen);
        String[] names=new String[profiles.length];
        for(int i=0;i<names.length;i++)names[i]=profiles[i].label;
        editor(false,names,i->{steps=profiles[i].levels();edited();},
                (band,n)->{if(steps[band]!=n){steps[band]=n;edited();}},
                this::applySelection,()->run(original,false),this::reloadValues);
        update();
    }

    private void applySelection(){
        if(writing || uncertain)return;
        if(!dirty && BluetoothEqService.enabled(host)){
            BluetoothEqService.disable(host);
            if(current!=null && !busy)loaded(current);
            update();
        }else if(!busy && current!=null && dirty){
            run(draft(),BluetoothEqService.enabled(host));
        }
    }

    private void update(){
        boolean ready=!busy && current!=null;
        enableControls(ready);
        boolean switching=BluetoothEqService.enabled(host);
        apply.setText(uncertain?"Нужна сверка":switching && !dirty?"На штатный":writing?"Применяем…":"Применить");
        enable(apply,!uncertain && ((switching && !dirty && !writing) || (ready && dirty)));
        enable(undo,ready && original!=null && !current.same(original));
        enable(reload,!busy);
        host.allowEqSwitch(!writing);
    }

    void resume(){
        if(visible)return;
        visible=true;
        dspRevision=ProfileDsp.finished();
        refresh();
    }
    void pause(){
        if(!visible)return;
        visible=false;
        uncertain|=writing;
        request++;
        if(adapter!=null)adapter.close();
        adapter=null;
        current=null;
        observed=-1;
        busy=writing=false;
        host.allowEqSwitch(true);
    }
    void destroy(){pause();worker.shutdownNow();}

    private void reloadValues(){
        dirty=false;
        draftBase=null;
        refresh();
    }

    private void refresh(){
        if(adapter!=null && adapter.isConnected()){run(null,false);return;}
        if(adapter!=null)adapter.close();
        current=null;
        busy=true;
        writing=false;
        active.setText("Подключаемся…");
        status.setText("");
        update();
        int id=++request;
        adapter=CarServiceAdapter.open(host,this::connectionChanged);
        body.postDelayed(()->{if(id==request)failed(false);},8000);
    }

    private void connectionChanged(){
        if(adapter==null)return;
        if(!adapter.isConnected()){
            if(adapter.status()!=CarServiceAdapter.Status.CONNECTING)failed(busy && writing);
        }else if(observed!=adapter.generation()){
            current=null;
            observed=adapter.generation();
            run(null,false);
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

    private void run(State target,boolean switchAfter){
        if(!visible)return;
        if(adapter==null || !adapter.isConnected() || adapter.generation()!=observed){
            failed(target!=null);
            return;
        }
        if(target!=null)ProfileDsp.cancel();
        Session session=new Session();
        State expected=current;
        busy=true;
        writing=target!=null;
        status.setText(target==null?"Читаем настройки…":"Проверяем результат…");
        update();
        worker.execute(()->{
            try {
                session.check();
                State value;
                synchronized(SoundEq.class){
                    session.check();
                    value=exchange(session,expected,target);
                }
                session.check();
                host.runOnUiThread(()->{
                    if(request!=session.id)return;
                    if(!adapter.isConnected() || observed!=adapter.generation()){failed(target!=null);return;}
                    if(original==null || original.part!=value.part)original=value;
                    boolean preserve=target==null && dirty && value.same(draftBase);
                    boolean replaced=target==null && dirty && !preserve;
                    current=value;
                    busy=writing=uncertain=false;
                    if(target!=null && (switchAfter || (!BluetoothEqService.enabled(host) && ProfileDsp.hasBackup(host))))
                        BluetoothEqService.disable(host,true);
                    if(preserve)edited();
                    else loaded(value);
                    if(replaced)status.setText("ГУ изменило настройки. Кривая обновлена.");
                    if(target!=null)status.setText(value.same(original)?"Исходные настройки возвращены.":"ГУ подтвердило настройку.");
                    update();
                });
            }catch(Exception | LinkageError failure){
                host.runOnUiThread(()->{if(request==session.id)failed(target!=null);});
            }
        });
    }

    private void failed(boolean writing){
        request++;
        uncertain|=writing;
        this.writing=false;
        dirty=false;
        draftBase=null;
        busy=false;
        current=null;
        active.setText(uncertain?"Нет подтверждения":"Нет данных");
        status.setText(uncertain?"Сверьте настройки кнопкой ↻.":"Нажмите ↻ или откройте «Динамики».");
        update();
    }

    private final Profile[] profiles=Profile.values();
    private int[] steps=new int[3];

    private State draft(){return current.custom(steps);}
    private void loaded(State value){
        steps=value.levels();
        dirty=false;
        draftBase=null;
        active.setText("На ГУ · "+value.name());
        if(BluetoothEqService.enabled(host)){
            status.setText(value.mode==SoundEq.CUSTOM?"«На штатный» отключит EQ Purragan.":
                    "График ручного EQ. Purragan пока включён.");
            return;
        }
        if(!ProfileDsp.label().isEmpty()){
            status.setText(ProfileDsp.label());
            return;
        }
        status.setText(value.mode==SoundEq.CUSTOM?"Потяните точку вверх или вниз.":
                "На графике ручной профиль ГУ.");
    }

    private void edited(){
        if(current.same(draft()))loaded(current);
        else {
            dirty=true;
            draftBase=current;
            active.setText("На ГУ · "+current.name());
            status.setText(BluetoothEqService.enabled(host)?"Применение отключит EQ Purragan.":"Есть несохранённые изменения");
        }
        update();
    }

    private void enableControls(boolean ready){
        curve.levels(current==null?null:steps,ready);
        for(int i=0;i<profiles.length;i++){
            boolean selected=current!=null && (dirty || current.mode==SoundEq.CUSTOM) && profiles[i].matches(steps);
            select(i,selected,ready);
        }
    }

    private State exchange(Session session,State expected,State target)throws Exception {
        android.car.media.CarAudioManager audio=session.car.manager("audio",android.car.media.CarAudioManager.class);
        SoundEq.Port port=new SoundEq.Port(){
            public int part(){
                session.check();
                return Settings.Global.getInt(host.getContentResolver(),"car.vehicle.hard.part",-1);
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
