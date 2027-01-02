package dev.univ.nyanplay;

import android.media.audiofx.AudioEffect;
import android.media.audiofx.DynamicsProcessing;
import android.media.audiofx.DynamicsProcessing.Eq;
import android.media.audiofx.DynamicsProcessing.EqBand;
import android.media.audiofx.DynamicsProcessing.Limiter;
import android.media.audiofx.DynamicsProcessing.Mbc;
import android.media.audiofx.DynamicsProcessing.MbcBand;
import java.util.function.Consumer;

/** Stereo processing only on the active Bluetooth music track. No global session or audio focus. */
final class MusicProcessor implements ProBinding.Engine,ProEq.Writer {
    private static final float ATTACK=2,RELEASE=100,RATIO=20,THRESHOLD=-1;
    private static final float BAND_RELEASE=90,KNEE=2,GATE=-90;
    private final boolean protectedBands;
    private final float nyquist;
    private final DynamicsProcessing effect;
    private volatile boolean lost;
    private float postGain;
    // Apply after compression. User EQ, loudness compensation and input stay intact.
    public void duck(int percent){
        float gain=ProEq.duckGain(percent);
        if(gain==postGain)return;
        require(effect.hasControl());
        effect.setLimiterAllChannelsTo(new Limiter(true,true,0,ATTACK,RELEASE,RATIO,THRESHOLD,gain));
        for(int ch=0;ch<2;ch++)require(near(effect.getLimiterByChannelIndex(ch).getPostGain(),gain));
        postGain=gain;
    }

    static boolean available(){
        AudioEffect.Descriptor[] list=AudioEffect.queryEffects();
        if(list!=null)for(AudioEffect.Descriptor d:list)
            if(AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.equals(d.type))return true;
        return false;
    }

    private static EqBand filter(int index,float gain){
        return new EqBand(true,ProEq.UPPER_HZ[index],gain);
    }

    static MusicProcessor open(int id,int rate,ProEq curve,boolean legacyOnly,Consumer<MusicProcessor> onLost){
        if(id<=0)throw new IllegalArgumentException();
        if(legacyOnly)return new MusicProcessor(id,rate,curve,onLost,false);
        try{return new MusicProcessor(id,rate,curve,onLost,true);}
        catch(SecurityException denied){throw denied;}
        catch(RuntimeException | LinkageError unsupported){
            // A vendor effect may only implement EQ + limiter. Keep its old conservative gain.
            return new MusicProcessor(id,rate,curve,onLost,false);
        }
    }

    private MusicProcessor(int id,int rate,ProEq curve,Consumer<MusicProcessor> onLost,boolean protect){
        protectedBands=protect;
        nyquist=rate*.5f;
        Eq eq=new Eq(true,true,ProEq.COUNT);
        for(int i=0;i<ProEq.COUNT;i++)eq.setBand(i,filter(i,curve.gain(i)));
        Limiter linked=new Limiter(true,true,0,ATTACK,RELEASE,RATIO,THRESHOLD,0);
        DynamicsProcessing.Config.Builder config=new DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,2,
                true,ProEq.COUNT,protect,protect?ProEq.GROUPS:0,false,0,true)
                .setPreferredFrameDuration(ProEq.FRAME_MS)
                .setInputGainAllChannelsTo(curve.input(protect))
                .setPreEqByChannelIndex(0,eq).setPreEqByChannelIndex(1,eq)
                .setLimiterAllChannelsTo(linked);
        if(protect){
            Mbc guard=new Mbc(true,true,ProEq.GROUPS);
            for(int i=0;i<ProEq.GROUPS;i++)guard.setBand(i,compressor(i,ProEq.threshold(i)));
            config.setMbcAllChannelsTo(guard);
        }
        // Never outrank another client if the session changed after sampling.
        effect=new DynamicsProcessing(Integer.MIN_VALUE,id,config.build());
        try{
            effect.setControlStatusListener((e,control)->{
                if(!control){lost=true;onLost.accept(this);}
            });
            require(effect.hasControl() && !effect.getEnabled() && effect.getChannelCount()==2);
            require(readBands(curve)==ProEq.COUNT);
        }catch(RuntimeException | LinkageError failure){
            close();
            throw failure;
        }
    }

    private static void require(boolean success){
        if(!success)throw new IllegalStateException("Music processing not confirmed");
    }
    private void verifyGain(int ch,float gain){
        require(Math.abs(effect.getInputGainByChannelIndex(ch)-gain)<.01f);
    }
    private static void verifyBand(EqBand actual,int i,float gain){
        require(matches(actual,i,gain));
    }
    private static boolean matches(EqBand actual,int i,float gain){
        return actual.isEnabled() && near(actual.getGain(),gain)
                && Math.abs(actual.getCutoffFrequency()-ProEq.UPPER_HZ[i])<1;
    }
    public boolean protectedBands(){return protectedBands;}
    private MbcBand compressor(int i,float threshold){
        return new MbcBand(true,ProEq.edge(i,nyquist),ATTACK,BAND_RELEASE,RATIO,
                threshold,KNEE,GATE,1,0,0);
    }
    private boolean matches(MbcBand b,int i,float threshold){
        return b.isEnabled() && near(b.getCutoffFrequency(),ProEq.edge(i,nyquist))
                && near(b.getAttackTime(),ATTACK) && near(b.getReleaseTime(),BAND_RELEASE)
                && near(b.getRatio(),RATIO) && near(b.getThreshold(),threshold)
                && near(b.getKneeWidth(),KNEE) && near(b.getNoiseGateThreshold(),GATE)
                && near(b.getExpanderRatio(),1) && near(b.getPreGain(),0) && near(b.getPostGain(),0);
    }
    public int matchedBands(ProEq target){
        if(!controlled())return -1;
        int n=readBands(target);
        return controlled()?n:-1;
    }
    private int readBands(ProEq target){
        if(effect.getChannelCount()!=2)return -1;
        int matched=(1<<ProEq.COUNT)-1;
        for(int ch=0;ch<2;ch++){
            if(!near(effect.getInputGainByChannelIndex(ch),target.input(protectedBands)))return -1;
            if(protectedBands){
                Mbc guard=effect.getMbcByChannelIndex(ch);
                if(!guard.isInUse() || !guard.isEnabled() || guard.getBandCount()!=ProEq.GROUPS)return -1;
                for(int g=0;g<ProEq.GROUPS;g++)
                    if(!matches(guard.getBand(g),g,ProEq.threshold(g)))return -1;
            }
            Eq eq=effect.getPreEqByChannelIndex(ch);
            Limiter l=effect.getLimiterByChannelIndex(ch);
            if(!eq.isInUse() || !eq.isEnabled() || eq.getBandCount()!=ProEq.COUNT
                    || !l.isEnabled() || !l.isInUse() || l.getLinkGroup()!=0
                    || !near(l.getAttackTime(),ATTACK) || !near(l.getReleaseTime(),RELEASE)
                    || !near(l.getRatio(),RATIO) || !near(l.getThreshold(),THRESHOLD)
                    || !near(l.getPostGain(),postGain))return -1;
            for(int i=0;i<ProEq.COUNT;i++){
                EqBand band=eq.getBand(i);
                if(!matches(band,i,target.gain(i)))matched&=~(1<<i);
            }
        }
        return Integer.bitCount(matched);
    }
    private static boolean near(float actual,float expected){return Math.abs(actual-expected)<.01f;}
    public int handle(){return effect.getId();}
    public boolean ownsEffect(){return !lost && effect.hasControl();}
    public boolean controlled(){return ownsEffect() && effect.getEnabled();}
    public void enable(){require(!lost && effect.hasControl() && effect.setEnabled(true)==AudioEffect.SUCCESS);}
    public void update(ProEq previous,ProEq next){next.update(previous,this,protectedBands);}
    public void input(float value){
        require(controlled());
        effect.setInputGainAllChannelsTo(value);
        for(int ch=0;ch<2;ch++)verifyGain(ch,value);
    }
    public void band(int i,float value){
        require(controlled());
        effect.setPreEqBandAllChannelsTo(i,filter(i,value));
        for(int ch=0;ch<2;ch++)verifyBand(effect.getPreEqBandByChannelIndex(ch,i),i,value);
    }
    public void close(){
        try{
            effect.setControlStatusListener(null);
            if(!lost && effect.hasControl())effect.setEnabled(false);
        }catch(RuntimeException ignored){/* Session may already be gone. */}
        finally{effect.release();}
    }
}
