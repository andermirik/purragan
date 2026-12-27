// SPDX-License-Identifier: GPL-3.0-or-later
package dev.fio.livi;

/** A single recovery belongs to a verified Bluetooth -> race-ringtone transition. */
final class RaceResume {
    static final int BLUETOOTH=2, RINGTONE=4;
    static final long MODE_EVENT_WINDOW_MS=1500;
    private static final long FINISH_MARGIN_MS=250, RETRY_WINDOW_MS=2500;
    private int source;
    private boolean playing, candidate, armed, paused, skipAttempted;
    private String trackMode;
    private long started, due, originalDue, modeAt=-1;

    void initialize(int source,boolean playing,String trackMode) {
        this.source=source;
        this.playing=playing;
        this.trackMode=trackMode;
        modeAt=-1;
        cancel();
    }

    int source(){return source;}

    void sourceChanged(int current,int previous,long now) {
        if(current==source)return;
        if(current==RINGTONE && previous==BLUETOOTH && source==BLUETOOTH && playing) {
            candidate=true;
            skipAttempted=false;
            armed=false;
            paused=false;
            started=now;
            if(modeAt>=0 && now>=modeAt && now-modeAt<=MODE_EVENT_WINDOW_MS)arm();
        } else if(current!=RINGTONE) cancel();
        source=current;
    }

    void playback(boolean nowPlaying) {
        // A second pause while already interrupted is treated as an explicit user choice.
        if(!nowPlaying && candidate) {
            if(paused) cancel();
            else paused=true;
        } else if(nowPlaying && candidate && paused) cancel();
        playing=nowPlaying;
    }

    void modeChanged(String value,long now) {
        if(value==null || value.equals(trackMode))return;
        trackMode=value;
        modeAt=now;
        if(!candidate)return;
        if(now<started || now-started>MODE_EVENT_WINDOW_MS) {cancel();return;}
        if(!"yes".equals(value) && !"no".equals(value)) {cancel();return;}
        arm();
    }

    private void arm() {
        if(!"yes".equals(trackMode) && !"no".equals(trackMode))return;
        // Exact durations from the matching UNI-V APK's sai_in.wav and sai_out.wav.
        originalDue=due=started+("yes".equals(trackMode)?5500:3000)+FINISH_MARGIN_MS;
        armed=true;
    }

    // A media source transition alone could also be ordinary online music.
    // Only interrupt after the separate track-mode event corroborates it.
    boolean canSkip(long now) {
        return armed && !skipAttempted && now>=started && now-started<=MODE_EVENT_WINDOW_MS;
    }

    boolean claimSkip(long now) {
        if(!canSkip(now))return false;
        skipAttempted=true;
        return true;
    }

    void focusGranted(long now) {
        if(armed && skipAttempted)due=Math.min(originalDue,now+FINISH_MARGIN_MS);
    }

    boolean waiting(){return armed;}
    long dueAt(){return due;}

    boolean resume(long now,int observedSource,boolean actualPlaying,boolean interrupted,boolean soundActive) {
        if(!armed)return false;
        if(observedSource!=RINGTONE || actualPlaying || interrupted || now>originalDue+RETRY_WINDOW_MS) {
            cancel();return false;
        }
        if(now<due || soundActive)return false;
        cancel();
        return true;
    }

    void cancel(){candidate=false;armed=false;paused=false;modeAt=-1;}
}
