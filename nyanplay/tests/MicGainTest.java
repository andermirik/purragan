package dev.univ.nyanplay;

import static dev.univ.nyanplay.MicGain.*;

public class MicGainTest {
    private static class Fake implements Port {
        boolean connected=true;
        int reads,writes,level=NONE,original=-2;
        public boolean current(){return connected;}
        public int read(){reads++;return level;}
        public void write(int target){writes++;level=target;}
        Result request(int target)throws Exception{
            return apply(this,target,false,value->original=value);
        }
    }

    public static void main(String[] args)throws Exception{
        assert PROPERTY==557858824 && AREA==16777216;
        assert observation(PROPERTY,AREA,0,1,0)==0;
        assert observation(PROPERTY,0,0,1,20)==20;
        assert observation(PROPERTY,AREA,1,1,0)==NONE;
        assert observation(PROPERTY,AREA,0,-1,0)==NONE;
        assert observation(PROPERTY,AREA,0,1,null)==NONE;
        assert observation(PROPERTY+1,AREA,0,1,1)==NONE;
        assert observation(PROPERTY,3,0,1,1)==NONE;
        assert observation(PROPERTY,AREA,0,1,21)==NONE;
        Fake f=new Fake();
        assert f.request(NONE)==Result.CANCELLED && f.request(21)==Result.CANCELLED;
        assert f.reads==0 && f.writes==0;
        assert f.request(0)==Result.SENT && f.level==0 && f.original==NONE;
        assert f.request(0)==Result.MATCHED && f.original==0;
        assert f.reads==2 && f.writes==1;
        assert f.request(20)==Result.SENT && f.level==20 && f.original==0;
        assert apply(f,6,false,n->f.connected=false)==Result.CANCELLED;
        assert f.writes==2;
        assert f.request(2)==Result.CANCELLED && f.reads==4;
        Fake denied=new Fake(){public int read(){throw new SecurityException();}};
        try{denied.request(20);throw new AssertionError();}
        catch(SecurityException expected){assert denied.writes==0;}
        System.out.println("OK DSP disabled, zero, cached target, absent reading, match, stale and denied");
    }
}
