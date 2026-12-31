"""Run VoiceAudio against deterministic focus, call and recorder state changes."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

stubs = {
    'android.content.Context': '''public class Context {
        public android.media.AudioManager audio=new android.media.AudioManager();
        public <T>T getSystemService(Class<T> type){return type.cast(audio);}
    }''',
    'android.util.Log': 'public class Log {public static int i(String t,String s){return 0;}}',
    'android.os.SystemClock': '''public class SystemClock {
        public static Runnable during;
        public static long elapsedRealtime(){return 0;}
        public static void sleep(long ms){assert ms==200;if(during!=null)during.run();}
    }''',
    'android.media.AudioManager': '''public class AudioManager {
        public static final int MODE_NORMAL=0,AUDIOFOCUS_GAIN_TRANSIENT=2,AUDIOFOCUS_REQUEST_GRANTED=1;
        public int mode,requests;public boolean sco,deny;public AudioFocusRequest last;
        public int getMode(){return mode;}
        public boolean isBluetoothScoOn(){return sco;}
        public int requestAudioFocus(AudioFocusRequest f){requests++;last=f;return deny?0:1;}
        public void abandonAudioFocusRequest(AudioFocusRequest f){assert f==last;last=null;}
    }''',
    'android.media.AudioAttributes': '''public class AudioAttributes {
        public static final int USAGE_ASSISTANT=16,CONTENT_TYPE_SPEECH=1;
        public static class Builder {
            public Builder setUsage(int usage){assert usage==16;return this;}
            public Builder setContentType(int content){assert content==1;return this;}
            public AudioAttributes build(){return new AudioAttributes();}
        }
    }''',
    'android.media.AudioFocusRequest': '''public class AudioFocusRequest {
        public java.util.function.IntConsumer listener;
        public static class Builder {
            AudioFocusRequest request=new AudioFocusRequest();
            public Builder(int gain){assert gain==2;}
            public Builder setAudioAttributes(AudioAttributes a){assert a!=null;return this;}
            public Builder setOnAudioFocusChangeListener(java.util.function.IntConsumer f){request.listener=f;return this;}
            public AudioFocusRequest build(){return request;}
        }
    }''',
    'android.media.AudioRecord': '''public class AudioRecord {
        public static final int RECORDSTATE_RECORDING=3,READ_NON_BLOCKING=1;
        public static int opens,starts,failures,reads,releases,stops;
        private boolean running;
        public static int getMinBufferSize(int rate,int channels,int encoding){return 4096;}
        public AudioRecord(int source,int rate,int channels,int encoding,int size){opens++;}
        public void startRecording(){starts++;running=failures--<=0;}
        public int getRecordingState(){return running?3:1;}
        public int read(short[] frame,int offset,int size,int mode){reads++;return -1;}
        public void stop(){stops++;running=false;}
        public void release(){assert !running;releases++;}
    }''',
    'dev.univ.nyanplay.AudioTest': '''import android.media.*;
    import android.os.SystemClock;
    class VoiceEngine {java.io.File[] feedback(String s){return null;}}
    class VoiceAsr {void reset(){}float vad(short[] frame){return 0;}}
    public class AudioTest {
        public static void main(String[] args)throws Exception{
            android.content.Context c=new android.content.Context();
            AudioManager m=c.audio;
            boolean[] valid={true};
            VoiceAudio audio=new VoiceAudio(c,()->valid[0]=false);
            m.mode=2;assert audio.request()!=null;
            m.mode=0;m.sco=true;assert audio.request()!=null && m.requests==0;
            m.sco=false;m.deny=true;assert VoiceAudio.DENIED.equals(audio.request());
            m.deny=false;assert audio.request()==null;
            for(String scenario:new String[]{"retry","busy","single","sco","cancel"}){
                AudioRecord.failures=scenario.equals("busy")?2:1;
                int starts=AudioRecord.starts;
                SystemClock.during=()->{
                    assert AudioRecord.opens==AudioRecord.releases;
                    if(scenario.equals("sco"))m.sco=true;
                    if(scenario.equals("cancel"))m.last.listener.accept(-1);
                };
                try{
                    assert audio.record(new VoiceAsr(),v->{},()->valid[0],!scenario.equals("single"))==null;
                    assert scenario.equals("cancel");
                }catch(java.io.IOException expected){assert !scenario.equals("cancel");}
                assert AudioRecord.starts-starts==(scenario.equals("retry")||scenario.equals("busy")?2:1);
                assert AudioRecord.opens==AudioRecord.releases;
                m.sco=false;
            }
            assert AudioRecord.reads==1 && AudioRecord.stops==1 && !valid[0];
            audio.release();assert m.last==null;
            System.out.println("OK assistant focus, SCO, cancellation and bounded recorder retry before first sample");
        }
    }''',
}

with TemporaryDirectory() as work:
    for name, body in stubs.items():
        package, cls = name.rsplit('.', 1)
        Path(work, cls+'.java').write_text('package '+package+';\n'+body)
    jar = '../../carplay-test/build/android-9/android.jar'
    subprocess.run(['javac', '-cp', jar, '-d', work, 'VoiceAudio.java', *Path(work).glob('*.java')], check=True)
    subprocess.run(['java', '-ea', '-cp', work+':'+jar, 'dev.univ.nyanplay.AudioTest'], check=True)
