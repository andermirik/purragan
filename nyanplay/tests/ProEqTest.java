package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static dev.univ.nyanplay.BtSession.Status;

public final class ProEqTest {
    private static final String TRACK="T:49:00000001:00000003:44100:3";
    private static BtSession session(String row){
        return BtSession.parse("{\"bt\":\"142|H "+row+" |142\"}");
    }
    private static class Fake implements ProBinding.Engine,ProBinding.Host,ProEq.Writer {
        final List<String> operations=new ArrayList<>();
        int creates,reads,closed,checks;
        boolean active,failed;
        BtSession before=session(TRACK),after=session(TRACK+" E:49:1");
        public BtSession read(){return reads++==0?before:after;}
        public ProBinding.Engine create(int id,ProEq eq){
            assert id==49;creates++;return this;
        }
        public void enable(){active=true;}
        public boolean controlled(){return active;}
        public int matchedBands(ProEq target){checks++;return failed?9:10;}
        public void input(float value){operations.add("in"+value);}
        public void band(int band,float value){
            if(failed)throw new IllegalStateException();
            operations.add("b"+band+"="+value);
        }
        public void update(ProEq previous,ProEq current){current.update(previous,this);}
        public void close(){closed++;active=false;}
    }

    public static void main(String[] args)throws Exception{
        if(args.length>0){System.out.println(BtSession.COMMAND);return;}
        ProEq p=ProEq.Profile.PURR.eq,flat=new ProEq(new int[10]);
        for(ProEq.Profile preset:ProEq.Profile.values()){
            assert ProEq.decode(preset.eq.encode()).same(preset.eq);
            assert ProEq.restore(preset.eq.key(),preset.eq.encode())==preset.eq;
            ProEq custom=new ProEq(preset.eq.mode,preset.eq.steps());
            assert !custom.sameChoice(preset.eq);
            assert ProEq.restore(custom.key(),custom.encode()).sameChoice(custom);
            assert ProEq.restore(null,custom.encode()).mode==null;
            assert ProEq.restore("damaged",custom.encode())==null;
            for(int i=0;i<ProEq.COUNT;i++)assert preset.eq.gain(i)+preset.eq.input()<=-1;
        }
        for(int sr:new int[]{44100,48000}){
            int block=1,last=-1;
            while(block<sr*ProEq.FRAME_MS/1000)block*=2;
            for(int f:ProEq.UPPER_HZ){
                int bin=Math.min(block/2,Math.round((float)f*block/sr));
                assert bin>last;last=bin;
            }
            assert last==block/2;
        }
        assert p.input()==-3.5f && flat.input()==-1;
        assert p.encode().equals("0,5,2,-3,-1,0,2,1,1,1");
        assert ProEq.Band.values().length==ProEq.COUNT;
        for(ProEq.Band band:ProEq.Band.values()){
            assert !band.name.isEmpty() && band.frequency.endsWith("Гц");
            assert band.hint.contains("↑") && band.hint.contains("↓");
        }
        assert ProEq.decode("0,0,9")==null && ProEq.decode("1,0,0,0,0,0,0,0,0,25")==null;
        assert session(TRACK).id==49 && session(TRACK).status==Status.READY;
        assert session(TRACK.replace("44100:3","44100:0")).status==Status.IDLE;
        assert session(TRACK.replace("T:","TF:")).status==Status.FAST;
        assert session(TRACK.replace(":49:",":0:")).status==Status.UNKNOWN;
        assert session(TRACK.replace("03:","01:")).status==Status.UNKNOWN;
        assert session(TRACK+" "+TRACK).status==Status.MULTIPLE;
        assert BtSession.parse("{\"bt\":\"13|H "+TRACK+" |14\"}").status==Status.UNKNOWN;
        assert BtSession.parse("ROOT_UNAVAILABLE").status==Status.UNAVAILABLE;
        ProBinding b=new ProBinding();
        Fake f=new Fake();
        assert b.attach(f,flat,()->true)==Status.READY && f.reads==2 && f.active;
        assert b.attach(f,flat,()->true)==Status.READY && f.operations.isEmpty() && f.creates==1;
        assert f.checks==0;
        assert b.attach(f,flat,()->true,true)==Status.READY && f.checks==1 && f.creates==1;
        ProBinding wake=new ProBinding();
        Fake reset=new Fake(){
            public BtSession read(){return reads++==0 || closed==1 && creates==1?before:after;}
        };
        assert wake.attach(reset,flat,()->true)==Status.READY;
        reset.failed=true;
        assert wake.attach(reset,flat,()->true,true)==Status.READY;
        assert reset.closed==1 && reset.creates==2 && reset.checks==1 && reset.reads==5;
        int checkpoint=f.reads;
        assert b.inspect(f.after,flat).contains("10 из 10");
        f.failed=true;
        assert b.inspect(f.after,flat).contains("9 из 10");
        f.failed=false;
        assert !b.inspect(f.before,flat).contains("10 из 10");
        assert !b.inspect(session(TRACK.replace(":49:",":51:")),flat).contains("10 из 10");
        assert f.reads==checkpoint && f.operations.isEmpty() && f.closed==0 && f.creates==1 && f.active;
        assert b.attach(f,flat,()->f.reads==checkpoint)==Status.IDLE && f.active && f.closed==0;
        assert b.attach(f,flat,()->false)==Status.IDLE && f.active && f.reads==checkpoint+1;
        ProEq boost=new ProEq(0,0,0,0,0,0,0,0,0,5);
        assert b.attach(f,boost,()->true)==Status.READY;
        assert f.operations.equals(Arrays.asList("in-3.5","b9=2.5"));
        f.operations.clear();
        assert b.attach(f,flat,()->true)==Status.READY;
        assert f.operations.equals(Arrays.asList("b9=0.0","in-1.0"));
        f.failed=true;
        try{b.attach(f,p,()->true);throw new AssertionError();}
        catch(IllegalStateException expected){assert !f.active && f.closed==1;}
        for(String row:new String[]{"",TRACK.replace(":49:",":57:"),TRACK+" E:49:2",TRACK}){
            Fake stale=new Fake();stale.after=session(row);
            assert b.attach(stale,p,()->true)!=Status.READY && stale.closed==1 && !stale.active;
        }
        Fake conflict=new Fake();
        conflict.before=session(TRACK+" E:49:1");
        assert b.attach(conflict,p,()->true)==Status.CONFLICT && conflict.creates==0;
        Fake cancelled=new Fake();
        assert b.attach(cancelled,p,()->cancelled.reads<2)==Status.IDLE && cancelled.closed==1;
        assert b.attach(cancelled,p,()->false)==Status.IDLE && cancelled.reads==2;
        System.out.println("OK Bluetooth EQ: 10 bands, stereo music only, FAST, lost session, foreign chain, delta, headroom, cancellation");
    }
}
