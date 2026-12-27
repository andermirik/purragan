"""Run the production metadata filter on a synthetic Android 9 playback table."""
from pathlib import Path
import subprocess
import tempfile
import time

root=Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory() as work:
    subprocess.run(['javac','--release','8','-Xlint:-options','-d',work,
                    *[str(root/(name+'.java')) for name in ('BtSession','ProEq','ProBinding','tests/ProEqTest')]],check=True)
    command=subprocess.check_output(['java','-cp',work,'dev.univ.nyanplay.ProEqTest','command'],text=True)
    # Substitute both Android commands before starting a shell. No device I/O.
    command=command.replace('/system/bin/pidof com.android.bluetooth','echo 142')
    command=command.replace('/system/bin/dumpsys media.audio_flinger','cat')
    command=command.replace('/system/bin/sed','sed').replace('/system/bin/tr','tr')
    assert all(x not in command for x in ('/system/', 'dumpsys','pidof'))
    header='    T Name Active Client Session S  Flags   Format Chn mask  SRate ST  L dB  R dB\n'
    row='         7    yes    142      49  A  0x000 00000001 00000003  44100  3  -2.0  0\n'
    noise=row.replace('142','1142') + row.replace('yes','no') + row.replace(' A ',' P ')
    noise+='    Active Client Session S  Flags   Format Chn mask  SRate   Server FrmCnt Sil\n'
    noise+='    yes 142 300  A  0x000 00000001 00000003  44100  3  1  0\n'
    def read(data):
        return subprocess.check_output(['/bin/sh','-c',command],input=data,text=True).strip()
    start=time.monotonic()
    got=read(header+noise*1000+row+'    1 effects for session 49\n')
    assert got=='NYAN_BT_EQ {"bt":"142|H T:49:00000001:00000003:44100:3 E:49:1 |142"}',got
    assert 'TF:49' in read(header+row.replace('         7','    F    7'))
    print('OK filtered 5000 unrelated lines, FAST and effect count in %.0f ms (host)'%((time.monotonic()-start)*1000))
