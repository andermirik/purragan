package dev.univ.nyanplay;

import android.content.*;
import android.os.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

// MicSession serializes access to the shared XF6020 and its recovery journal.
final class HfpDsp {
    static final String KEY="hfp_dsp";
    private static final String PACKAGE="com.iflytek.autofly.platformservice";
    private static final String API="com.iflytek.autofly.audioservice.aidl.IAudioServiceAIDL";
    private static volatile String status="Профиль действует во время команды, разговора или замера.";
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
    private static volatile Link held;
    private static final class Link implements ServiceConnection,DspProfile.Codec {
        final CountDownLatch connected=new CountDownLatch(1);
        volatile IBinder remote;
        final Context app;
        volatile boolean dead;
        Link(Context app){this.app=app;}
        public void onServiceConnected(ComponentName name,IBinder service){
            boolean reconnect=connected.getCount()==0;
            remote=service;
            connected.countDown();
            if(reconnect)recover();
        }
        public void onBindingDied(ComponentName name){dead=true;remote=null;recover();}
        void recover(){
            if(held==this)new Thread(()->MicSession.sync(app,()->held==this && MicSession.prepared()),
                    "mic-dsp-reconnect").start();
        }
        void close(){
            try{app.unbindService(this);}
            catch(IllegalArgumentException alreadyReleased){ /* Android already removed the connection. */ }
        }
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
    static void update(Context context,boolean active,BooleanSupplier valid) {
        Context c=context.getApplicationContext();
        SharedPreferences prefs=c.getSharedPreferences(PlaySettings.PREFERENCES,0);
        int selected=choice(c);
        boolean warm=MicSession.prepared() && selected!=0;
        int choice=active?selected:0;
        Link previous=held;
        // A disconnected retained link may reconnect later, but restoration
        // needs a usable connection now, before we release the binding.
        boolean bound=previous!=null && !previous.dead &&
                (previous.remote!=null || MicSession.prepared() && choice!=0);
        if(previous!=null && !bound)previous.close();
        Link link=bound?previous:new Link(c);
        boolean retain=bound;
        try {
            if(!warm && choice==0 && prefs.getInt("dsp_restore",0)==0)return;
            int boot=android.provider.Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);
            int saved=boot>=0 && prefs.getInt("dsp_boot",-1)==boot?prefs.getInt("dsp_restore",0):0;
            if(!warm && choice==0 && saved==0)return;
            if(boot<0)throw new IllegalStateException();
            if(!bound){
                android.content.res.Resources resources=c.getPackageManager().getResourcesForApplication(PACKAGE);
                int module=resources.getIdentifier("XFMODULE_VERSION","string",PACKAGE);
                if(module==0 || !"XF6020".equals(resources.getString(module))) {
                    status="Профиль недоступен. Модуль XF6020 не найден";
                    return;
                }
                bound=c.bindService(new Intent("com.iflytek.autofly.audioservice")
                        .setClassName(PACKAGE,PACKAGE+".AudioService"),link,Context.BIND_AUTO_CREATE);
                if(!bound || !link.connected.await(2,TimeUnit.SECONDS))throw new IllegalStateException();
            }
            if(link.remote==null || !API.equals(link.remote.getInterfaceDescriptor()))throw new IllegalStateException();
            retain=true;
            // The owner or the selected profile can change during bind, GET or commit.
            Runnable check=()->{
                if(!valid.getAsBoolean() || (active && choice(c)!=choice))throw new CancellationException();
            };
            check.run();
            if(warm && !active && saved==0){
                status="DSP подключён. Профиль включится при записи";
                return;
            }
            int target=choice==1?DspProfile.ECHO:choice==2?DspProfile.BEAM_RECORD:0;
            DspProfile.Save store=value->{
                check.run();
                if(!prefs.edit().putInt("dsp_boot",boot).putInt("dsp_restore",value).commit())
                    throw new IllegalStateException();
            };
            DspProfile.apply((op,value)->{
                if(op==DspProfile.SET_MODE || op==DspProfile.SET_BYPASS)check.run();
                return link.call(op,value);
            },saved,target,store);
            check.run();
            status=choice==0?"Профиль Purragan снят":choice==1?"DSP подтвердил эхоподавление":"DSP подтвердил направленную запись";
        } catch(CancellationException superseded) {
            // The next owner reconciles any outstanding journal against actual DSP state.
        } catch(Exception failure) {
            String cause=failure instanceof SecurityException?"нет доступа":!bound || link.remote==null?"служба недоступна":"профиль не подтверждён";
            status=(prefs.getInt("dsp_restore",0)!=0?"Не удалось вернуть профиль DSP, ":"DSP, ")+cause;
        } finally {
            if(retain && MicSession.prepared() && choice(c)!=0)held=link;
            else{
                held=null;
                if(bound)link.close();
            }
        }
    }
}
