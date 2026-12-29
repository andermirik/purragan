"""Run production history decisions and scalar animation without Android rendering."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
panel = (root / 'SprintPanel.java').read_text()
load = panel[panel.index('    private void loadStanding()'):panel.index('\n    void open()')]
record = panel[panel.index('    private void recordSplits()'):panel.index('\n    private void refresh()')]
refresh = panel[panel.index('    private void refresh()'):panel.index('\n    private static String lc(')]
source = '''package dev.univ.nyanplay;
import java.util.*;
class SystemClock {static long elapsedRealtime(){return 1000;}}
class View {
 static final int VISIBLE=0,GONE=8;int invalidations;String text="";
 int visibility=GONE;int getVisibility(){return visibility;}void setVisibility(int value){visibility=value;}void invalidate(){invalidations++;}
 String getText(){return text;}void setText(String value){text=value;}
}
public class HistoryTest {
 static class Prefs {
  Map<String,Number> values=new HashMap<>();int writes,reads;
  float getFloat(String k,float d){reads++;return values.containsKey(k)?values.get(k).floatValue():d;}
  int getInt(String k,int d){reads++;return values.containsKey(k)?values.get(k).intValue():d;}
  Editor edit(){return new Editor();}
  class Editor {
   Map<String,Number> next=new HashMap<>();
   Editor putFloat(String k,float v){next.put(k,v);return this;}
   Editor putInt(String k,int v){next.put(k,v);return this;}
   void apply(){writes++;values.putAll(next);}
  }
 }
 static class Panel {
  final Prefs history=new Prefs();final Sprint run=new Sprint(this::recordSplits);
  double oldFirst,oldFinish,oldExit,oldRolling,savedRollingTime;int oldSwitch,attempt,rollingAttempt,signals;
  boolean details,lastMissed,lastRecovering;
  boolean comparisonChanged,savedFirst,savedFinish,savedRolling,showControls;
  boolean active,lastWarning,lastReady,lastStarting,lastQuiet,lastRolling;
  int distanceAttempt=-1,lastAttempt;long nextMetrics;String speedText,lastBlock,lastReason;
  Sprint.Phase lastPhase;SprintReadout readout=new SprintReadout(),distanceReadout=new SprintReadout();
  View toggle=new View(),comparison=new View(),controls=new View(),button=new View(),display=new View();
  boolean done(){return run.phase==Sprint.Phase.FINISHED;}
'''+load+record+refresh+'''
 }
 static void near(double actual,double expected){
  if(!Double.isFinite(actual)||Math.abs(actual-expected)>1e-6)throw new AssertionError(actual+" != "+expected);
 }
 public static void main(String[] args){
  Panel p=new Panel();p.savedRollingTime=8;p.history.values.put("hundred",11);p.history.values.put("finish",20);
  p.history.values.put("exit",100);p.history.values.put("switch",1);p.history.values.put("rolling",8);
  p.run.attempt=1;p.run.phase=Sprint.Phase.RUNNING;p.recordSplits();
  near(p.oldFirst,11);near(p.oldFinish,20);
  int reads=p.history.reads;
  for(int i=0;i<1000;i++)p.recordSplits();
  assert p.history.writes==0 && p.history.reads==reads:"Unchanged frames must perform no history work";
  p.run.hundred=9;p.recordSplits();assert p.history.writes==1;
  p.recordSplits();assert p.history.writes==1:"Completed split must be written once";
  p.run.phase=Sprint.Phase.FINISHED;p.run.elapsed=16;p.run.metres=400;p.run.exitKmh=150;p.run.launchSwitch=2;
  p.recordSplits();assert p.history.writes==2:"Finish values must share one write";
  p.run.rollingAttempt=1;p.run.twoHundred=0;p.recordSplits();
  near(p.oldRolling,8);near(p.oldFirst,11);near(p.oldFinish,20);
  assert p.savedFirst && p.savedFinish:"Rolling start must retain standing persistence flags";
  assert p.history.writes==2;
  p.run.twoHundred=7;p.recordSplits();assert p.history.writes==3;
  p.run.rollingAttempt=2;p.run.twoHundred=0;p.recordSplits();
  near(p.oldRolling,7);near(p.oldFirst,11);near(p.oldFinish,20);
  near(p.run.hundred,9);near(p.run.metres,400);near(p.run.elapsed,16);
  assert p.history.writes==3;
  p.run.twoHundred=6;p.recordSplits();assert p.history.writes==4;
  p.run.attempt=2;p.run.phase=Sprint.Phase.RUNNING;p.run.hundred=0;p.run.metres=0;p.run.elapsed=0;
  p.recordSplits();near(p.oldFirst,9);near(p.oldFinish,16);near(p.oldRolling,7);
  assert p.savedRolling && p.history.writes==4:"Standing restart must not rewrite preserved rolling result";
  p.run.phase=Sprint.Phase.STOPPED;p.run.metres=30;p.run.elapsed=2;p.recordSplits();
  assert p.history.writes==4:"Interrupted 400m is not a completed finish";
  p.run.attempt=3;p.run.estimated=true;p.run.phase=Sprint.Phase.FINISHED;
  p.run.hundred=8;p.run.elapsed=15;p.recordSplits();
  assert p.history.writes==4:"Estimated standing splits must not overwrite exact history";
  reads=p.history.reads;for(int i=0;i<1000;i++)p.recordSplits();
  assert p.history.writes==4 && p.history.reads==reads;
  SprintReadout distance=new SprintReadout();distance.update(0,40,false);assert distance.tenths==400;
  distance.update(400,100,false);assert distance.tenths==400 && distance.moving;
  distance.update(510,100,false);assert distance.tenths>400 && distance.tenths<1000;
  distance.update(620,100,false);assert distance.tenths==1000 && !distance.moving;
  distance.update(2000,100,false);assert distance.tenths==1000:"Distance display must not extrapolate";
  distance=new SprintReadout();distance.update(2001,0,false);assert distance.tenths==0 && !distance.moving;
  Panel view=new Panel();view.active=true;view.run.attempt=1;view.run.phase=Sprint.Phase.RUNNING;
  view.recordSplits();view.refresh();view.comparison.invalidations=0;
  view.run.phase=Sprint.Phase.STOPPED;view.run.elapsed=2;view.run.metres=30;view.refresh();
  assert view.comparison.invalidations==0:"Results stay hidden until requested";
  view.showControls=true;view.refresh();
  assert view.comparison.invalidations==1:"Stopping without a completed split must repaint interrupted table";
  view.refresh();view.refresh();assert view.comparison.invalidations==1:"Unchanged stopped table must not repaint";
  Panel idle=new Panel();idle.active=true;idle.refresh();
  int idleDraws=idle.display.invalidations;
  assert idle.comparisonChanged && idle.comparison.invalidations==0:"Hidden comparison should retain pending repaint";
  for(int i=0;i<100;i++)idle.refresh();
  assert idle.display.invalidations==idleDraws:"Hidden dirty comparison must not redraw unchanged idle dashboard";
  System.out.println("OK production sprint history: independent baselines, one completion/one write, idle zero work, interrupted/estimated preservation; bounded distance animation and reset");
 }
}'''
with TemporaryDirectory() as temporary:
    folder = Path(temporary)
    fixture = folder / 'HistoryTest.java'
    fixture.write_text(source)
    java = Path('/opt/homebrew/opt/openjdk/bin')
    subprocess.run([java / 'javac', '-d', folder, root / 'Sprint.java', root / 'SprintReadout.java', fixture], check=True)
    subprocess.run([java / 'java', '-ea', '-cp', folder, 'dev.univ.nyanplay.HistoryTest'], check=True)
