package dev.univ.nyanplay;

import android.content.*;
import android.os.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

// Called only on the HFP worker. No microphone capture or playback from Purragan.
final class HfpDsp {
    static final String KEY="hfp_dsp";
    private static final String PACKAGE="com.iflytek.autofly.platformservice";
    private static final String API="com.iflytek.autofly.audioservice.aidl.IAudioServiceAIDL";
    private static volatile String status="Профиль применяется при следующем открытии голосового канала.";
    static String label(){return status;}
    static boolean pending(Context c) {
        SharedPreferences prefs=c.getSharedPreferences(PlaySettings.PREFERENCES,0);
        return prefs.getInt("dsp_restore",0)!=0 && prefs.getInt("dsp_boot",-1)==
                android.provider.Settings.Global.getInt(c.getContentResolver(),"boot_count",-2);
    }
    static int choice(Context c){
        int value=c.getSharedPreferences(PlaySettings.PREFERENCES,0).getInt(KEY,0);
        return value==1 || value==2?value:0;
    }
    private static final class Link implements ServiceConnection,DspProfile.Codec {
        final CountDownLatch connected=new CountDownLatch(1);
        volatile IBinder remote;
        public void onServiceConnected(ComponentName name,IBinder service){remote=service;connected.countDown();}
        public void onServiceDisconnected(ComponentName name){remote=null;}
        public int call(int op,int value) throws RemoteException {
            Parcel data=Parcel.obtain(),reply=Parcel.obtain();
            try {
                data.writeInterfaceToken(API);
                if(op==DspProfile.SET_MODE) {
                    // XF6020 ignores the unmapped zero argument. Sending two
                    // mapped arguments would overwrite the first selection.
                    boolean beam=(value&DspProfile.BEAM)!=0;
                    data.writeInt(beam?0:value);
                    data.writeInt(beam?value&15:0);
                } else if(op==DspProfile.SET_BYPASS)data.writeInt(value);
                if(!remote.transact(op,data,reply,0))throw new RemoteException();
                reply.readException();
                return reply.readInt();
            } finally {data.recycle();reply.recycle();}
        }
    }
    static void update(Context c,boolean active,BooleanSupplier valid) {
        SharedPreferences prefs=c.getSharedPreferences(PlaySettings.PREFERENCES,0);
        int boot=android.provider.Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
        int saved=boot>=0 && prefs.getInt("dsp_boot",-1)==boot?prefs.getInt("dsp_restore",0):0;
        int choice=active?choice(c):0;
        if(choice==0 && saved==0)return;
        Link link=new Link();
        boolean bound=false;
        try {
            if(boot<0)throw new IllegalStateException();
            android.content.res.Resources resources=c.getPackageManager().getResourcesForApplication(PACKAGE);
            int module=resources.getIdentifier("XFMODULE_VERSION","string",PACKAGE);
            if(module==0 || !"XF6020".equals(resources.getString(module))) {
                status="Профиль недоступен. Модуль XF6020 не найден";
                return;
            }
            bound=c.bindService(new Intent("com.iflytek.autofly.audioservice")
                    .setClassName(PACKAGE,PACKAGE+".AudioService"),link,Context.BIND_AUTO_CREATE);
            if(!bound || !link.connected.await(2,TimeUnit.SECONDS)
                    || !API.equals(link.remote.getInterfaceDescriptor()))throw new IllegalStateException();
            if(!valid.getAsBoolean())return;
            int target=choice==1?DspProfile.ECHO:choice==2?DspProfile.BEAM_RECORD:0;
            DspProfile.Save store=value->{
                if(!prefs.edit().putInt("dsp_boot",boot).putInt("dsp_restore",value).commit())
                    throw new IllegalStateException();
            };
            DspProfile.apply(link,saved,target,store);
            status=choice==0?"Профиль Purragan снят":choice==1?"DSP подтвердил эхоподавление":"DSP подтвердил направленную запись";
        } catch(Exception failure) {
            String cause=failure instanceof SecurityException?"нет доступа":!bound || link.remote==null?"служба недоступна":"профиль не подтверждён";
            status=(prefs.getInt("dsp_restore",0)!=0?"Не удалось вернуть профиль DSP, ":"DSP, ")+cause;
        } finally {if(bound)c.unbindService(link);}
    }
}
