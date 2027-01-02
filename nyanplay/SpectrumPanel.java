package dev.univ.nyanplay;

import android.Manifest;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.view.View;
import android.widget.TextView;
import static dev.univ.nyanui.NyanHome.*;

/** One contextual action and one outstanding request. Never queue audio. */
final class SpectrumPanel implements Runnable {
    static final int PERMISSION=72;
    static final String KEY="bt_eq_spectrum";
    private final PlaySettings host;
    private final BluetoothEqEditor editor;
    private final SharedPreferences prefs;
    private final TextView button;
    private final Rect visible=new Rect();
    private BluetoothEqService source;
    private SpectrumTap.Frame frame;
    private boolean retried,failed,enabled,showing,receiving,denied;
    private Boolean permission;
    private int generation=-1;

    SpectrumPanel(PlaySettings host,BluetoothEqEditor editor,SharedPreferences prefs){
        this.host=host;
        this.editor=editor;
        this.prefs=prefs;
        enabled=prefs.getBoolean(KEY,true);
        button=editor.reload;
        editor.action(this::toggle);
    }

    private boolean allowed(){
        permission=host.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED;
        if(permission)denied=false;
        return permission;
    }
    private void toggle(){
        if(!BluetoothEqService.bluetooth(host)){host.showSource();return;}
        if(BluetoothEqService.pending())return;
        if(BluetoothEqService.spectrumBusy() || !BluetoothEqService.confirmed(host) && BluetoothEqService.spectrumSource()==null){
            BluetoothEqService.sync(host,true,"Повторное подключение");
            return;
        }
        if(!allowed()){
            if(denied)host.openSoundPermissions();
            else host.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},PERMISSION);
            return;
        }
        choose(failed || !enabled);
    }
    void permissionResult(){
        if(allowed())choose(true);
        else{
            denied=!host.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO);
            refresh(showing);
        }
    }
    private void choose(boolean requested){
        enabled=requested;
        retried=failed=false;
        prefs.edit().putBoolean(KEY,enabled).apply();
        BluetoothEqService.updateSpectrum();
        refresh(showing);
    }
    private boolean visible(){
        return showing && editor.curve.hasWindowFocus() && editor.curve.isShown()
                && editor.curve.getLocalVisibleRect(visible) && visible.top<editor.curve.plotBottom();
    }

    private void update(){
        if(!showing)return;
        editor.refresh();
        refresh(true);
    }
    private final Runnable changed=this::update;
    private final Runnable listener=this::schedule;
    private void schedule(){
        editor.curve.removeCallbacks(changed);
        editor.curve.post(changed);
    }

    void refresh(boolean onScreen){
        if(!onScreen && !showing)return;
        if(showing!=onScreen){
            permission=null;
            retried=failed=false;
            showing=onScreen;
            BluetoothEqService.observe(listener,showing);
            editor.curve.removeCallbacks(changed);
        }
        if(!showing){stop();return;}
        BluetoothEqService live=BluetoothEqService.spectrumSource();
        boolean online=BluetoothEqService.confirmed(host) || live!=null;
        boolean busy=BluetoothEqService.spectrumBusy();
        if(online && permission==null)allowed();
        int token=live==null?-1:live.spectrumGeneration();
        if(generation!=token){
            generation=token;
            retried=failed=false;
            if(source!=null)stop();
        }
        boolean on=online && !busy && permission && enabled && !failed;
        BluetoothEqService next=on && visible()?live:null;
        if(next!=source){
            stop();
            if(next!=null){
                source=next;
                frame=new SpectrumTap.Frame();
                run();
            }
        }
        if(!BluetoothEqService.bluetooth(host))action("К источнику","");
        else if(BluetoothEqService.pending())action("","");
        else if(!online)action(BluetoothEqService.idle()?"Найти музыку":"Повторить","");
        else if(busy)action("Повторить","Анализатор спектра занят");
        else if(!permission)action(denied?"Права Purragan":"Доступ к аудио","Для спектра нужен доступ к аудио");
        else if(failed)action("Повторить",BluetoothEqService.confirmed(host)?"Спектр недоступен. Эквалайзер работает.":"Спектр недоступен");
        else if(!BluetoothEqService.confirmed(host))action(enabled?"Скрыть спектр":"Показать спектр",receiving?"Спектр Bluetooth · без обработки Purragan":"");
        else action(enabled?"Скрыть спектр":"Показать спектр","");
    }

    private void action(String caption,String hint){
        button.setVisibility(caption.isEmpty()?View.INVISIBLE:View.VISIBLE);
        if(!caption.contentEquals(button.getText()))button.setText(caption);
        editor.spectrumHint(hint);
    }
    private void receiving(boolean data){
        receiving=data;
        if(button.isSelected()!=receiving){
            button.setSelected(receiving);
            button.setTextColor(receiving?Glass.ACCENT:WHITE);
        }
    }
    private void stop(){
        receiving(false);
        editor.curve.removeCallbacks(this);
        if(source!=null)source.stopSpectrum(frame);
        source=null;
        frame=null;
        editor.curve.clearSpectrum();
        editor.spectrumHint("");
    }

    @Override public void run(){
        if(!visible() || source==null || source!=BluetoothEqService.spectrumSource()){stop();return;}
        if(!source.spectrumFrame(frame,this::render))stop();
    }
    private void render(SpectrumTap.Result result){
        if(!visible() || source==null || source!=BluetoothEqService.spectrumSource()){stop();return;}
        if(result==SpectrumTap.Result.FAILED){
            if(allowed() && !retried){
                retried=true;
                editor.curve.postDelayed(this,350);
                return;
            }
            failed=permission;
            refresh(true);
            return;
        }
        if(result==SpectrumTap.Result.DATA)retried=false;
        boolean data=result==SpectrumTap.Result.DATA;
        if(data)editor.curve.spectrum(frame);
        else editor.curve.clearSpectrum();
        data=data && editor.curve.hasSpectrum();
        if(data!=receiving){
            receiving(data);
            refresh(true);
        }
        if(source!=null)editor.curve.postDelayed(this,android.animation.ValueAnimator.areAnimatorsEnabled()?48:200);
    }
}
