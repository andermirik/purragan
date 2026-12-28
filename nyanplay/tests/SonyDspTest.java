package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SonyDspTest {
    private static class Fake implements SonyDsp.Port {
        int[] values={3,4,10,9,6};
        final List<String> writes=new ArrayList<>();
        String saved;
        int reads,backups,fail=-1;
        boolean denied,manualOnly;
        public int read(int area){reads++;return values[area];}
        public void write(int area,int value){
            assert saved!=null || (manualOnly && area==SonyDsp.EFFECT);
            writes.add(area+"="+value);
            if(area!=fail)values[area]=value;
        }
        public void waitForCallback(){}
        public void remember(String state){
            if(denied)throw new SecurityException();
            saved=state;
            backups++;
        }
        void run(int effect)throws Exception{
            writes.clear();reads=0;backups=0;
            SonyDsp.apply(this,effect,0,saved,false);
        }
    }
    public static void main(String[] args)throws Exception{
        byte[] config=new byte[34];
        assert !SonyDsp.supported(null) && !SonyDsp.supported(new byte[8]);
        config[8]=(byte)128;
        assert !SonyDsp.supported(config);
        config[33]=16;
        assert SonyDsp.supported(config);
        Fake stock=new Fake();stock.manualOnly=true;
        SonyDsp.apply(stock,0,3,null,false);
        assert stock.writes.isEmpty() && stock.reads==1;
        SonyDsp.apply(stock,0,2,null,false);
        assert stock.writes.equals(Arrays.asList("0=2")) && stock.saved==null;
        assert SonyDsp.describe(stock.values,null,2).contains("совпадает");
        int[] manualBase=stock.values.clone();stock.manualOnly=false;
        SonyDsp.apply(stock,4,2,null,false);
        assert stock.values[0]==2 && stock.saved!=null;
        assert SonyDsp.describe(stock.values,ProEq.Profile.GALLOP.eq,2).contains("совпадает");
        stock.writes.clear();
        SonyDsp.apply(stock,3,2,stock.saved,false);
        assert stock.writes.isEmpty();
        SonyDsp.apply(stock,0,4,stock.saved,false);
        manualBase[0]=4;
        assert Arrays.equals(stock.values,manualBase) && stock.saved==null;
        Fake car=new Fake();
        int[] initial=car.values.clone();
        car.run(2);
        assert car.writes.equals(Arrays.asList("1=7","2=8","3=8","4=8","0=2"));
        int changed=car.reads;
        car.run(2);
        assert car.writes.isEmpty() && car.reads==5 && car.backups==0;
        int[] live=SonyDsp.read(car);
        assert SonyDsp.describe(live,ProEq.Profile.PURR.eq,0).contains("совпадает");
        assert SonyDsp.describe(live,ProEq.Profile.GALLOP.eq,0).contains("отличается");
        assert car.writes.isEmpty() && car.reads==10 && car.backups==0;
        car.run(4);
        assert car.writes.equals(Arrays.asList("0=4"));
        int effectReads=car.reads;
        car.values[3]=11; // HU reset on wake
        car.run(4);
        assert car.writes.equals(Arrays.asList("3=8"));
        car.run(0);
        assert Arrays.equals(initial,car.values) && car.saved==null;
        car.run(0);
        assert car.reads==0 && car.writes.isEmpty();
        car.run(2);
        car.values[4]=13;car.values[0]=4;
        car.run(0);
        assert car.values[4]==13 && car.values[0]==4 && car.writes.isEmpty();
        car.run(2);
        SonyDsp.apply(car,0,0,car.saved,true);
        assert car.values[4]==8 && car.values[0]==4;
        car=new Fake();
        car.denied=true;
        try{car.run(2);throw new AssertionError();}catch(SecurityException expected){}
        assert car.writes.isEmpty();
        car.denied=false;car.fail=3;
        try{car.run(4);throw new AssertionError();}catch(SonyDsp.Unconfirmed expected){}
        assert car.saved!=null && car.writes.equals(Arrays.asList("1=7","2=8","3=8"));
        car.fail=-1;car.run(0);
        assert Arrays.equals(car.values,initial);
        car.run(4);
        car.fail=0;
        try{car.run(2);throw new AssertionError();}catch(SonyDsp.Unconfirmed expected){}
        car.fail=-1;car.run(0);
        assert Arrays.equals(car.values,initial);
        car.run(4);
        car.run(2);
        car.values[0]=4; // user manually selected the old mode after success
        car.run(0);
        assert car.values[0]==4;
        car.values[0]=-1;
        try{car.run(3);throw new AssertionError();}catch(SonyDsp.NotReady expected){}
        assert car.writes.isEmpty() && car.backups==0;
        System.out.println("OK Sony DSP: all changed "+changed+" reads/5 writes, unchanged 5/0, effect only "+
                effectReads+"/1, partial failure, restore, GUI conflict, denial, wake");
    }
}
