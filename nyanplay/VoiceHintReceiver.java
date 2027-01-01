package dev.univ.nyanplay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import dev.univ.nyanui.NyanHome;

/** A receiver page left the foreground. Only the shell owns iFlytek visibility. */
public final class VoiceHintReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context app,Intent intent){
        if(!"dev.univ.nyanplay.HINT_BACKGROUND".equals(intent.getAction()))return;
        if(!PhoneWindowService.visible() && !NyanHome.visible() && !VoiceStock.hintsHeld(app))NyanHome.notifyHint(app,false);
    }
}
