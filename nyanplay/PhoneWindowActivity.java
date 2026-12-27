package dev.univ.nyanplay;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.IBinder;
import android.util.Log;
import dev.univ.nyanui.NyanHome;

/** Share the receiver's window binding while a Purragan page is visible.
 * onStart/onStop overlap when moving between pages. Android releases the
 * service's PHONE_WINDOWS binding only after its last client goes away. */
abstract class PhoneWindowActivity extends Activity {
    private boolean bound;
    private final ServiceConnection windows=new ServiceConnection(){
        @Override public void onServiceConnected(ComponentName name,IBinder service){}
        @Override public void onServiceDisconnected(ComponentName name){}
        @Override public void onBindingDied(ComponentName name){
            if(!bound)return;
            releaseWindows();
            if(!isFinishing() && !isDestroyed())bindWindows();
        }
    };

    private void bindWindows(){
        if(bound)return;
        try{
            bound=bindService(new Intent(this,PhoneWindowService.class).setAction(NyanHome.PHONE_WINDOWS),
                    windows,BIND_AUTO_CREATE);
            if(!bound)Log.w("Purragan","Phone window service unavailable");
        }catch(SecurityException denied){
            Log.w("Purragan","Phone window service denied");
        }
    }

    private void releaseWindows(){
        if(!bound)return;
        bound=false;
        unbindService(windows);
    }

    @Override protected void onStart(){
        super.onStart();
        bindWindows();
    }

    @Override protected void onStop(){
        releaseWindows();
        super.onStop();
    }
}
