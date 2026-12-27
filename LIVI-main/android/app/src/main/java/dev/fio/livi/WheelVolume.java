// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

import android.accessibilityservice.AccessibilityService;
import android.media.AudioManager;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public final class WheelVolume extends AccessibilityService {
    private static boolean active;
    private static int pressed;

    // UNI-V MediaGroup observes these events in its accessibility service before
    // the focused Activity receives them. Its ACTION_UP sends the Bluetooth
    // command, so the Activity must not send a second command over CarPlay.
    static boolean stockMediaKey(int code) {
        return code==KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || code==KeyEvent.KEYCODE_MEDIA_NEXT
                || code==KeyEvent.KEYCODE_MEDIA_PREVIOUS
                || code==KeyEvent.KEYCODE_MEDIA_PLAY
                || code==KeyEvent.KEYCODE_MEDIA_PAUSE;
    }

    static void foreground(boolean visible) {
        if(active!=visible) Log.i("NyanWheel","CarPlay active="+visible);
        active=visible;
        if(!visible) pressed=0;
    }

    @Override protected void onServiceConnected() {
        pressed=0;
        Log.i("NyanWheel","connected");
    }

    @Override protected boolean onKeyEvent(KeyEvent event) {
        if(!active)return false;
        int code=event.getKeyCode();
        if(code!=KeyEvent.KEYCODE_VOLUME_UP && code!=KeyEvent.KEYCODE_VOLUME_DOWN)return false;
        if(event.getAction()==KeyEvent.ACTION_UP) {
            if(pressed!=code)return false;
            pressed=0;
            return true;
        }
        if(event.getAction()!=KeyEvent.ACTION_DOWN || event.isCanceled()
                || (event.getRepeatCount()!=0 && pressed!=code))return false;
        pressed=code;
        int direction=code==KeyEvent.KEYCODE_VOLUME_UP?AudioManager.ADJUST_RAISE:AudioManager.ADJUST_LOWER;
        getSystemService(AudioManager.class).adjustVolume(direction,4096); // FLAG_FROM_KEY on this firmware
        if(event.getRepeatCount()==0)Log.i("NyanWheel","volume step "+direction);
        return true;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {pressed=0;}
}
