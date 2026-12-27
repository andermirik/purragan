package dev.univ.nyanplay;
import static dev.univ.nyanplay.DspProfile.*;

public class DspSmoke implements Codec,Save {
    int mode,bypass,stored,writes,fail;
    public void store(int snapshot){stored=snapshot;}
    public int call(int op,int value) {
        switch(op) {
            case GET_FUNC:return mode<16?mode:mode<24?9:mode==24?11:-2002;
            case GET_BEAM:return mode<16?-2002:mode&15;
            case GET_BYPASS:return bypass;
            case SET_MODE:case SET_BYPASS:
                assert stored!=0;
                if(++writes==fail)return -2002;
                if(op==SET_MODE)mode=value;
                else bypass=value;
                return 0;
            default:throw new AssertionError(op);
        }
    }
    void select(int next) throws Exception {apply(this,stored,next,this);}
    public static void main(String[] args) throws Exception {
        int count=0;
        for(int beam:new int[]{0,BEAM})for(int f=4;f<=13;f++)
        for(int b=0;b<=1;b++)for(int target:new int[]{ECHO,BEAM_RECORD}){
            DspSmoke d=new DspSmoke();
            d.mode=beam|f;d.bypass=b;
            d.select(target);
            assert d.mode==target && d.bypass==0;
            int writes=d.writes;
            d.select(target);
            assert d.writes==writes;
            d.select(0);
            assert d.mode==(beam|f) && d.bypass==b && d.stored==0;
            count++;
        }
        for(int error=1;error<=4;error++) {
            DspSmoke d=new DspSmoke();
            d.mode=22;d.bypass=1;d.fail=error;
            try {d.select(ECHO);d.select(0);throw new AssertionError();}
            catch(IllegalStateException expected){d.select(0);}
            assert d.mode==22 && d.bypass==1 && d.stored==0;
        }
        DspSmoke d=new DspSmoke();
        d.mode=2;
        try {d.select(ECHO);throw new AssertionError();}catch(IllegalStateException expected){}
        assert d.writes==0;
        d.mode=5;d.select(ECHO);d.mode=7;d.select(0);
        assert d.mode==7 && d.stored==0;
        System.out.println("OK XF6020 "+count+" profiles, no-op, failures, retries and external changes");
    }
}
