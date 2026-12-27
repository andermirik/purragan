"""Run the production command with a fake mixer and PCM states."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
root=Path(__file__).resolve().parents[1]
tools=Path('/opt/homebrew/opt/openjdk/bin')
with TemporaryDirectory() as d:
    folder=Path(d)
    source=folder/'Script.java'
    source.write_text('''package dev.univ.nyanplay;
public class Script {
 public static void main(String[] args) {
  System.out.print(MicControls.gainCommand(args[0].equals("open"),Integer.parseInt(args[1]),args[0].equals("disable")));
 }
}''')
    subprocess.run([tools/'javac','-d',d,root/'MicControls.java',source],check=True)
    def run(op,mask,active,pair,fail=False):
        for i,v in enumerate(pair,1):(folder/f'Audio_PGA{i}_Setting').write_text(str(v))
        for x in ('27c','28p'):(folder/x).write_text('state: RUNNING\n' if x in active else 'closed\n')
        cmd=subprocess.check_output([tools/'java','-cp',d,'dev.univ.nyanplay.Script',op,str(mask)],text=True)
        for x in ('27c','28p'):cmd=cmd.replace('/proc/asound/card0/pcm'+x+'/sub0/status',x)
        assert '/proc/' not in cmd
        shim='''tinymix() {
 if [ "$1" = Speech_Mic_Mute ]; then echo "Speech_Mic_Mute: Off";return;fi
 if [ "$#" = 1 ]; then echo "$1: >$(cat "$1")Db";return;fi
 if [ "$fail" = 1 ] && [ "$1" = Audio_PGA2_Setting ]; then return 1;fi
 echo $(($2*6)) > "$1"
}
'''
        result=subprocess.check_output(['sh','-c','fail='+str(int(fail))+'\n'+shim+cmd],cwd=d,text=True).strip()
        levels=tuple(int((folder/f'Audio_PGA{i}_Setting').read_text()) for i in [1,2])
        return (result,levels)
    both='27c 28p'
    assert run('open',0,'',(24,24))==('NYAN_MIC gain idle 0',(24,24))
    assert run('open',0,'27c',(24,24))==('NYAN_MIC gain idle 0',(24,24))
    assert run('open',0,both,(24,24))==('NYAN_MIC gain ok 3',(30,30))
    assert run('open',0,both,(30,24))==('NYAN_MIC gain ok 2',(30,30))
    assert run('open',0,both,(24,18))==('NYAN_MIC gain other 0',(24,18))
    assert run('open',0,both,(24,24),True)==('NYAN_MIC gain fail 0',(24,24))
    assert run('close',2,'',(30,30))==('NYAN_MIC gain ok 0',(30,24))
    assert run('close',3,'',(18,30))==('NYAN_MIC gain ok 0',(18,24))
    assert run('close',3,both,(30,30))==('NYAN_MIC gain busy 3',(30,30))
    assert run('disable',3,both,(30,30))==('NYAN_MIC gain ok 0',(24,24))
    print("OK HFP preamp session, routing guards, manual levels and rollback")
