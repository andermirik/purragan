"""Exercise the actual session coordinator without Android or a car."""
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

with TemporaryDirectory() as work:
    Path(work, 'Context.java').write_text('package android.content; public class Context {}')
    Path(work, 'SessionTest.java').write_text("""package dev.univ.nyanplay;
import android.content.Context;
import java.util.function.BooleanSupplier;
class HfpDsp {
 static int choice(android.content.Context c){return 0;} static boolean pending(android.content.Context c){return false;}
 static int writes;
 static boolean on;
 static Runnable during;
 static void update(Context c,boolean active,BooleanSupplier valid){
  if(during!=null){Runnable job=during;during=null;job.run();}
  if(valid.getAsBoolean() && active!=on){on=active;writes++;}
 }
}
public class SessionTest {
 static int lost;
 public static void main(String[] args){
  Context c=new Context();
  MicSession voice=MicSession.claim(c,()->lost++);
  assert voice!=null && MicSession.claim(c,()->{})==null;
  voice.prepare(()->true);
  assert HfpDsp.on;
  MicSession.bluetooth(true);
  assert lost==1 && !voice.current();
  assert MicSession.claim(c,()->{})==null;
  MicSession.sync(c,()->true);
  voice.close();
  assert HfpDsp.on && HfpDsp.writes==1;
  MicSession.bluetooth(false);
  MicSession meter=MicSession.claim(c,()->lost++);
  meter.prepare(()->true);
  MicSession.sync(c,()->true); // delayed HFP close
  voice.close();
  assert meter.current() && HfpDsp.on && HfpDsp.writes==1;
  meter.close();assert !HfpDsp.on && HfpDsp.writes==2;
  MicSession interrupted=MicSession.claim(c,()->lost++);
  HfpDsp.during=()->MicSession.bluetooth(true);
  interrupted.prepare(()->true);
  assert lost==2 && !interrupted.current() && !HfpDsp.on;
  MicSession.sync(c,()->true);
  MicSession.bluetooth(false);
  assert !interrupted.current();
  interrupted.close();
  assert !HfpDsp.on;
  System.out.println("OK mic session ownership, SCO handoff, delayed close, cancellation during bind");
 }
}
""")
    subprocess.run(['javac','-d',work,'MicSession.java',*Path(work).glob('*.java')],check=True)
    subprocess.run(['java','-ea','-cp',work,'dev.univ.nyanplay.SessionTest'],check=True)
