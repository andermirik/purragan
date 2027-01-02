"""Run VoiceAudio against deterministic focus, call and recorder state changes."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

stubs = {
    'android.os.Binder': 'public class Binder {}',
    'android.os.Bundle': 'public class Bundle {public int attenuation;public void putInt(String key,int v){assert key.equals("attenuation");attenuation=v;}public Binder owner;public void putBinder(String key,Binder b){assert key.equals("session");owner=b;}}',
    'android.content.Intent': '''public class Intent {
        public boolean begin,resume,duck;public int attenuation;
        public android.os.Binder owner;
        public Intent(String a){duck=a.equals("dev.fio.livi.VOICE_DUCK");assert duck || a.equals("dev.fio.livi.VOICE_PAUSE");}
        public Intent putExtras(android.os.Bundle b){owner=b.owner;attenuation=b.attenuation;return this;}
        public Intent setPackage(String p){assert p.equals("dev.fio.livi");return this;}
        public Intent putExtra(String k,boolean v){if(k.equals("begin"))begin=v;else resume=v;return this;}
    }''',
    'android.content.Context': '''public class Context {
        public int ducks,strength;public String events=""; public android.os.Binder owner;
        public void sendBroadcast(Intent i,String permission){
            assert permission.equals("dev.fio.livi.NYAN_CONTROL");
            if(i.duck){
                assert i.owner!=null && i.attenuation>0;ducks++;strength=i.attenuation;
                if(i.begin){assert owner==null;owner=i.owner;}
                else{assert owner==i.owner;owner=null;}
                return;
            }
            events+=i.begin?"P":i.resume?"R":"X";
        }
        public android.media.AudioManager audio=new android.media.AudioManager();
        public <T>T getSystemService(Class<T> type){return type.cast(audio);}
    }''',
    'android.util.Log': 'public class Log {public static int w(String t,String s){return 0;}public static int i(String t,String s){return 0;}}',
    'android.os.SystemClock': '''public class SystemClock {
        public static Runnable during;
        public static long now;
        public static long elapsedRealtime(){return now;}
        public static void sleep(long ms){if(ms==8 || ms==25){now+=ms;if(ms==25 && during!=null)during.run();return;}assert ms==200;if(during!=null)during.run();}
    }''',
    'android.media.MediaPlayer': '''public class MediaPlayer {
        public static int opens,starts,releases; public static float gain;
        public MediaPlayer(){opens++;}
        public void setAudioAttributes(AudioAttributes a){}
        public void setDataSource(String path){}
        public void prepare(){}
        public void setVolume(float l,float r){assert l==r;gain=l;}
        public static Runnable onStart;public void start(){starts++;if(onStart!=null)onStart.run();}
        public int getDuration(){return 10;}
        public boolean isPlaying(){return false;}
        public void release(){releases++;}
    }''',
    'android.media.AudioManager': '''public class AudioManager {
        public static final int MODE_NORMAL=0,AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK=3,AUDIOFOCUS_GAIN_TRANSIENT=2,AUDIOFOCUS_REQUEST_GRANTED=1;
        public int mode,requests;public boolean sco,deny;public AudioFocusRequest last;
        public int getMode(){return mode;}
        public boolean isBluetoothScoOn(){return sco;}
        public int requestAudioFocus(AudioFocusRequest f){requests++;last=f;return deny?0:1;}
        public void abandonAudioFocusRequest(AudioFocusRequest f){assert f==last;last=null;}
    }''',
    'android.media.AudioAttributes': '''public class AudioAttributes { public int usage;
        public static final int USAGE_ASSISTANCE_ACCESSIBILITY=11,USAGE_ASSISTANCE_NAVIGATION_GUIDANCE=12,USAGE_ASSISTANT=16,CONTENT_TYPE_SPEECH=1;
        public static class Builder {
            public Builder setUsage(int usage){assert usage==16 || usage==12;attr.usage=usage;return this;}
            public Builder setContentType(int content){assert content==1;return this;}
            AudioAttributes attr=new AudioAttributes();public AudioAttributes build(){return attr;}
        }
    }''',
    'android.media.AudioFocusRequest': '''public class AudioFocusRequest {
        public java.util.function.IntConsumer listener;
        public static class Builder {
            AudioFocusRequest request=new AudioFocusRequest();
            int gain; public Builder(int gain){this.gain=gain;}
            public Builder setAudioAttributes(AudioAttributes a){assert (gain==2 && a.usage==16)||(gain==3 && a.usage==12);return this;}
            public Builder setOnAudioFocusChangeListener(java.util.function.IntConsumer f){request.listener=f;return this;}
            public AudioFocusRequest build(){return request;}
        }
    }''',
    'android.media.AudioRecord': '''public class AudioRecord {
        public static final int STATE_INITIALIZED=1,RECORDSTATE_RECORDING=3,READ_NON_BLOCKING=1;
        public static int opens,starts,failures,reads,releases,stops;
        public static boolean frames,zero,fast,stall,both;
        public static int lastSource,lastMask,left=96,right=96,chunk=1024,unsupported;
        private int channels;
        private final int input;
        private boolean running;
        public static int getMinBufferSize(int rate,int channels,int encoding){return channels==12 && unsupported==1?-2:4096;}
        public AudioRecord(int source,int rate,int channels,int encoding,int size){assert opens==releases;
            if(channels==12 && unsupported==2)throw new IllegalArgumentException();
            this.channels=channels==12?2:1;lastMask=channels;opens++;lastSource=input=source;}
        public void startRecording(){starts++;running=failures--<=0 && !(unsupported==5 && input==1);}
        public int getState(){return (channels==2 && unsupported==3 || input==1 && unsupported==4)?0:1;}
        public int getRecordingState(){return running?3:1;}
        public int read(short[] frame,int offset,int size,int mode){
            reads++;if(!frames)return -1;
            if(stall && (both || input==1))return 0;
            size=Math.min(chunk,size);
            if(offset==0 && (!fast || (!both && input!=1)))android.os.SystemClock.now+=32;
            for(int i=offset;i<offset+size;i++)frame[i]=(short)(zero && (both || input==1)?0:(i%channels==0?left:right));
            return size;
        }
        public void stop(){stops++;running=false;}
        public void release(){assert !running;releases++;}
    }''',
    'dev.univ.nyanplay.AudioTest': '''import android.media.*;
    import android.os.SystemClock;
    class BluetoothEqService {
        static boolean ducked;
        static int strength;static void voiceDuck(int n){assert (n>0)!=ducked;ducked=n>0;strength=n;}
    }
    class HfpGainService {
        static boolean enabled=true;
        static boolean boost(android.content.Context c){return enabled;}
    }
    class HfpDsp {
 static int choice(android.content.Context c){return 0;} static boolean pending(android.content.Context c){return false;}
        static void update(android.content.Context c,boolean active,java.util.function.BooleanSupplier valid){}
    }
    class ReceiverInstaller {static boolean ready=true;}
    class VoiceService {
        static int level=100,duck=75,voice,ping;
        static int VR_MIN=3,VR_MAX=20;
        static String volumeNotice="";
        static int volume(android.content.Context c){return level;}
        static int duckPercent(android.content.Context c){return duck;}
        static int outputLevel(android.content.Context c,boolean signal){return signal?ping:voice;}
    }
    class CarServiceAdapter extends android.car.media.CarAudioManager {
        static volatile CarServiceAdapter active;
        static volatile java.util.concurrent.CountDownLatch gate;
        static java.util.concurrent.CountDownLatch entering,closed;
        static int opens,closes;
        int now=8,reads,lookups,max=20;
        long gen=1;
        boolean denied,ignore,failAfterWrite,wrong,disconnect;
        String writes="";
        static CarServiceAdapter open(android.content.Context app,Object listener){
            opens++;
            if(gate!=null){
                entering.countDown();
                try{gate.await();}catch(InterruptedException e){throw new AssertionError(e);}
            }
            return active=new CarServiceAdapter();
        }
        void close(){closes++;if(closed!=null)closed.countDown();}
        boolean isConnected(){return true;}
        long generation(){return gen;}
        <T>T manager(String name,Class<T> cls){assert name.equals("audio");lookups++;return cls.cast(this);}
        public int getVolumeGroupIdForUsage(int u){assert u==16;return 7;}
        public int[] getUsagesForVolumeGroupId(int id){assert id==7;return wrong?new int[]{16,1}:new int[]{16,11};}
        public int getGroupMinVolume(int id){return 3;}
        public int getGroupMaxVolume(int id){return max;}
        public int getGroupVolume(int id){assert id==7;reads++;if(disconnect)gen++;if(denied)throw new SecurityException();return now;}
        public void setGroupVolume(int id,int n,int flags){
            assert id==7 && flags==0;writes+=" "+n;
            if(ignore)return;
            now=n;
            if(failAfterWrite){failAfterWrite=false;throw new IllegalStateException();}
        }
        public void setEqMode(int n){throw new AssertionError();}
        public void setEqBandFreq(int n,float v){throw new AssertionError();}
        public int getEqMode(){throw new AssertionError();}
        public float getEqBandFreq(int n){throw new AssertionError();}
    }
    class VoiceEngine {java.io.File[] feedback(String s){return new java.io.File[]{new java.io.File(s)};}}
    class VoiceAsr {
        int count;java.util.function.IntPredicate speech;
        void reset(){count=0;}
        void split(){}
        float vad(short[] frame,boolean second){return vad(frame);}
        float vad(short[] frame){return speech.test(count++)?1:0;}
    }
    public class AudioTest {
        public static void main(String[] args)throws Exception{
            android.content.Context c=new android.content.Context();
            AudioManager m=c.audio;
            boolean[] valid={true};
            VoiceAudio audio=new VoiceAudio(c,()->valid[0]=false,false);
            audio.play(new java.io.File("signal"),()->true);
            assert android.media.MediaPlayer.gain==1f;
            VoiceService.level=35;
            assert audio.speak(new VoiceEngine(),"reply",()->true);
            assert android.media.MediaPlayer.gain==.35f;
            audio.play(new java.io.File("signal"),()->false);
            VoiceService.level=0;
            assert !audio.speak(new VoiceEngine(),"reply",()->true);
            audio.play(new java.io.File("signal"),()->true);
            assert android.media.MediaPlayer.opens==2 && android.media.MediaPlayer.starts==2 && android.media.MediaPlayer.releases==2;
            VoiceService.level=100;
            m.mode=2;assert audio.request()!=null;
            m.mode=0;m.sco=true;assert audio.request()!=null && m.requests==0;
            m.sco=false;m.deny=true;assert VoiceAudio.DENIED.equals(audio.request());
            assert !BluetoothEqService.ducked;
            m.deny=false;assert audio.request()==null && BluetoothEqService.ducked && c.owner!=null;
            for(String scenario:new String[]{"retry","busy","single","sco","cancel"}){
                AudioRecord.failures=scenario.equals("busy")?3:scenario.equals("single")?2:1;
                int starts=AudioRecord.starts;
                SystemClock.during=()->{
                    assert AudioRecord.opens==AudioRecord.releases;
                    if(scenario.equals("sco"))m.sco=true;
                    if(scenario.equals("cancel"))m.last.listener.accept(-1);
                };
                try{
                    assert new VoiceAudio(c,()->{},false).record(()->new VoiceAsr(),()->{assert scenario.equals("retry");},v->{},()->valid[0],true,!scenario.equals("single"))==null;
                    assert scenario.equals("cancel");
                }catch(java.io.IOException expected){assert !scenario.equals("cancel");}
                assert AudioRecord.starts-starts==(scenario.equals("busy")?3:scenario.equals("retry")||scenario.equals("single")?2:1);
                assert AudioRecord.opens==AudioRecord.releases;
                m.sco=false;
            }
            assert AudioRecord.lastMask==16 && AudioRecord.lastSource==1;
            audio.retryInput();
            assert AudioRecord.reads==1 && AudioRecord.stops==1 && !valid[0];
            valid[0]=true;
            AudioRecord.frames=true;
            VoiceAsr asr=new VoiceAsr();
            asr.speech=i->i<4 || i==39 || (i>=120 && i<155);
            SystemClock.now=1234;audio.pressed=SystemClock.now;
            short[] full=audio.record(()->asr,()->{},v->{},()->true,true,false);
            assert asr.count==185 && full.length==163*512;
            assert audio.signal().contains("первый PCM VR за 32 мс"):audio.signal();
            AudioRecord.unsupported=5;
            SystemClock.during=null;
            for(boolean resident:new boolean[]{false,true}){
                VoiceAudio fallback=new VoiceAudio(c,()->{},false);
                int initial=AudioRecord.starts;
                assert fallback.record(()->asr,()->{},v->{},()->true,true,resident)!=null;
                assert AudioRecord.lastSource==6 && AudioRecord.starts==initial+(resident?3:2);
                assert AudioRecord.opens==AudioRecord.releases;
            }
            AudioRecord.unsupported=0;
            VoiceAudio switched=new VoiceAudio(c,()->{},false);
            switched.pressed=SystemClock.now;
            assert switched.record(()->asr,()->{},v->{},()->true,true,false)!=null;
            switched.retryInput();
            assert switched.record(()->asr,()->{},v->{},()->true,true,false)!=null;
            assert switched.signal().startsWith("VR") && switched.signal().contains("первый PCM MIC за");
            int[] polls={0};
            short[] delayed=audio.record(()->++polls[0]<65?null:asr,()->{},v->{},()->true,true,false);
            assert polls[0]==65 && asr.count==185 && java.util.Arrays.equals(full,delayed);
            asr.speech=i->i<4;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false).length==12*512 && asr.count==250;
            assert audio.record(()->asr,()->{},v->{},()->true,false,false).length==12*512 && asr.count==34;
            asr.speech=i->i>=32 && i<36;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)!=null && asr.count==250;
            asr.speech=i->(i>=32 && i<36) || (i>=125 && i<160);
            assert audio.record(()->asr,()->{},v->{},()->true,true,false).length==(168-22)*512 && asr.count==190;
            asr.speech=i->i>=32 && i<45;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)!=null && asr.count==250;
            assert audio.record(()->asr,()->{},v->{},()->true,false,false)!=null && asr.count==75;
            asr.speech=i->(i>=32 && i<45) || (i>=125 && i<160);
            assert audio.record(()->asr,()->{},v->{},()->true,true,false).length==(168-22)*512 && asr.count==190;
            asr.speech=i->i<22 || i>=62 && i<80;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false).length==88*512 && asr.count==110;
            asr.speech=i->i>=219 && i<250;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)!=null && asr.count==280;
            asr.speech=i->i>=249 && i<270;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)!=null && asr.count==300;
            asr.speech=i->false;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)==null && asr.count==250;
            asr.speech=i->true;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)==null && asr.count==937;
            assert audio.inputError().contains("время");
            assert AudioRecord.opens==AudioRecord.releases;
            asr.speech=i->i>=16 && i<40;
            for(int i=0;i<3;i++){
                AudioRecord.zero=i==0;AudioRecord.fast=i==1;AudioRecord.stall=i==2;AudioRecord.both=false;
                int opened=AudioRecord.opens;
                VoiceAudio test=new VoiceAudio(c,()->{},false);
                asr.speech=j->!AudioRecord.zero && j>=16 && j<40;
                assert test.record(()->asr,()->{},v->{},()->true,true,false)==null;
                assert AudioRecord.opens==opened+1 && AudioRecord.opens==AudioRecord.releases;
                assert test.inputError()!=null;
                test.retryInput();
                asr.speech=j->j>=16 && j<40;
                short[] recovered=test.record(()->asr,()->{},v->{assert v>0.1f;},()->true,true,false);
                assert recovered!=null && recovered[0]==192 && AudioRecord.lastMask==12 && AudioRecord.lastSource==6:"no valid microphone recovery";
                assert AudioRecord.opens==opened+2 && AudioRecord.opens==AudioRecord.releases;
                assert test.inputError()==null;
                AudioRecord.both=true;
                assert test.record(()->asr,()->{},v->{},()->true,true,false)==null;
                assert test.inputError()!=null && AudioRecord.opens==opened+3;
                assert AudioRecord.opens==AudioRecord.releases;
            }
            AudioRecord.stall=AudioRecord.both=false;
            AudioRecord.left=30000;AudioRecord.right=96;AudioRecord.chunk=151;
            VoiceAsr directional=new VoiceAsr(){
                float vad(short[] frame){
                    assert frame[0]==frame[511];
                    return frame[0]==192 && count++<18?1:0;
                }
            };
            short[] right=audio.record(()->directional,()->{},v->{},()->true,true,false);
            assert AudioRecord.lastMask==12 && right!=null && right[0]==192;
            assert audio.signal().equals("VR R · -51 дБFS · первый PCM VR за 32 мс"):audio.signal();
            VoiceAsr alternating=new VoiceAsr(){
                float vad(short[] frame){return count++%2;}
                float vad(short[] frame,boolean second){return count%2;}
            };
            assert audio.record(()->alternating,()->{},v->{},()->true,true,false)==null;
            assert alternating.count==251:alternating.count;
            AudioRecord.left=96;AudioRecord.right=-96;
            // Keep the whole command, including an early negation. Neither channel
            // may contribute only a suffix, even if it is louder at the end.
            for(int i=0;i<5;i++){
                final int mode=i;
                VoiceAsr dropout=new VoiceAsr(){
                    int otherCount;
                    float vad(short[] frame){
                        int n=count++;
                        if(mode==1)return n<80?1:0;
                        if(mode==2)return n<80 && (n<28 || n>=44)?1:0;
                        return n<32?1:0;
                    }
                    float vad(short[] frame,boolean second){
                        int n=otherCount++;
                        if(mode==1)return n<32?1:0;
                        if(mode==3)return n>=25 && n<80?1:0;
                        return n<80?1:0;
                    }
                };
                short[] phrase=audio.record(()->dropout,()->{},v->{},()->true,i!=4,false);
                if(mode==3){assert phrase==null:"unsafe fragment";continue;}
                assert phrase!=null && phrase.length==88*512:"lost ending "+i;
                for(short sample:phrase)assert sample==(i==1?192:-192):"spliced channels";
            }
            assert audio.record(()->directional,()->{},v->{},()->true,true,false)[0]==192;
            for(boolean mirror:new boolean[]{false,true}){
                VoiceAsr late=new VoiceAsr(){
                    float vad(short[] frame){return score(count++,mirror);}
                    float vad(short[] frame,boolean second){return score(count-1,!mirror);}
                    float score(int i,boolean tail){
                        return tail?(i>=250 && i<342?1:0):(i>=244 && i<280?1:0);
                    }
                };
                short[] crossing=audio.record(()->late,()->{},v->{},()->true,true,false);
                assert crossing==null || crossing.length>=98*512:"lost tail near wait limit";
            }
            AudioRecord.right=AudioRecord.left=-32768;
            assert audio.record(()->asr,()->{},v->{},()->true,true,false)[0]==-32768;
            AudioRecord.right=AudioRecord.left=96;
            VoiceAsr lead=new VoiceAsr(){
                float vad(short[] frame){
                    if(count==0)assert frame[0]==96:"quiet lead-in was boosted";
                    return count++<20?1:0;
                }
            };
            int[] frames={0};
            short[] phrase=audio.record(()->lead,()->{},v->{
                if(++frames[0]==VoiceAsrEndpoint.PRE_ROLL/512)AudioRecord.left=AudioRecord.right=8000;
            },()->true,true,false);
            assert phrase[0]==96 && phrase[512*10]==8000 && frames[0]==94;
            AudioRecord.left=AudioRecord.right=96;
            for(int i=1;i<=3;i++){
                AudioRecord.unsupported=i;
                assert audio.record(()->asr,()->{},v->{},()->true,true,false)[0]==192;
                assert AudioRecord.lastMask==16;
            }
            assert AudioRecord.opens==AudioRecord.releases;
            HfpGainService.enabled=false;
            VoiceAudio off=new VoiceAudio(c,()->{},false);
            VoiceAsr raw=new VoiceAsr(){
                float vad(short[] frame){assert frame[0]==96;return count++<20?1:0;}
            };
            assert off.record(()->raw,()->{},v->{},()->true,true,false)[0]==96;
            AudioRecord.unsupported=4;
            assert off.record(()->raw,()->{},v->{},()->true,true,false)!=null;
            assert AudioRecord.lastSource==6 && AudioRecord.lastMask==12;
            AudioRecord.unsupported=0;
            AudioRecord.left=32767;AudioRecord.right=96;
            int[] updates={0};
            new MicMeter(c,true,(l,r,clip,end)->{
                if(end!=null){assert end.contains("связью");return;}
                assert l==0 && r==-51 && clip;
                updates[0]++;
                MicSession.bluetooth(true);
            }).run();
            assert updates[0]==1 && AudioRecord.opens==AudioRecord.releases;
            MicSession.bluetooth(false);
            new MicMeter(c,false,(l,r,clip,end)->{
                if(end!=null){assert end.contains("связью");return;}
                assert r==null && AudioRecord.lastSource==1;
                MicSession.bluetooth(true);
            }).run();
            int openings=AudioRecord.opens;
            new MicMeter(c,true,(l,r,clip,end)->{assert end.contains("разговор");}).run();
            MicSession.bluetooth(false);
            MicSession session=MicSession.claim(c,()->{});
            new MicMeter(c,true,(l,r,clip,end)->{assert end.contains("помощником");}).run();
            assert AudioRecord.opens==openings;
            session.close();
            AudioRecord.both=true;AudioRecord.stall=true;
            SystemClock.during=()->m.sco=true;
            long stamp=SystemClock.now;
            new MicMeter(c,true,(l,r,clip,end)->{assert end.contains("связью");}).run();
            assert SystemClock.now-stamp<=125 && AudioRecord.opens==AudioRecord.releases;
            m.sco=false;
            assert !MicSession.active();
            audio.release();assert m.last==null && !BluetoothEqService.ducked && c.owner==null;
            assert c.strength==75 && c.ducks==2 && CarServiceAdapter.opens==0;
            VoiceService.duck=0;
            VoiceAudio unchanged=new VoiceAudio(c,()->{},false);
            assert unchanged.request()==null;
            unchanged.release();assert c.ducks==2 && !BluetoothEqService.ducked;
            VoiceService.duck=41;VoiceService.voice=13;VoiceService.ping=5;VoiceService.level=35;
            VoiceAudio fixed=new VoiceAudio(c,()->{},false);
            assert fixed.request()==null && c.strength==41 && BluetoothEqService.strength==41;
            java.util.concurrent.ForkJoinPool.commonPool().awaitQuiescence(3,java.util.concurrent.TimeUnit.SECONDS);
            CarServiceAdapter a=CarServiceAdapter.active;
            java.io.File ping=new java.io.File("signal");
            assert a.reads==0;
            fixed.play(ping,()->false);assert a.reads==0;
            int starts=MediaPlayer.starts;
            MediaPlayer.onStart=()->{assert a.now==13 && MediaPlayer.gain==1f;};
            assert fixed.speak(new VoiceEngine(),"first\\nsecond",()->true);
            assert a.now==8 && a.writes.equals(" 13 8") && a.reads==4 && MediaPlayer.starts==starts+2;
            MediaPlayer.onStart=()->{assert a.now==5;};
            fixed.play(ping,()->true);
            assert a.now==8 && a.writes.equals(" 13 8 5 8") && a.lookups==1;
            a.now=5;a.writes="";a.reads=0;
            for(int i=0;i<1000;i++)fixed.play(ping,()->true);
            assert a.writes.isEmpty() && a.lookups==1 && a.reads==1000;
            a.now=8;
            MediaPlayer.onStart=()->{valid[0]=false;};valid[0]=true;
            fixed.play(ping,()->valid[0]);assert a.now==8;
            MediaPlayer.onStart=()->{throw new IllegalArgumentException();};
            try{fixed.play(ping,()->true);throw new AssertionError();}catch(IllegalArgumentException ok){}
            assert a.now==8 && MediaPlayer.opens==MediaPlayer.releases;
            MediaPlayer.onStart=()->a.now=12;
            fixed.play(ping,()->true);assert a.now==12;
            MediaPlayer.onStart=null;
            a.disconnect=true;a.writes="";
            fixed.play(ping,()->true);assert MediaPlayer.gain==.35f && a.writes.isEmpty() && !VoiceService.volumeNotice.isEmpty();
            a.disconnect=false;a.denied=true;a.writes="";
            fixed.play(ping,()->true);assert MediaPlayer.gain==.35f && a.writes.isEmpty();
            a.denied=false;a.ignore=true;
            fixed.play(ping,()->true);assert MediaPlayer.gain==.35f && a.now==12 && a.writes.equals(" 5");
            a.ignore=false;a.failAfterWrite=true;
            fixed.play(ping,()->true);assert a.now==12 && MediaPlayer.gain==.35f;
            MediaPlayer.onStart=()->a.gen++;
            fixed.play(ping,()->true);assert a.now==5 && VoiceService.volumeNotice.contains("возврат");
            MediaPlayer.onStart=null;
            fixed.play(ping,()->true);assert VoiceService.volumeNotice.contains("возврат");
            a.gen++;a.wrong=true;a.writes="";
            fixed.play(ping,()->true);assert a.writes.isEmpty() && MediaPlayer.gain==.35f;
            a.wrong=false;a.max=35;
            fixed.play(ping,()->true);assert a.writes.isEmpty() && MediaPlayer.gain==.35f;
            a.max=20;a.now=8;
            MediaPlayer.onStart=()->a.ignore=true;
            fixed.play(ping,()->true);assert a.now==5 && VoiceService.volumeNotice.contains("возврат");
            MediaPlayer.onStart=null;
            fixed.release();fixed.release();
            assert CarServiceAdapter.opens==1 && CarServiceAdapter.closes==1 && c.ducks==4;
            CarServiceAdapter.gate=new java.util.concurrent.CountDownLatch(1);
            CarServiceAdapter.entering=new java.util.concurrent.CountDownLatch(1);
            CarServiceAdapter.closed=new java.util.concurrent.CountDownLatch(1);
            VoiceService.duck=0;
            VoiceAudio openingAudio=new VoiceAudio(c,()->{},false);
            assert openingAudio.request()==null;
            assert CarServiceAdapter.entering.await(3,java.util.concurrent.TimeUnit.SECONDS);
            openingAudio.play(ping,()->true);assert MediaPlayer.gain==.35f;
            openingAudio.release();
            CarServiceAdapter.gate.countDown();
            assert CarServiceAdapter.closed.await(3,java.util.concurrent.TimeUnit.SECONDS);
            assert CarServiceAdapter.closes==2 && CarServiceAdapter.active.reads==0;
            VoiceService.voice=0;VoiceService.ping=0;VoiceService.duck=75;
            ReceiverInstaller.ready=false;
            VoiceAudio legacy=new VoiceAudio(c,()->{},true);
            assert legacy.request()==null;
            ReceiverInstaller.ready=true;
            legacy.release();assert c.events.isEmpty() && m.last==null;
            VoiceAudio pause=new VoiceAudio(c,()->{},true);
            assert pause.request()==null && !BluetoothEqService.ducked;
            pause.release();assert m.last==null && c.events.equals("PR");
            VoiceAudio interrupted=new VoiceAudio(c,()->{},true);
            assert interrupted.request()==null;
            m.last.listener.accept(-2);interrupted.release();
            assert c.events.equals("PRPX");
            System.out.println("OK assistant focus, SCO, cancellation and bounded recorder retry before first sample");
        }
    }''',
}

with TemporaryDirectory() as work:
    for name, body in stubs.items():
        package, cls = name.rsplit('.', 1)
        Path(work, cls+'.java').write_text('package '+package+';\n'+body)
    jar = '../../carplay-test/build/android-9/android.jar'
    subprocess.run(['javac', '-cp', jar, '-d', work, 'VoiceAudio.java','VoiceOutput.java','compile-only/car/CarAudioManager.java', 'VoiceAsrEndpoint.java', 'MicInput.java','MicSession.java','MicMeter.java', *Path(work).glob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', work+':'+jar, 'dev.univ.nyanplay.AudioTest'], check=True)
