"""Exercise the CarPlay network action with real NetworkUi states and Android view doubles."""
from pathlib import Path
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
src=(root/'PlaySettings.java').read_text()
assert 'applyButton=networkAction();' in src
assert 'applyButton.setAlpha(' not in src
action=src[src.index('    private TextView networkAction()'):src.index('    private void network()')]
java='''package dev.univ.nyanplay;
public class NetworkButtonTest {
    static class ColorStateList {
        int[] colors;
        ColorStateList(int[][] states,int[] values) {
            assert states.length==2 && states[0][0]==-android.R.attr.state_enabled && states[1].length==0;
            colors=values;
        }
        static ColorStateList valueOf(int color){return null;}
    }
    static class GradientDrawable {
        ColorStateList fill;
        void setColor(ColorStateList colors){fill=colors;}
    }
    static class RippleDrawable {
        GradientDrawable face;
        RippleDrawable(ColorStateList flash,GradientDrawable face,Object mask){this.face=face;}
    }
    static class TextView {
        ColorStateList ink; RippleDrawable surface; java.util.function.Consumer<TextView> tap;
        void setTextColor(ColorStateList color){ink=color;}
        void setBackground(RippleDrawable bg){surface=bg;}
        void setPadding(int a,int b,int c,int d){}
        void setOnClickListener(java.util.function.Consumer<TextView> callback){tap=callback;}
        void setFocusable(boolean focus){assert focus;}
    }
    NetworkButtonTest screen=this; int calls;
    TextView label(String name,int size,int color){return new TextView();}
    GradientDrawable tile(int color,int radius){return new GradientDrawable();}
    int px(int value){return value;}
    void applyMode(){calls++;}
''' + action + '''
    public static void main(String[] args) {
        NetworkButtonTest ui=new NetworkButtonTest();
        TextView button=ui.networkAction();
        int[] bg=button.surface.face.fill.colors,fg=button.ink.colors;
        assert bg[0]!=bg[1] && bg[1]==Glass.ACCENT;
        assert (bg[1]>>>24)==255 && (bg[0]>>>24)==255;
        assert (fg[0]&255)>(fg[1]&255);
        for(int phase=0;phase<=4;phase++){
            boolean busy=phase==NetworkUi.CHECKING || phase==NetworkUi.APPLYING;
            NetworkUi state=NetworkUi.view(1,1,1,phase,busy,true,"");
            assert state.enabled==(phase==NetworkUi.UNKNOWN || phase==NetworkUi.ERROR);
            if(state.enabled)button.tap.accept(button);
        }
        assert ui.calls==2;
        System.out.println("OK matte network action: active, disabled, retry, busy, applied");
    }
}
'''
with tempfile.TemporaryDirectory() as temp:
    tmp=Path(temp)
    file=tmp/'NetworkButtonTest.java'
    file.write_text(java)
    cp=f"{tmp}:{root}/build/classes:{root}/../../carplay-test/build/android-9/android.jar"
    subprocess.run(['javac','-cp',cp,'-d',tmp,file],check=True)
    subprocess.run(['java','-ea','-cp',cp,'dev.univ.nyanplay.NetworkButtonTest'],check=True)
