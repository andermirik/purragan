"""Exercise the shared process launcher against the second OEM target."""
import importlib.util
import subprocess
from pathlib import Path

spec=importlib.util.spec_from_file_location('launch_fixture',Path(__file__).with_name('test-launch.py'))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)

def fixture():
 t=m.LauncherTest();t.setUp()
 t.addCleanup(lambda:None)
 t.script.write_text(t.script.read_text().replace('ROOT=/data/local/tmp/nyanplay-media-hook',f'ROOT={t.root}'))
 (t.assets/'media-hook.js').write_text('// bundled media hook')
 for name in ['race-in.wav','race-out.wav']:(t.assets/name).unlink()
 t.target(name='com.iflytek.autofly.mediagroup')
 t.change(hash='06fa662ef23531151587f9df0a33e4a04286337c20f0abdab069eae0bd23a55a',version=1)
 return t

def run(t,desired):
 p=subprocess.run(['sh',str(t.script),str(t.assets),desired,'0','0','media'],env=t.env,text=True,capture_output=True,timeout=10)
 assert p.returncode==0 and not p.stderr,(p.stdout,p.stderr)
 return p.stdout.strip().split()[1]

t=fixture()
try:
 assert run(t,'1')=='READY_ENABLED'
 counts={key:t.count(key) for key in ['sha256sum','cp','inject']}
 inode=(t.root/'control/command').stat().st_ino
 assert run(t,'1')=='READY_ENABLED'
 assert counts=={key:t.count(key) for key in counts},'idle rehash/copy/reinject'
 assert (t.root/'control/command').stat().st_ino==inode,'idle command rewrite'
 assert not (t.root/'control/race_sound').exists()
 # The callback reads the command synchronously. An idle state file still says
 # enabled, but a successful command flip must not cause another injection.
 assert run(t,'0')=='READY_DISABLED'
 assert (t.root/'control/command').read_text().strip()=='disabled'
 assert t.count('inject')==1
 assert not (t.root/'race-in.wav').exists()
finally:t.doCleanups()
t=fixture()
try:
 assert run(t,'0')=='DISABLED'
 assert t.count('inject')==0
 t.change(hash='wrong')
 assert run(t,'1')=='WRONG_BUILD'
 assert t.count('inject')==0
finally:t.doCleanups()
t=fixture()
try:
 assert run(t,'1')=='READY_ENABLED'
 t.change(pid=0)
 assert run(t,'0')=='WAIT_TARGET'
 assert (t.root/'control/command').read_text().strip()=='disabled'
finally:t.doCleanups()
t=fixture()
try:
 t.change(hash='wrong')
 assert run(t,'0')=='WRONG_BUILD'
 assert (t.root/'control/command').read_text().strip()=='disabled'
finally:t.doCleanups()
print('OK media target: exact process/build, inactive configuration, idle no rehash/copy/reinject, command flip, no audio assets')
