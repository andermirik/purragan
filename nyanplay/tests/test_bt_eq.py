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
    details='\tEffect ID 17:\n\t\tSession Status State Engine:\n\t\t00049   000    004   0xf0f0\n\t\tDescriptor:\n'
    details+='\t\t- TYPE: e46b26a0-dddd-11db-8afd-0002a5d5c51b\n\t\t1 Clients:\n'
    sample=read(header+row+'    1 effects for session 49\n'+details)
    assert 'E:49:1 I:17 S:00049 Y:e46b26a0-dddd-11db-8afd-0002a5d5c51b C:1 ' in sample,sample
    assert '0xf0f0' not in sample
    unrelated=('    1 effects for session 50\n'+details.replace('00049','00050'))*200
    assert read(unrelated+header+row+'    1 effects for session 49\n'+details+unrelated)==sample
    assert read('    1 effects for session 49\n'+details+header+row).count("I:17")==1
    assert 'TF:49'  in read(header+row.replace('         7','    F    7'))
    print('OK filtered 5000 unrelated lines, FAST and effect count in %.0f ms (host)'%((time.monotonic()-start)*1000))
