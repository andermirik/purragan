package dev.univ.nyanplay;

import android.content.Context;

final class VoiceHints {
    private static boolean busy,again;
    static synchronized void attach(Context context){
        if(busy){again=true;return;}
        busy=true;
        Context app=context.getApplicationContext();
        new Thread(()->{
            try{
                if(!PhoneWindowService.visible())return;
                app.getPackageManager().getApplicationInfo(VoiceStock.PACKAGE,
                        android.content.pm.PackageManager.MATCH_DISABLED_COMPONENTS);
                String command=SuperRaceService.launcher(SuperRaceService.assets(app))+" hint";
                for(int attempt=0;attempt<2 && PhoneWindowService.visible();attempt++){
                    String code=DeviceShell.run(app,command,"NYAN_HOOK",20,PhoneWindowService::visible);
                    if("WAIT_TARGET".equals(code) && attempt==0){
                        android.os.SystemClock.sleep(2500);
                        continue;
                    }
                    android.util.Log.i("Purragan","Stock guide filter "+code);
                    break;
                }
            }catch(Exception e){
                android.util.Log.w("Purragan","Stock guide filter unavailable");
            }finally{
                synchronized(VoiceHints.class){
                    busy=false;
                    if(again && PhoneWindowService.visible())attach(app);
                    again=false;
                }
            }
        },"stock-guide").start();
    }
}
