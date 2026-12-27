package dev.univ.nyanplay;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import java.lang.reflect.Method;
import java.util.List;

// Read-only status of the hands-free client in UNI-V Android 9, profile 16.
final class HfpMic implements BluetoothProfile.ServiceListener {
    interface View {void update(String state);}
    private static final int CLIENT=16;
    private final BluetoothAdapter adapter=BluetoothAdapter.getDefaultAdapter();
    private final Handler handler=new Handler();
    private final View ui;
    private final AudioManager audio;
    private BluetoothProfile proxy;
    private Method getAudio;
    private boolean closed;

    HfpMic(Context context,View view) {
        ui=view;
        audio=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
        ui.update("Проверяем Bluetooth…");
        try {
            if(adapter==null || !adapter.isEnabled() || !adapter.getProfileProxy(context.getApplicationContext(),this,CLIENT)) {
                ui.update("Bluetooth недоступен");
            } else handler.postDelayed(()->{if(proxy==null && !closed)ui.update("Bluetooth не отвечает");},5000);
        } catch(RuntimeException e){fail(e);}
    }
    public void onServiceConnected(int profile,BluetoothProfile p) {
        if(closed){adapter.closeProfileProxy(profile,p);return;}
        proxy=p;
        try {
            getAudio=p.getClass().getMethod("getAudioState",BluetoothDevice.class);
            refresh();
        } catch(ReflectiveOperationException|RuntimeException e){fail(e);}
    }
    public void onServiceDisconnected(int profile) {
        if(closed)return;
        handler.removeCallbacks(poll);
        ui.update("Bluetooth отключён");
    }
    private final Runnable poll=this::refresh;
    private void fail(Exception e) {
        android.util.Log.w("Purragan","HFP status "+e.getClass().getSimpleName());
        handler.removeCallbacks(poll);
        ui.update("Не удалось проверить Bluetooth");
    }
    private void refresh() {
        if(closed || proxy==null || getAudio==null)return;
        handler.removeCallbacks(poll);
        try {
            List<BluetoothDevice> devices=proxy.getConnectedDevices();
            BluetoothDevice phone=devices.size()==1?devices.get(0):null;
            int state=phone==null?0:(Integer)getAudio.invoke(proxy,phone);
            boolean mute=audio.isMicrophoneMute();
            String title=devices.size()>1?"Подключено несколько телефонов":phone==null?"Телефон не подключён":
                    mute?"Микрофон выключен":state==2?"Микрофон Bluetooth работает":"Bluetooth подключён";
            ui.update(title);
            handler.postDelayed(poll,1500);
        } catch(ReflectiveOperationException|RuntimeException e){fail(e);}
    }
    void close() {
        closed=true;
        handler.removeCallbacksAndMessages(null);
        if(proxy!=null)adapter.closeProfileProxy(CLIENT,proxy);
        proxy=null;
    }
}
