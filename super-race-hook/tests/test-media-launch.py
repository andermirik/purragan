"""The removed media target must fail before any OEM process or asset access."""
import importlib.util
import subprocess
from pathlib import Path

spec=importlib.util.spec_from_file_location('launch_fixture',Path(__file__).with_name('test-launch.py'))
m=importlib.util.module_from_spec(spec);spec.loader.exec_module(m)

def run(t,desired):
 p=subprocess.run(['sh',str(t.script),str(t.assets),desired,'0','0','media'],env=t.env,text=True,capture_output=True,timeout=10)
 assert p.returncode==0 and not p.stderr,(p.stdout,p.stderr)
 return p.stdout.strip().split()[1]

t=m.LauncherTest()
t.setUp()
try:
 for desired in ['1','0']:
  assert run(t,desired)=='BAD_ARGS'
  assert all(t.count(key)==0 for key in ['sha256sum','cp','inject'])
finally:
 t.doCleanups()
print('OK retired media target: rejected without touching OEM processes')
