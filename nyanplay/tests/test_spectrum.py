"""Run production spectrum aggregation and worker scheduling with synthetic Android callbacks."""
from pathlib import Path
import tempfile,subprocess
service=Path('BluetoothEqService.java').read_text()
bridge=service[service.index('    private final SpectrumTap spectrum='):service.index('    private final HandlerThread thread=')]
assert service.index('spectrum.close();',service.index('private void check(int token')) < service.index('binding.attach(')
assert 'finally{service.spectrum.afterInspection();updateSpectrum();}' in service
files={
'android/util/Log.java':'''package android.util;
public class Log { public static int w(String tag,String reason){return 0;} }''',
'android/media/audiofx/Visualizer.java':'''package android.media.audiofx;
public class Visualizer {
 public static final int SUCCESS=0,SCALING_MODE_NORMALIZED=0;
 public static int opens,closes,reads,session,rate=44100000;
 public static boolean busy,denied,broken;
 public static byte[] signal=new byte[1024];
 public Visualizer(int id){assert id>0;if(denied)throw new SecurityException();opens++;session=id;}
 public static int[] getCaptureSizeRange(){return new int[]{128,1024};}
 public int getSamplingRate(){return rate;}
 public int setCaptureSize(int n){assert n==1024;return 0;}
 public int setScalingMode(int mode){assert mode==0;return 0;}
 public boolean getEnabled(){return busy;}
 public int setEnabled(boolean on){assert on && !busy;return 0;}
 public int getFft(byte[] fft){reads++;System.arraycopy(signal,0,fft,0,signal.length);return broken?-1:0;}
 public void release(){closes++;}
}''',
'BluetoothEqService.java':'''package dev.univ.nyanplay;
import java.util.ArrayDeque;
import java.util.Arrays;
import static android.media.audiofx.Visualizer.*;
class PlaybackState { static final int STATE_PAUSED=2,STATE_STOPPED=1; }
class Queue extends ArrayDeque<Runnable>{
 boolean post(Runnable r){return add(r);}
 void run(){int n=0;while(!isEmpty()){assert ++n<15;remove().run();}}
}
class BluetoothEqService {
 static BluetoothEqService instance;
 enum Status { READY,CONFLICT }
 static Status connection=Status.READY;
 static boolean delayedByRace(){return instance.racing;}
 final Queue worker=new Queue(),results=new Queue();
 int generation=1,boundToken=1,playback=3,mediaLevel=6;
 boolean racing,automatic=true;
 int key=45,delivered;
 boolean current(int t){return generation==t && this==instance;}
 BluetoothEqService binding=this;
 int sessionId(){return key;}
 ProEq actual=ProEq.Profile.PURR.eq.compensated(8);
 ProEq applied(){return actual;}
 boolean protectedBands(){return true;}
'''+bridge+'''
 void accept(SpectrumTap.Result s){assert s==SpectrumTap.Result.DATA;delivered++;}
 void test(){
  instance=this;
  SpectrumTap.Frame f=new SpectrumTap.Frame();
  SpectrumPlot plot=new SpectrumPlot();
  signal[0]=100;signal[1]=-120;signal[2]=6;signal[3]=-8;signal[4]=-10;
  signal[46]=5;signal[47]=12;signal[48]=-10;signal[372]=20;
  spectrumFrame(f,this::accept);worker.run();results.run();
  assert delivered==1 && opens==1 && session==45 && !f.joined;
  assert f.power[0]==100 && f.power[1]==100 && f.power[5]==269 && f.power[8]==400;
  assert f.power[2]==0 && f.power[9]==0;
  assert plot.accept(f) && plot.signal;
  int[] curve=ProEq.Profile.PURR.eq.steps();
  plot.prepare(curve,-1);
  assert plot.input(0)>0 && plot.input(2)==0 && plot.preview(2)==0;
  float initial=plot.preview(1),voice=plot.preview(5);
  assert plot.marker(1)==plot.input(1);
  curve[1]++;
  plot.prepare(curve,1);
  assert plot.marker(1)==initial && Math.abs(plot.preview(1)-initial-.5f/54)<.00001;
  curve[1]+=11;
  plot.prepare(curve,1);
  assert Math.abs(plot.preview(1)-initial-6f/54)<.00001 && plot.preview(5)==voice;
  curve[1]=24;
  plot.prepare(curve,1);
  assert Math.abs(plot.preview(1)-initial-7f/54)<.00001;
  plot.prepare(curve,-1);
  assert plot.preview(1)==initial && plot.marker(1)==plot.input(1);
  f.override=true;plot.accept(f);plot.prepare(curve,1);assert plot.preview(1)==initial;
  f.override=false;f.protectedBands=false;f.lift=0;f.applied=ProEq.Profile.PURR.eq;
  plot.accept(f);plot.prepare(curve,1);
  assert plot.preview(5)<voice;
  actual=ProEq.Profile.FLAT.eq;
  spectrumFrame(f,this::accept);worker.run();results.run();plot.accept(f);
  curve=actual.steps();plot.prepare(curve,-1);
  float dry=plot.preview(1);
  curve[1]=2;plot.prepare(curve,1);
  float drag=plot.preview(1);
  assert Math.abs(drag-dry-5f/54)<.00001;
  plot.prepare(curve,-1);assert plot.preview(1)==dry;
  actual=new ProEq(curve).compensated(8);
  spectrumFrame(f,this::accept);worker.run();results.run();plot.accept(f);
  plot.prepare(curve,-1);assert plot.preview(1)==drag;
  for(int n=0;n<1000;n++){spectrumFrame(f,this::accept);worker.run();results.run();assert !plot.accept(f);}
  assert opens==1 && reads==1003;
  Arrays.fill(signal,(byte)0);
  for(int i=0;i<32;i++){spectrumFrame(f,this::accept);worker.run();results.run();plot.accept(f);}
  plot.prepare(curve,1);assert plot.input(0)==0 && plot.preview(1)==0 && !plot.signal;
  spectrum.beforeInspection();spectrum.beforeInspection();
  assert closes==1 && spectrum.read(45,f)==SpectrumTap.Result.WAIT;
  spectrum.afterInspection();assert spectrum.read(45,f)==SpectrumTap.Result.WAIT;
  rate=48000000;signal[2]=10;spectrum.afterInspection();
  assert spectrum.read(45,f)==SpectrumTap.Result.DATA && f.joined && f.power[1]==100;
  assert spectrum.read(99,f)==SpectrumTap.Result.DATA && session==99 && closes==2;
  assert spectrum.read(0,f)==SpectrumTap.Result.WAIT && opens==closes;
  busy=true;assert spectrum.read(99,f)==SpectrumTap.Result.FAILED && opens==closes;
  busy=false;denied=true;assert spectrum.read(99,f)==SpectrumTap.Result.FAILED && opens==closes;
  denied=false;broken=true;assert spectrum.read(99,f)==SpectrumTap.Result.FAILED && opens==closes;
  broken=false;
  int previous=delivered;
  int preReads=reads;
  assert musicSession()==key;
  spectrum.warm(key);
  int warmOpens=opens;
  for(int i=0;i<1000;i++)spectrum.warm(key);
  assert opens==warmOpens && reads==preReads;

  spectrumFrame(f,this::accept);worker.run();stopSpectrum(f);results.run();worker.run();
  assert delivered==previous && opens==warmOpens && opens==closes+1;
  spectrumFrame(new SpectrumTap.Frame(),this::accept);worker.run();results.run();
  assert opens==warmOpens && delivered==++previous;
  spectrum.close();assert opens==closes;
  int before=opens;
  f=new SpectrumTap.Frame();
  spectrumFrame(f,this::accept);stopSpectrum(f);worker.run();results.run();
  assert delivered==previous && opens==before;
  f=new SpectrumTap.Frame();
  spectrumFrame(f,v->{assert v==SpectrumTap.Result.WAIT;});generation++;worker.run();results.run();
  assert opens==before && activeMusic()==null && musicSession()==0;
  boundToken=generation;playback=2;assert activeMusic()==null;
  assert plot.clear() && !plot.clear();
  playback=3;connection=Status.CONFLICT;monitorSession=49;monitorToken=generation;
  assert spectrumSource()==this && activeMusic()==null && musicSession()==0;
  analyzerBusy=true;
  spectrumFrame(f,r->{assert r==SpectrumTap.Result.WAIT;});worker.run();results.run();
  assert opens==before && spectrumBusy();
  analyzerBusy=false;
  for(int n=0;n<1000;n++){spectrumFrame(f,this::accept);worker.run();results.run();}
  assert opens==before+1 && session==49 && f.applied==null;
  plot.accept(f);plot.prepare(curve,1);
  assert plot.input(1)>0 && plot.input(1)==plot.preview(1) && !plot.processed();
  stopSpectrum(f);worker.run();assert opens==closes;
  generation++;assert spectrumSource()==null;
  System.out.println("OK spectrum: live bins, 1000 frames, compensation, drag, silence, race, stale, permission, diagnostics and release");
 }
 public static void main(String[] args){new BluetoothEqService().test();}
}'''
}
with tempfile.TemporaryDirectory() as work:
    for name,value in files.items():
        path=Path(work,name)
        path.parent.mkdir(parents=True,exist_ok=True)
        path.write_text(value)
    subprocess.run(['javac','-d',work,'ProEq.java','SpectrumTap.java','SpectrumPlot.java',
                    *[str(Path(work,p)) for p in files]],check=True)
    subprocess.run(['java','-ea','-cp',work,'dev.univ.nyanplay.BluetoothEqService'],check=True)
