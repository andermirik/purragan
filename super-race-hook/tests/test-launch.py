"""Exercise the root launcher against a temporary procfs and command doubles."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

SOURCE = Path(__file__).resolve().parents[1] / 'launch.sh'
EXPECTED = 'e769a32b28aaa460ef8a8ec70d665d6cfa5cbb211f1b2bd3f7236d3088f26eae'
PACKAGE = 'com.incall.apps.vehiclesetting'


class LauncherTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.base = Path(self.temp.name)
        self.root = self.base / 'root'
        self.proc = self.base / 'proc'
        self.assets = self.base / 'app-files' / 'hook'
        self.assets.mkdir(parents=True)
        (self.assets / 'hook.js').write_text('// bundled hook')
        for name in ['race-in.wav', 'race-out.wav', 'car-bridge.dex']:
            (self.assets / name).write_bytes(b'test audio')
        self.config = self.base / 'config.json'
        self.events = self.base / 'events'
        self.events.write_text('')
        self.settings = dict(uid=0, pid=4567, hash=EXPECTED, fingerprint='1:2:100:1000',
                             fail=False, state=True, version=10)
        self.config.write_text(json.dumps(self.settings))
        self.boot = '11111111-2222-3333-4444-555555555555'
        boot = self.proc / 'sys/kernel/random/boot_id'
        boot.parent.mkdir(parents=True)
        boot.write_text(self.boot)
        self.target()
        source = SOURCE.read_text().replace('ROOT=/data/local/tmp/nyanplay-hook', f'ROOT={self.root}')
        source = source.replace('ROOT=/data/local/tmp/nyanplay-hints', f'ROOT={self.root}')
        source = source.replace('PROC=/proc', f'PROC={self.proc}')
        source = source.replace('APP_FILES1=/data/user/0/dev.univ.nyanplay/files', f'APP_FILES1={self.assets.parent}')
        source = source.replace('self_start=$(start_time "$$")', 'self_start=900000')
        self.script = self.base / 'launch.sh'
        self.script.write_text(source)
        self.bin = self.base / 'bin'
        self.bin.mkdir()
        helper = '''#!/usr/bin/env python3
import json,os,sys
from pathlib import Path
cfg=json.loads(Path(os.environ['FAKE_CONFIG']).read_text())
name=Path(sys.argv[0]).name
args=sys.argv[1:]
with open(os.environ['FAKE_EVENTS'],'a') as f:f.write(name+' '+' '.join(args)+'\\n')
if name=='id': print(cfg['uid'])
elif name=='pidof': print(cfg['pid'] if cfg['pid'] else '')
elif name=='chown': pass
elif name=='cp':
 if cfg.get('hint_fail') and args[0].endswith('hint.js'): sys.exit(1)
 if cfg.get('audio_fail') and args[0].endswith('race-out.wav'): sys.exit(1)
 os.execv('/bin/cp',['cp']+args)
elif name=='pm': print('package:/system/priv-app/IncallVehicleSetting/IncallVehicleSetting.apk')
elif name=='sha256sum': print(cfg['hash']+'  '+args[0])
elif name=='stat':
 if args[-1].startswith('/system/'): print(cfg['fingerprint'])
 else: print(Path(args[-1]).stat().st_size)
elif name=='sleep': pass
elif name=='timeout':
 assert args[0]=='10'
 os.execv(args[1],args[1:])
'''
        for name in ['id', 'pidof', 'chown', 'cp', 'pm', 'sha256sum', 'stat', 'sleep', 'timeout']:
            path = self.bin / name
            path.write_text(helper)
            path.chmod(0o755)
        injector = '''#!/usr/bin/env python3
import json,os,sys
from pathlib import Path
cfg=json.loads(Path(os.environ['FAKE_CONFIG']).read_text())
root=Path(os.environ['FAKE_ROOT'])
control=root/'control'
with open(os.environ['FAKE_EVENTS'],'a') as f:f.write('inject '+repr(sys.argv[1:])+'\\n')
assert sys.argv[1:]==['-p',str(cfg['pid']),'-s',str(root/'hook.js'),'-e']
if cfg['fail']: sys.exit(1)
if cfg['state']:
 value=dict(pid=cfg['pid'],hookVersion=cfg['version'],ready=True,
            enabled=cfg.get('hint') or (control/'command').read_text().strip()=='enabled',error=None)
 tmp=control/'state.tmp'
 tmp.write_text(json.dumps(value))
 tmp.replace(control/'state.json')
'''
        (self.assets / 'frida-inject').write_text(injector)
        self.env = dict(os.environ, PATH=str(self.bin)+':'+os.environ['PATH'],
                        FAKE_CONFIG=str(self.config), FAKE_EVENTS=str(self.events), FAKE_ROOT=str(self.root))

    def target(self, pid=4567, start=7777, name=PACKAGE):
        folder = self.proc / str(pid)
        folder.mkdir(parents=True, exist_ok=True)
        (folder / 'stat').write_text(f'{pid} (OEM settings) S '+'0 '*18+str(start)+' 0 0\n')
        (folder / 'cmdline').write_bytes(name.encode()+b'\0')

    def change(self, **kw):
        self.settings.update(kw)
        self.config.write_text(json.dumps(self.settings))

    def run_launcher(self, desired='1', assets=None, sound=None, bridge=None):
        args=['sh', str(self.script), str(assets or self.assets), desired]
        if sound is not None or bridge is not None:args.append(sound or '0')
        if bridge is not None:args.append(bridge)
        result = subprocess.run(args,
                                env=self.env, text=True, capture_output=True, timeout=8)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(result.stderr, '')
        self.assertRegex(result.stdout, r'^NYAN_HOOK [A-Z_]+\n$')
        return result.stdout.strip().split()[1]

    def count(self, command):
        return sum(line.startswith(command+' ') for line in self.events.read_text().splitlines())

    def state(self, **kw):
        value=json.loads((self.root/'control'/'state.json').read_text())
        value.update(kw)
        (self.root/'control'/'state.json').write_text(json.dumps(value))

    def test_hint_scope_and_reconnect(self):
        (self.assets/'hint.js').write_text('// guide')
        self.assertEqual(self.run_launcher('hint'),'WAIT_TARGET')
        self.target(name='com.iflytek.cutefly.speechclient.hmi')
        self.assertEqual(self.run_launcher('hint'),'WRONG_BUILD')
        self.assertEqual(self.count('inject'),0)
        self.change(hash='9d21a5795bda7a1de09cf1ef2ef1973e38da0005d490859b882ab19e8dfbf07e',version=3,hint=True,hint_fail=True)
        self.assertEqual(self.run_launcher('hint'),'BAD_ASSETS')
        self.assertEqual(self.count('inject'),0)
        self.change(hint_fail=False)
        for _ in range(2):self.assertEqual(self.run_launcher('hint'),'READY_ENABLED')
        self.assertEqual(self.count('inject'),1)
        self.state(hookVersion=2)
        self.assertEqual(self.run_launcher('hint'),'UPDATE_REBOOT')
        self.assertEqual(self.count('inject'),1)
        self.assertEqual((self.root/'hook.js').read_text(),'// guide')
        self.assertEqual({p.name for p in (self.root/'control').iterdir()},{'state.json'})
        self.target(name='com.iflytek.cutefly.speechclient.hmi',start=8888)
        self.assertEqual(self.run_launcher('hint'),'READY_ENABLED')
        self.assertEqual(self.count('inject'),2)
        def copies():
            return sum(line.startswith('cp '+str(self.assets/'frida-inject')+' ') for line in self.events.read_text().splitlines())
        self.assertEqual(copies(),1)
        with (self.assets/'frida-inject').open('a') as f:f.write('# changed asset')
        self.target(name='com.iflytek.cutefly.speechclient.hmi',start=9999)
        self.assertEqual(self.run_launcher('hint'),'READY_ENABLED')
        self.assertEqual(copies(),2)

    def test_sound_is_opt_in_and_does_not_reinject(self):
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual((self.root/'control'/'race_sound').read_text().strip(), 'off')
        self.assertEqual(self.run_launcher(sound='1'), 'READY_ENABLED')
        self.assertEqual((self.root/'control'/'race_sound').read_text().strip(), 'overlay')
        self.assertEqual(self.count('inject'),1)
        self.assertEqual(self.run_launcher(sound='0'), 'READY_ENABLED')
        self.assertEqual((self.root/'control'/'race_sound').read_text().strip(), 'off')
        self.assertEqual(self.run_launcher(sound='bad'), 'BAD_ARGS')

    def test_car_broker_bootstrap_without_race_and_token_rotation(self):
        token=self.assets.parent/'car-broker.token'
        token.write_text('a'*64)
        self.assertEqual(self.run_launcher(desired='0',bridge='1'), 'READY_DISABLED')
        self.assertEqual(self.count('inject'),1)
        self.assertEqual((self.root/'control/car-token').read_text(),'a'*64)
        self.assertEqual((self.root/'car-bridge.dex').read_bytes(),b'test audio')
        hashes=self.count('sha256sum');copies=self.count('cp')
        self.assertEqual(self.run_launcher(desired='0',bridge='1'),'READY_DISABLED')
        self.assertEqual(self.count('sha256sum'),hashes)
        self.assertEqual(self.count('cp'),copies)
        token.write_text('b'*64)
        self.assertEqual(self.run_launcher(desired='0',bridge='1'),'READY_DISABLED')
        self.assertEqual((self.root/'control/car-token').read_text(),'b'*64)
        self.assertEqual(self.count('inject'),1)
        token.unlink()
        self.run_launcher(desired='0')
        self.assertFalse((self.root/'control/car-token').exists())

    def test_invalid_car_token_does_not_inject(self):
        token=self.assets.parent/'car-broker.token'
        token.write_text('bad')
        self.assertEqual(self.run_launcher(bridge='1'),'BAD_ASSETS')
        self.assertEqual(self.count('inject'),0)
        token.unlink()
        token.symlink_to(self.events)
        self.assertEqual(self.run_launcher(bridge='1'),'BAD_ASSETS')

    def test_uid1000_is_rejected(self):
        self.change(uid=1000)
        self.assertEqual(self.run_launcher(), 'ROOT_REQUIRED')
        self.assertFalse(self.root.exists())

    def test_partial_audio_copy_never_injects_and_new_process_recovers(self):
        self.change(audio_fail=True)
        self.assertEqual(self.run_launcher(), 'BAD_ASSETS')
        self.assertEqual(self.count('inject'), 0)
        self.assertFalse((self.root / 'race-out.wav').exists())
        self.change(audio_fail=False)
        self.target(start=8888)
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('inject'), 1)
        self.assertEqual((self.root / 'race-out.wav').read_bytes(), b'test audio')

    def test_args_and_assets(self):
        self.assertEqual(self.run_launcher(desired='enable'), 'BAD_ARGS')
        self.assertEqual(self.run_launcher(assets=self.base), 'BAD_ASSETS')
        self.assertFalse(self.root.exists())

    def test_target_and_build(self):
        self.change(pid=0)
        self.assertEqual(self.run_launcher(), 'WAIT_TARGET')
        self.change(pid=4567)
        self.target(name=PACKAGE+':other')
        self.assertEqual(self.run_launcher(), 'WAIT_TARGET')
        self.target()
        self.change(hash='0'*64)
        self.assertEqual(self.run_launcher(), 'WRONG_BUILD')
        self.assertEqual((self.root/'control'/'command').read_text().strip(), 'disabled')
        self.assertEqual(self.count('inject'),0)

    def test_ready_and_no_reinject_or_rehash(self):
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('inject'),1)
        copied = self.count('cp')
        self.assertEqual((self.root / 'race-in.wav').read_bytes(), b'test audio')
        self.assertEqual((self.root / 'race-out.wav').read_bytes(), b'test audio')
        for name in ['race-in.wav', 'race-out.wav', 'car-bridge.dex']:
            self.assertEqual((self.root / name).stat().st_mode & 0o777, 0o640)
        self.assertEqual(self.root.stat().st_mode & 0o777, 0o751)
        self.assertEqual((self.root/'control').stat().st_mode & 0o777, 0o700)
        self.assertEqual(self.count('sha256sum'),1)
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('cp'), copied)
        self.assertEqual(self.count('inject'),1)
        self.assertEqual(self.count('sha256sum'),1)
        self.change(fingerprint='1:2:100:2000')
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('sha256sum'),2)
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('sha256sum'),2)

    def test_disabled_then_enable_and_control_ack(self):
        self.assertEqual(self.run_launcher('0'), 'DISABLED')
        self.assertEqual(self.count('inject'),0)
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.run_launcher('0'), 'UNCERTAIN')
        self.state(enabled=False)
        self.assertEqual(self.run_launcher('0'), 'READY_DISABLED')
        self.assertEqual(self.count('inject'),1)
        self.assertEqual((self.root/'control'/'command').stat().st_mode & 0o777, 0o640)

    def test_attempt_prevents_reinject_after_missing_ready(self):
        self.change(state=False)
        self.assertEqual(self.run_launcher(), 'UNCERTAIN')
        self.assertEqual(self.run_launcher(), 'UNCERTAIN')
        self.assertEqual(self.count('inject'),1)
        self.target(start=8888)
        self.change(state=True)
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('inject'),2)
        self.assertEqual(self.count('sha256sum'),2)

    def test_failed_inject_is_still_one_attempt(self):
        self.change(fail=True)
        self.assertEqual(self.run_launcher(), 'UNCERTAIN')
        self.assertEqual(self.run_launcher(), 'UNCERTAIN')
        self.assertEqual(self.count('inject'),1)

    def test_different_resident_version_never_injects_twice(self):
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.state(hookVersion=1)
        self.assertEqual(self.run_launcher(), 'UPDATE_REBOOT')
        self.assertEqual((self.root/'control'/'command').read_text().strip(), 'disabled')
        self.assertEqual(self.count('inject'),1)

    def test_reboot_ignores_old_lock_and_status(self):
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.state(hookVersion=1)
        (self.root/f'lock.{self.boot}').mkdir()
        (self.proc/'sys/kernel/random/boot_id').write_text('99999999-2222-3333-4444-555555555555')
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')
        self.assertEqual(self.count('inject'),2)

    def test_recover_dead_owner_lock(self):
        self.assertEqual(self.run_launcher('0'), 'DISABLED')
        lock=self.root/f'lock.{self.boot}'
        lock.mkdir()
        (lock/'owner').write_text('99999999 1\n')
        self.assertEqual(self.run_launcher(), 'READY_ENABLED')

    def test_symlink_state_is_rejected(self):
        self.assertEqual(self.run_launcher('0'), 'DISABLED')
        (self.root/'control'/'state.json').symlink_to(self.config)
        self.assertEqual(self.run_launcher(), 'BAD_STATE')
        self.assertEqual(self.count('inject'),0)


if __name__ == '__main__':
    unittest.main()
