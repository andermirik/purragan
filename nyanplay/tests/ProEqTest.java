package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static dev.univ.nyanplay.BtSession.Status;

public final class ProEqTest {
    private static final String TRACK="T:49:00000001:00000003:44100:3";
    private static final String DP=" I:7 S:49 Y:7261676f-6d75-7369-6364-28e2fd3ac39e C:1";
    private static final String TAP=" I:8 S:49 Y:e46b26a0-dddd-11db-8afd-0002a5d5c51b C:1";
    private static final String EQ=" I:9 S:49 Y:0bed4300-ddd6-11db-8f34-0002a5d5c51b C:1";
    private static BtSession session(String row){
        return BtSession.parse("{\"bt\":\"142|H "+row+" |142\"}");
    }
    private static class Fake implements ProBinding.Engine,ProBinding.Host,ProEq.Writer {
        final List<String> operations=new ArrayList<>();
        int creates,reads,closed,checks;
        boolean active,failed,legacy;
        public boolean protectedBands(){return !legacy;}
        BtSession before=session(TRACK),after=session(TRACK+" E:49:1"+DP);
        public int handle(){return 7;}
        public BtSession read(){return reads++==0?before:after;}
        public ProBinding.Engine create(int id,int rate,ProEq eq){
            assert id==49 && rate==44100;creates++;return this;
        }
        public void enable(){active=true;}
        public void duck(int percent){operations.add("duck"+percent);}
        boolean lost; public boolean ownsEffect(){return !lost;} public boolean controlled(){return active && !lost;}
        public int matchedBands(ProEq target){checks++;return failed?9:10;}
        public void input(float value){operations.add("in"+value);}
        public void band(int band,float value){
            if(failed)throw new IllegalStateException();
            operations.add("b"+band+"="+value);
        }
        public void update(ProEq previous,ProEq current){current.update(previous,this,!legacy);}
        public void close(){closed++;active=false;}
    }

    public static void main(String[] args)throws Exception{
        assert ProEq.duckGain(0)==0 && ProEq.duckGain(100)==-96;
        assert Math.abs(ProEq.duckGain(75)+12.0412)<.001;
        for(int i=1;i<=100;i++)assert ProEq.duckGain(i)<ProEq.duckGain(i-1);
        if(args.length>0){System.out.println(BtSession.COMMAND);return;}
        for(boolean lost:new boolean[]{false,true}){
            Fake effect=new Fake(){
                public BtSession read(){reads++;return creates==closed?before:after;}
            };
            ProBinding restored=new ProBinding();
            assert restored.attach(effect,ProEq.Profile.PURR.eq,()->true)==Status.READY;
            effect.active=false;effect.lost=lost;
            Status result=restored.attach(effect,ProEq.Profile.PURR.eq,()->true,true);
            assert result==(lost?Status.CONFLICT:Status.READY);
            assert effect.creates==(lost?1:2) && effect.reads==(lost?3:5);
        }
        ProEq p=ProEq.Profile.PURR.eq,flat=new ProEq(new int[10]);
        for(ProEq.Profile preset:ProEq.Profile.values()){
            assert ProEq.decode(preset.eq.encode()).same(preset.eq);
            assert ProEq.restore(preset.eq.key(),preset.eq.encode())==preset.eq;
            ProEq custom=new ProEq(preset.eq.mode,preset.eq.steps());
            assert !custom.sameChoice(preset.eq);
            assert ProEq.restore(custom.key(),custom.encode()).sameChoice(custom);
            assert ProEq.restore(null,custom.encode()).mode==null;
            assert ProEq.restore("damaged",custom.encode())==null;
            for(int i=0;i<ProEq.COUNT;i++)assert preset.eq.gain(i)+preset.eq.input(false)<=(preset==ProEq.Profile.FLAT?0:-1);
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
        assert p.input(false)==-2 && flat.input(false)==0;
        assert p.input(true)==-2.25f && flat.input(true)==p.input(true);
        assert ProEq.edge(0,22050)==354 && ProEq.edge(1,22050)==2828;
        assert ProEq.edge(2,22050)==22050 && ProEq.edge(2,24000)==24000;
        for(int v=-1;v<=21;v++){
            assert ProEq.Profile.FLAT.eq.compensation(v)==0;
            int lift=p.compensation(v);
            assert lift==(v<1 || v>=14?0:v<=6?8:14-v);
            ProEq q=p.compensated(lift);
            assert q.input(true)==p.input(true) && q.gain(5)==p.gain(5);
            assert q.gain(1)==p.gain(1)+lift*.5f;
            assert q.gain(8)==p.gain(8)+Math.round(.5f*lift)*.5f;
        }
        assert p.compensated(8).encode().equals("4,10,5,-1,0,0,1,1,4,2");
        assert p.compensated(4).encode().equals("2,6,3,-1,0,0,1,1,2,1");
        assert ProEq.threshold(0)==-11.5f && ProEq.threshold(1)==-16 && ProEq.threshold(2)==-16;
        for(int band=0;band<ProEq.COUNT;band++){
            Fake writer=new Fake();
            ProEq before=flat;
            for(int gain=1;gain<=ProEq.LIMIT;gain++){
                int[] steps=flat.steps();steps[band]=gain;
                ProEq next=new ProEq(steps);
                next.update(before,writer,true);
                assert writer.operations.equals(Arrays.asList("b"+band+"="+next.gain(band)));
                writer.operations.clear();
                before=next;
            }
        }
        assert new ProEq(24,24,24,0,0,0,0,0,24,24).compensated(8).gain(1)==12;
        assert p.encode().equals("0,2,1,-1,0,0,1,1,0,0");
        assert ProEq.restore("PURR","0,5,2,-3,-1,0,2,1,1,1")==p;
        assert ProEq.restore("STEREO","0,5,2,-3,-1,0,2,1,1,1").input(false)==-3.5f;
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
        assert !Status.IDLE.restoreStock(false) && !Status.READY.restoreStock(false);
        for(Status unavailable:new Status[]{Status.MULTIPLE,Status.UNAVAILABLE,Status.UNKNOWN}){
            assert unavailable.uncertain() && !unavailable.restoreStock(true) && unavailable.restoreStock(false);
        }
        assert Status.FAST.restoreStock(false) && Status.CONFLICT.restoreStock(false);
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
        for(boolean replaced:new boolean[]{false,true}){
            ProBinding restored=new ProBinding();
            Fake missing=new Fake(){
                public BtSession read(){
                    int n=reads++;
                    return n==0 || n==2 || n==3 && !replaced?before:after;
                }
            };
            assert restored.attach(missing,flat,()->true)==Status.READY;
            assert restored.attach(missing,flat,()->true,true)==(replaced?Status.CONFLICT:Status.READY);
            assert missing.closed==1 && missing.creates==(replaced?1:2);
        }
        assert wake.duck(38);
        assert wake.duck(38);
        assert reset.operations.equals(Arrays.asList("duck38"));
        wake.release();
        Fake fresh=new Fake();
        assert wake.attach(fresh,flat,()->true)==Status.READY;
        assert wake.duck(0) && wake.duck(0);
        assert fresh.operations.equals(Arrays.asList("duck38","duck0"));
        assert fresh.reads==2 && fresh.creates==1;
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
        assert f.operations.equals(Arrays.asList("b9=2.5")) : f.operations;
        f.operations.clear();
        assert b.attach(f,flat,()->true)==Status.READY;
        assert f.operations.equals(Arrays.asList("b9=0.0"));
        f.operations.clear();
        f.legacy=true;
        assert b.attach(f,boost,()->true)==Status.READY;
        assert b.step(boost,8)==0;
        assert f.operations.equals(Arrays.asList("in-3.5","b9=2.5"));
        f.operations.clear();
        assert b.attach(f,flat,()->true)==Status.READY;
        assert f.operations.equals(Arrays.asList("b9=0.0","in0.0"));
        f.failed=true;
        try{b.attach(f,p,()->true);throw new AssertionError();}
        catch(IllegalStateException expected){assert !f.active && f.closed==1;}
        for(String row:new String[]{"",TRACK.replace(":49:",":57:"),TRACK+" E:49:2"+TAP+EQ,TRACK+" E:49:1"+DP.replace("I:7","I:17"),TRACK}){
            Fake stale=new Fake();stale.after=session(row);
            assert b.attach(stale,p,()->true)!=Status.READY && stale.closed==1 && !stale.active;
        }
        ProBinding live=new ProBinding();
        Fake music=new Fake();
        assert live.attach(music,p,()->true)==Status.READY;
        int reads=music.reads;
        for(int i=1;i<=8;i++)assert live.step(p,8)==i;
        for(String event:music.operations)assert !event.startsWith("in") : event;
        music.operations.clear();
        for(int i=0;i<1000;i++)assert live.step(p,8)==8;
        assert music.reads==reads && music.operations.isEmpty() && music.creates==1;
        assert live.attach(music,p,()->true,true)==Status.READY && music.operations.isEmpty();
        assert live.step(p,0)==7;
        assert live.attach(music,ProEq.Profile.FLAT.eq,()->true)==Status.READY;
        assert live.step(ProEq.Profile.FLAT.eq,0)==0;
        music.failed=true;
        try{live.step(p,8);throw new AssertionError();}
        catch(IllegalStateException expected){assert !music.active && music.closed==1;}
        assert live.step(p,8)==0;
        Fake conflict=new Fake();
        conflict.before=session(TRACK+" E:49:1"+DP);
        for(String chain:new String[]{" E:49:1"+EQ," E:49:1"+TAP," E:49:2"+EQ+TAP," E:49:2"," E:90:1"+DP.replace("S:49","S:90")}){
            ProBinding shared=new ProBinding();
            Fake processor=new Fake();
            processor.before=session(TRACK+chain);
            processor.after=session(TRACK+" E:49:3"+EQ+DP+TAP);
            assert shared.attach(processor,p,()->true)==Status.READY;
            assert processor.after.analyzerBusy && processor.after.identified;
            assert shared.duck(38) && shared.duck(0);
            processor.after=session(TRACK+" E:49:2"+DP+EQ);
            assert shared.attach(processor,p,()->true,true)==Status.READY;
            assert processor.creates==1 && !processor.after.analyzerBusy;
            assert shared.inspect(processor.after,p).contains("10 из 10");
        }
        ProBinding restart=new ProBinding();
        Fake broken=new Fake(){public void duck(int percent){throw new IllegalStateException();}};
        assert restart.attach(broken,p,()->true)==Status.READY;
        assert !restart.duck(38) && broken.closed==1;
        Fake rejected=new Fake(){public void duck(int n){throw new IllegalStateException();}};
        try{restart.attach(rejected,p,()->true);throw new AssertionError();}
        catch(IllegalStateException expected){assert rejected.closed==1;}
        assert !restart.duck(0) && restart.duck(0);
        assert restart.attach(new Fake(),p,()->true)==Status.READY;
        restart.release();
        assert restart.duck(38);
        Fake replacement=new Fake();
        assert restart.attach(replacement,p,()->true)==Status.READY;
        assert restart.duck(0) && replacement.operations.equals(Arrays.asList("duck38","duck0"));
        assert !session(TRACK+" E:49:1"+TAP.replace("S:49","S:10")).identified;
        assert !session(TRACK+" E:49:2"+TAP+TAP).identified;
        BtSession partial=session(TRACK+" E:49:2"+(TAP+DP).replace(" S:"," X S:"));
        assert !partial.identified && partial.analyzerBusy && partial.processorBusy;
        assert b.attach(conflict,p,()->true)==Status.CONFLICT && conflict.creates==0;
        Fake cancelled=new Fake();
        assert b.attach(cancelled,p,()->cancelled.reads<2)==Status.IDLE && cancelled.closed==1;
        assert b.attach(cancelled,p,()->false)==Status.IDLE && cancelled.reads==2;
        System.out.println("OK Bluetooth EQ: 10 bands, stereo music only, FAST, lost session, foreign chain, delta, headroom, cancellation");
    }
}
