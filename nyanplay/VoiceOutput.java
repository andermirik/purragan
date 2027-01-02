package dev.univ.nyanplay;

import android.car.media.CarAudioManager;
import android.content.Context;
import android.media.AudioAttributes;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** One worker, one push-to-talk session. Only borrow the VR group during playback. */
final class VoiceOutput implements AutoCloseable {
    private CompletableFuture<CarServiceAdapter> opening;
    private volatile boolean closed;
    private boolean restoreFailed;
    private CarServiceAdapter car;
    private CarAudioManager manager;
    private long generation;
    private int group,previous,requested;
    private boolean attempted;

    void prepare(Context app){
        // Connect while listening. No volume read or write until we actually have feedback.
        opening=CompletableFuture.supplyAsync(()->{
            if(closed)return null;
            try{return CarServiceAdapter.open(app,null);}
            catch(RuntimeException | LinkageError unavailable){return null;}
        });
    }

    private boolean current(){
        return car!=null && car.isConnected() && generation==car.generation();
    }
    private boolean resolve()throws Exception{
        if(manager!=null && current())return true;
        manager=null;
        if(car==null && opening!=null)car=opening.getNow(null);
        if(car==null || !car.isConnected())return false;
        generation=car.generation();
        CarAudioManager audio=car.manager("audio",CarAudioManager.class);
        int id=audio.getVolumeGroupIdForUsage(AudioAttributes.USAGE_ASSISTANT);
        if(id<0)return false;
        // An unknown usage can map to media on C281. Check the reverse mapping too.
        boolean speech=false;
        for(int usage:audio.getUsagesForVolumeGroupId(id)){
            if(usage==AudioAttributes.USAGE_ASSISTANT)speech=true;
            else if(usage!=AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)return false;
        }
        if(!speech || audio.getGroupMinVolume(id)!=VoiceService.VR_MIN ||
                audio.getGroupMaxVolume(id)!=VoiceService.VR_MAX || !current())return false;
        group=id;
        manager=audio;
        return true;
    }

    float begin(int target,float fallback,BooleanSupplier valid){
        if(target==0)return fallback;
        try{
            if(resolve()){
                previous=manager.getGroupVolume(group);
                if(!valid.getAsBoolean())return 0;
                if(!current())return unavailable(fallback);
                if(previous>=VoiceService.VR_MIN && previous<=VoiceService.VR_MAX){
                    if(previous==target)return applied();
                    requested=target;
                    attempted=true; // A binder failure can occur after the write.
                    manager.setGroupVolume(group,target,0);
                    if(!current()){restore();return 0;}
                    int actual=manager.getGroupVolume(group);
                    if(!current()){restore();return 0;}
                    if(actual==target)return applied();
                    // AVM may ignore a write without throwing. Never undo someone else's level.
                    attempted=false;
                }
            }
        }catch(Exception | LinkageError unavailable){
            if(attempted && !restore())return 0;
        }
        return unavailable(fallback);
    }
    private float unavailable(float fallback){
        if(!restoreFailed)VoiceService.volumeNotice=" · Ступень ГУ недоступна, используется громкость в процентах";
        return fallback;
    }
    private float applied(){
        if(!restoreFailed)VoiceService.volumeNotice="";
        return 1f;
    }

    boolean restore(){
        if(!attempted)return true;
        attempted=false;
        try{
            if(current()){
                int now=manager.getGroupVolume(group);
                if(now!=requested)return true;
                if(current()){
                    manager.setGroupVolume(group,previous,0);
                    if(current() && manager.getGroupVolume(group)==previous)return true;
                }
            }
        }catch(Exception | LinkageError unavailable){/* No blind retry on a new car session. */}
        restoreFailed=true;
        VoiceService.volumeNotice=" · Проверьте громкость речи ГУ, возврат ступени не подтверждён";
        return false;
    }

    @Override public void close(){
        restore();
        closed=true;
        if(opening!=null)opening.thenAccept(adapter->{if(adapter!=null)adapter.close();});
    }
}
