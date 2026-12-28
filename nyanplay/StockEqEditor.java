package dev.univ.nyanplay;

import dev.univ.nyanplay.SoundEq.State;
import dev.univ.nyanplay.SoundEq.Profile;
import android.provider.Settings;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only a preset tap, completed drag or undo may write to the car. */
final class StockEqEditor extends EqPage {
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CarServiceAdapter adapter;
    private volatile int request;
    private long observed=-1;
    private int dspRevision;

    private boolean busy,writing,visible;
    private State current,previous;
    private final Profile[] profiles=Profile.values();

    StockEqEditor(PlaySettings host,dev.univ.nyanui.NyanHome screen){
        super(host,screen);
        String[] names=new String[profiles.length];
        for(int i=0;i<names.length;i++)names[i]=profiles[i].label;
        editor(false,names,i->commit(current.custom(profiles[i].levels())),
                (band,n)->{
                    int[] next=current.levels();
                    next[band]=n;
                    commit(current.custom(next));
                },()->commit(previous),this::refresh);
        factoryPresets(i->commit(current.factory(i)));
        update();
    }

    private void commit(State next){
        if(current==null || next==null || busy || ProfileDsp.busy() || current.same(next))return;
        run(next);
    }
    private void update(){
        boolean ready=!busy && current!=null && !ProfileDsp.busy();
        int[] steps=current==null?null:current.levels();
        curve.levels(steps,ready);
        Profile matched=null;
        for(int i=0;i<profiles.length;i++){
            boolean activeProfile=current!=null && current.mode==SoundEq.CUSTOM && profiles[i].matches(steps);
            if(activeProfile)matched=profiles[i];
            select(i,activeProfile,ready);
        }
        if(ready){
            String name=matched==null?current.name():matched.label;
            active.setText(current.mode==SoundEq.CUSTOM?"3 полосы  ·  "+name:"3 полосы  ·  Заводской  ·  "+name);
        }
        selectFactory(current==null?-1:current.mode-1+current.part,ready);
        enable(undo,ready && previous!=null && !current.same(previous));
        enable(reload,!busy && !ProfileDsp.busy());
        host.allowEqSwitch(!writing);
    }

    void refreshDsp(){
        if(!visible || writing)return;
        if(ProfileDsp.busy()){
            if(!busy && current==null && dspRevision==-1)return;
            request++;
            busy=false;
            current=null;
            dspRevision=-1;
            active.setText("Сверяем настройки Sony…");
            status.setText("");
            update();
        }else if(!busy && dspRevision!=ProfileDsp.finished()){
            dspRevision=ProfileDsp.finished();
            refresh();
        }
    }

    void resume(){
        if(visible)return;
        visible=true;
        dspRevision=-2;
        refreshDsp();
    }
    void pause(){
        if(!visible)return;
        visible=false;
        previous=null;
        request++;
        if(adapter!=null)adapter.close();
        adapter=null;
        current=null;
        observed=-1;
        busy=writing=false;
        host.allowEqSwitch(true);
    }
    void destroy(){pause();worker.shutdownNow();}

    private void refresh(){
        if(!visible || busy || ProfileDsp.busy())return;
        if(adapter!=null && adapter.isConnected()){run(null);return;}
        if(adapter!=null)adapter.close();
        current=null;
        busy=true;
        writing=false;
        active.setText("Подключаемся…");
        status.setText("");
        update();
        int id=++request;
        try{adapter=CarServiceAdapter.open(host,this::connectionChanged);}
        catch(RuntimeException denied){failed(false);return;}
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
        if(!visible)return;
        if(adapter==null || !adapter.isConnected() || adapter.generation()!=observed){
            failed(target!=null);
            return;
        }
        if(ProfileDsp.busy()){refreshDsp();return;}
        Session session=new Session();
        State expected=current;
        busy=true;
        writing=target!=null;
        status.setText(target==null?"Читаем настройки…":"Проверяем результат…");
        update();
        body.postDelayed(()->{if(session.id==request)failed(target!=null);},8000);
        worker.execute(()->{
            try {
                session.check();
                State value;
                synchronized(SoundEq.class){
                    session.check();
                    value=exchange(session,expected,target);
                    if(target!=null)ProfileDsp.stockEdited(host);
                }
                session.check();
                host.runOnUiThread(()->{
                    if(request!=session.id)return;
                    if(!adapter.isConnected() || observed!=adapter.generation()){failed(target!=null);return;}
                    request++;
                    if(target!=null)previous=expected;
                    else if(!value.same(expected))previous=null;
                    current=value;
                    busy=writing=false;
                    status.setText(value.mode==SoundEq.CUSTOM?"Штатный эквалайзер включён":
                            "На графике ручные уровни. Правка включит их.");
                    update();
                });
            }catch(Exception | LinkageError failure){
                host.runOnUiThread(()->{if(request==session.id)failed(target!=null);});
            }
        });
    }

    private void failed(boolean writing){
        request++;
        this.writing=false;
        busy=false;
        current=previous=null;
        active.setText(writing?"ГУ не подтвердило изменение":"Нет данных эквалайзера");
        status.setText("Нажми «Обновить», чтобы сверить настройки.");
        update();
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
