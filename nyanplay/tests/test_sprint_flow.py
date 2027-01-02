"""Connect production SprintSpeed to production Sprint through controlled native sessions."""
import ast
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
tools = Path('/opt/homebrew/opt/openjdk/bin')
# Reuse the SDK/queue/session doubles without executing the other test module
# or including its Sprint stand-in. Both production classes compile unchanged.
tree = ast.parse((root / 'tests/test_sprint_speed.py').read_text())
assignment = next(node for node in tree.body if isinstance(node, ast.Assign)
                  and any(isinstance(target, ast.Name) and target.id == 'files' for target in node.targets))
files = ast.literal_eval(assignment.value)
fixture = files.pop('dev/univ/nyanplay/SprintSpeedTest.java')
header = fixture[:fixture.index('class Sprint {')]
sessions = fixture[fixture.index('class CarServiceAdapter {'):fixture.index('public class SprintSpeedTest {')]
files['dev/univ/nyanplay/SprintFlowTest.java'] = header + sessions + r'''
public class SprintFlowTest {
 static ExecutorService worker;
 static void pump()throws Exception {
  for(int i=0;i<6;i++){Handler.drain();worker.submit(()->{}).get(5,TimeUnit.SECONDS);}Handler.drain();
 }
 static void event(Manager manager,int id,Object value)throws Exception {
  manager.fire(id,0,0,SystemClock.now,value);pump();
 }
 static void speed(Manager manager,Sprint run,float value)throws Exception {
  SystemClock.now+=100000000L;event(manager,Manager.SPEED,value);run.expire(SystemClock.now);
 }
 static void near(double actual,double expected){assert Math.abs(actual-expected)<1e-6:actual+" != "+expected;}
 static void parking()throws Exception {
  Sprint run=new Sprint(()->{});
  SprintSpeed feed=new SprintSpeed(new Context(),run);pump();
  CarServiceAdapter adapter=CarServiceAdapter.last;Manager manager=new Manager();
  adapter.connect(manager);pump();
  speed(manager,run,0); event(manager,Manager.GEAR,new Object[]{0,0});event(manager,Manager.VALID,0);
  SystemClock.now+=2000000000L;run.expire(SystemClock.now);
  event(manager,Manager.GEAR,new Object[]{0,1});
  event(manager,Manager.GEAR,new Object[]{0,2});
  speed(manager,run,1);event(manager,Manager.GEAR,new Object[]{0,3});
  speed(manager,run,4);
  assert run.measuring() && run.estimated && run.lateStart && !run.launchStopped(SystemClock.now);
  near(run.metres,0);near(run.elapsed,0);
  for(int n=1;n<=200;n++)speed(manager,run,Math.min(4+n,100));
  assert run.phase==Sprint.Phase.FINISHED && run.attempt==1 && run.lateStart;
  near(run.metres,400);near(run.elapsed,19.008);
  assert manager.registrations.size()==3;
  feed.close();pump();
 }
 static void duplicateFault()throws Exception {
  Sprint run=new Sprint(()->{});
  SprintSpeed feed=new SprintSpeed(new Context(),run);pump();
  CarServiceAdapter adapter=CarServiceAdapter.last;Manager manager=new Manager();
  adapter.connect(manager);pump();
  event(manager,Manager.GEAR,new Object[]{0,3});event(manager,Manager.VALID,0);
  speed(manager,run,0);speed(manager,run,12);
  manager.fire(Manager.SPEED,0,1,SystemClock.now,12f);pump();
  SystemClock.now+=600000000L;event(manager,Manager.SPEED,13f);
  assert run.phase==Sprint.Phase.STOPPED && !run.gapRecovered:"HAL error at unchanged timestamp ignored";
  feed.close();pump();
 }
 static void blockedWorker()throws Exception {
  Sprint run=new Sprint(()->{});
  SprintSpeed feed=new SprintSpeed(new Context(),run);pump();
  CarServiceAdapter adapter=CarServiceAdapter.last;Manager manager=new Manager();
  adapter.connect(manager);pump();
  event(manager,Manager.GEAR,new Object[]{0,3});event(manager,Manager.VALID,0);speed(manager,run,0);
  assert run.ready() && run.launchStopped(SystemClock.now);
  CountDownLatch gate=new CountDownLatch(1);
  worker.submit(()->{gate.await(5,TimeUnit.SECONDS);return null;});
  try {
   adapter.disconnect();Handler.drain();
   assert !run.ready() && !run.launchStopped(SystemClock.now) && Double.isNaN(run.kmh):"stale zero retained on disconnect";
  }finally{gate.countDown();feed.close();pump();}
 }
 static void gap()throws Exception {
  Sprint run=new Sprint(()->{});
  SprintSpeed feed=new SprintSpeed(new Context(),run);pump();
  CarServiceAdapter adapter=CarServiceAdapter.last;Manager manager=new Manager();
  adapter.connect(manager);pump();
  event(manager,Manager.GEAR,new Object[]{0,3});event(manager,Manager.VALID,0);
  speed(manager,run,0);
  for(int i=1;i<=60;i++)speed(manager,run,i);
  SystemClock.now+=600000000L;run.expire(SystemClock.now);
  assert run.recovering() && !run.retry() && Double.isNaN(run.kmh);
  near(run.elapsed,6);near(run.metres,50);
  event(manager,Manager.SPEED,61f);
  assert run.measuring() && run.estimated && !run.lateStart && run.gaps==1 && run.maxGapMs==600;
  near(run.elapsed,6.6);near(run.metres,50+.6*121/7.2);
  adapter.disconnect();pump();
  assert !run.measuring() && !run.recovering() && run.phase==Sprint.Phase.STOPPED;
  feed.close();pump();
 }
 static void scenario(int lostProperty)throws Exception {
  int[] updates={0};Sprint run=new Sprint(()->updates[0]++);
  SprintSpeed feed=new SprintSpeed(new Context(),run);pump();
  CarServiceAdapter adapter=CarServiceAdapter.last;Manager manager=new Manager();
  adapter.connect(manager);pump();
  event(manager,Manager.GEAR,new Object[]{0,3});event(manager,Manager.VALID,0);
  event(manager,Manager.SPEED,0f);speed(manager,run,0);speed(manager,run,0);
  assert run.ready();
  for(int i=1;i<=110;i++)speed(manager,run,i);
  assert run.phase==Sprint.Phase.RUNNING && run.rolling() && run.hundred>0 && run.metres>0;
  double hundred=run.hundred,metres=run.metres;int attempt=run.attempt;
  int oldRolling=run.rollingAttempt;
  // Missing GEAR and missing VALID are independent measurement blockers.
  manager.error(lostProperty,0);pump();
  assert run.phase==Sprint.Phase.STOPPED && !run.measuring():"Lost prerequisite must stop measurement immediately";
  for(int i=111;i<=116;i++){
   speed(manager,run,i);near(run.kmh,i);
   assert !run.measuring():"Fresh speed must not resume measurement while prerequisites are missing";
  }
  assert run.phase==Sprint.Phase.STOPPED && !run.measuring();
  assert !run.reason.isEmpty();near(run.hundred,hundred);near(run.metres,metres);
  assert run.attempt==attempt && run.speedIssue.isEmpty();
  if(lostProperty==Manager.GEAR)event(manager,Manager.GEAR,new Integer[]{0,3});
  else event(manager,Manager.VALID,0);
  speed(manager,run,90);speed(manager,run,101);
  assert run.rolling() && run.rollingPending && run.rollingAttempt==oldRolling;
  speed(manager,run,102);assert run.rolling() && run.rollingAttempt==oldRolling+1;
  near(run.rollingTime,.1+.1/11);
  assert run.attempt==attempt;near(run.hundred,hundred);near(run.metres,metres);
  // A new native generation accepts its own feed and ignores captured old
  // callbacks, errors and timers even when their timestamps are fresh.
  CarPropertyManager.CarPropertyEventListener obsolete=manager.captured;
  Runnable oldTimer=Handler.delayed.peek();adapter.disconnect();pump();
  assert Double.isNaN(run.kmh) && !run.measuring();near(run.hundred,hundred);
  Manager fresh=new Manager();adapter.connect(fresh);pump();
  event(fresh,Manager.GEAR,new Object[]{0,3});event(fresh,Manager.VALID,0);speed(fresh,run,33);
  near(run.kmh,33);String block=run.blocked();
  obsolete.onChangeEvent(new CarPropertyValue<>(Manager.SPEED,0,0,SystemClock.now+1,45f));
  obsolete.onErrorEvent(Manager.VALID,0);if(oldTimer!=null)oldTimer.run();pump();
  near(run.kmh,33);assert block.equals(run.blocked());near(run.hundred,hundred);
  // An on-change stop may deliver only one zero. Duplicate cached packets
  // cannot make it a fresh start or authorize Launch Control.
  speed(fresh,run,0);long parked=SystemClock.now;
  SystemClock.now+=1000000000L;
  fresh.fire(Manager.SPEED,0,0,parked,0f);pump();run.expire(SystemClock.now);
  assert run.quietZero && !run.retry() && !run.launchStopped(SystemClock.now);
  speed(fresh,run,4);assert run.estimated && run.attempt==attempt+1;
  near(run.elapsed,0);near(run.metres,0);
  for(int i=1;i<=200;i++)speed(fresh,run,Math.min(4+i,100));
  assert run.phase==Sprint.Phase.FINISHED && run.attempt==attempt+1;
  near(run.metres,400);near(run.elapsed,19.008);near(run.hundred,9.6);
  assert manager.ownListeners()==0 && manager.unregistrations.size()==3;
  assert fresh.registrations.size()==3 && adapter.gets==2;
  feed.close();pump();assert fresh.ownListeners()==0 && fresh.unregistrations.size()==3 && adapter.closes==1;
  double finalSpeed=run.kmh;int finalUpdates=updates[0];
  fresh.captured.onChangeEvent(new CarPropertyValue<>(Manager.SPEED,0,0,SystemClock.now+2,46f));pump();
  near(run.kmh,finalSpeed);assert updates[0]==finalUpdates;
 }
 public static void main(String[] args)throws Exception {
  assert SprintFlowTest.class.desiredAssertionStatus();Looper.getMainLooper();
  Field field=SprintSpeed.class.getDeclaredField("worker");field.setAccessible(true);worker=(ExecutorService)field.get(null);
  try {
   scenario(Manager.GEAR);scenario(Manager.VALID);gap();blockedWorker();duplicateFault();parking();
   System.out.println("OK real SprintSpeed + real Sprint: 0->110, GEAR/VALID gaps with fresh111..116 HUD, interrupted measurement retains standing result, 90->101 rolling recovery, reconnect rejects old callbacks, one zero then 400 m, close unsubscribes");
  }finally{worker.shutdownNow();}
 }
}
'''

with TemporaryDirectory() as directory:
    folder = Path(directory)
    paths = []
    for name, body in files.items():
        path = folder / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
        paths.append(path)
    subprocess.run([tools / 'javac', '--release', '8', '-Xlint:-options', '-d', folder,
                    *paths, root / 'SprintSpeed.java', root / 'Sprint.java'], check=True)
    subprocess.run([tools / 'java', '-ea', '-cp', folder, 'dev.univ.nyanplay.SprintFlowTest'],
                   check=True, timeout=30)
