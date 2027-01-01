package dev.univ.nyanplay;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

/** The stock guide belongs to the HU, independently of media and voice ownership. */
final class VoiceHints {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static boolean busy,again;
    private static Runnable retry;

    static boolean present(Context context){
        try{
            context.getPackageManager().getApplicationInfo(VoiceStock.PACKAGE,
                    PackageManager.MATCH_DISABLED_COMPONENTS);
            return true;
        }catch(PackageManager.NameNotFoundException | SecurityException absent){return false;}
    }

    static synchronized void attach(Context context){
        if(busy)return;
        if(retry!=null){main.removeCallbacks(retry);retry=null;}
        start(context.getApplicationContext(),0);
    }

    // Restoring the package may replace the process just checked by another event.
    static synchronized void restored(Context context){
        if(busy)again=true;
        else attach(context);
    }

    private static void start(Context app,int attempt){
        busy=true;
        new Thread(()->{
            String code="UNAVAILABLE";
            try{
                if(!present(app)){code="ABSENT";return;}
                String command=SuperRaceService.launcher(SuperRaceService.assets(app))+" hint";
                code=DeviceShell.run(app,command,"NYAN_HOOK",20,()->true);
            }catch(Exception failure){
                android.util.Log.w("Purragan","Stock guide filter unavailable");
            }finally{finished(app,attempt,code);}
        },"stock-guide").start();
    }

    private static synchronized void finished(Context app,int attempt,String code){
        busy=false;
        android.util.Log.i("Purragan","Stock guide filter "+code);
        if(again){again=false;attach(app);return;}
        // The OEM service and local shell can both appear after BOOT_COMPLETED.
        // Never repeat an uncertain operation. No periodic checks after startup.
        if(attempt>=5 || !("WAIT_TARGET".equals(code) || "LOCKED".equals(code)
                || "ROOT_UNAVAILABLE".equals(code) || "BAD_ASSETS".equals(code)))return;
        retry=new Runnable(){
            public void run(){
                synchronized(VoiceHints.class){
                    if(retry!=this)return;
                    retry=null;
                    start(app,attempt+1);
                }
            }
        };
        main.postDelayed(retry,1000L<<attempt);
    }
}
