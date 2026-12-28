package dev.univ.nyanplay;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import dev.univ.nyanui.NyanDialog;

/** One read-only snapshot. Never starts the equalizer or creates an audio effect. */
final class AudioCheck {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Activity host;
    private final Context app;
    private final NyanDialog progress;
    private final ProEq target;
    private final int sony;
    private final int revision=ProfileDsp.finished();
    private CarServiceAdapter car;
    private volatile boolean closed;
    private boolean reading;
    private String dsp,music;

    static void show(Activity host){new AudioCheck(host).start();}

    private AudioCheck(Activity host){
        this.host=host;
        app=host.getApplicationContext();
        target=BluetoothEqService.effective(app);
        sony=ProfileDsp.manual(app);
        progress=new NyanDialog(host,"Диагностика звука","Читаем штатный DSP и текущий поток Bluetooth…");
    }

    private void start(){
        progress.setOnDismissListener(dialog->close());
        progress.waiting();
        progress.show();
        main.postDelayed(()->{
            if(dsp==null)dsp="DSP не ответил";
            if(music==null)music="Нет ответа аудиослужбы";
            finish();
        },10000);
        new Thread(()->{
            try{
                String value=BluetoothEqService.inspect(app,target,()->!closed);
                main.post(()->{music=value;finish();});
            }catch(Exception | LinkageError failure){
                main.post(()->{music="Не удалось прочитать поток Bluetooth";finish();});
            }
        },"purragan-check-bt").start();
        try{car=CarServiceAdapter.open(app,this::connected);}
        catch(RuntimeException denied){dsp="Нет доступа к DSP";finish();}
    }

    private void connected(){
        if(closed || reading || dsp!=null)return;
        if(!car.isConnected()){
            if(car.status()==CarServiceAdapter.Status.CONNECTING)return;
            dsp="Нет связи с DSP";
            finish();
            return;
        }
        reading=true;
        long generation=car.generation();
        new Thread(()->{
            try{
                String value=ProfileDsp.inspect(app,car,generation,target);
                main.post(()->{dsp=value;finish();});
            }catch(Exception | LinkageError failure){
                main.post(()->{dsp="Не удалось прочитать DSP";finish();});
            }
        },"purragan-check-dsp").start();
    }

    private void close(){
        if(closed)return;
        closed=true;
        main.removeCallbacksAndMessages(null);
        if(car!=null)car.close();
    }

    private void finish(){
        if(closed || dsp==null || music==null)return;
        close();
        if(!progress.isShowing())return;
        progress.dismiss();
        if(host.isFinishing() || host.isDestroyed())return;
        ProEq now=BluetoothEqService.effective(app);
        String race=BluetoothEqService.override();
        String live=target==null?"Без профиля Purragan":race.isEmpty()?target.name():"Super Race · "+race;
        if(sony!=ProfileDsp.manual(app) || revision!=ProfileDsp.finished() || (target==null?now!=null:!target.sameChoice(now)))
            live="Настройки изменились во время проверки. Повторите замер.";
        else live+="\n"+dsp+"\n"+music;
        NyanDialog done=new NyanDialog(host,"Диагностика звука","Сейчас  ·  "+live+"\n\n"+AudioHistory.report(app));
        done.action("Закрыть",false,done::dismiss);
        done.action("Проверить ещё раз",true,()->{done.dismiss();show(host);});
        done.show();
    }
}
