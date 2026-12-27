package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.List;
import static dev.univ.nyanplay.SoundEq.*;

public class SoundEqTest {
    private static class Amp implements Port {
        int part,mode,pending=-1,waits,fail=-1;
        float[] raw=new float[6];
        List<String> writes=new ArrayList<>();
        boolean timeout;
        Amp(int part){
            this.part=part;
            mode=part==1?0:1;
            java.util.Arrays.fill(raw,Float.NaN);
            for(int i=0;i<3;i++)raw[(part==1?5:4)-i]=part==1?7:8;
        }
        public int part(){return part;}
        public int mode(){return mode;}
        public float read(int band){return raw[band];}
        public void mode(int value){writes.add("m"+value);pending=value;}
        public void write(int band,int value){
            assert mode==7 && pending==-1;
            writes.add(band+"="+value);
            if(fail!=band)raw[part==1?band:band-1]=value;
        }
        public void waitForCallback(){
            waits++;
            if(!timeout && pending!=-1){mode=pending;pending=-1;}
        }
    }
    interface Action { void run()throws Exception; }
    private static void reject(Action action)throws Exception{
        try{action.run();throw new AssertionError();}
        catch(IllegalStateException | IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        for(int p:new int[]{0,1}){
            Amp amp=new Amp(p);
            State initial=read(amp);
            assert initial.name().equals("Стандарт") && amp.writes.isEmpty();
            State t=initial.custom(Profile.PURR.levels());
            assert apply(amp,initial,t).same(t);
            assert amp.writes.toString().equals(p==1?"[m7, 5=9, 3=8]":"[m7, 5=10, 3=9]");
            amp.writes.clear();
            apply(amp,t,t);
            assert amp.writes.isEmpty();
            State edit=t.custom(new int[]{2,-7,1});
            apply(amp,t,edit);
            assert amp.writes.size()==1 && amp.writes.get(0).equals(p==1?"4=0":"4=1");
            amp.writes.clear();
            assert apply(amp,edit,initial).same(initial);
            assert amp.writes.size()==4 && amp.writes.get(3).equals("m"+initial.mode);
            amp.writes.clear();
            amp.mode+=2;
            reject(()->apply(amp,initial,t));
            assert amp.writes.isEmpty();
            apply(amp,read(amp),initial);
            assert amp.writes.size()==1 && amp.mode==initial.mode;
            amp.writes.clear();
            amp.timeout=true;
            reject(()->apply(amp,initial,t));
            assert amp.writes.size()==1 && amp.writes.get(0).equals("m7");
            amp.timeout=false;
            amp.fail=3;
            reject(()->apply(amp,initial,t));
            assert amp.writes.size()==4;
            amp.fail=-1;
            assert apply(amp,read(amp),initial).same(initial);
            for(float invalid:new float[]{Float.NaN,7.5f,-1,16}){
                amp.raw[4]=invalid;
                reject(()->read(amp));
            }
        }
        Amp unknown=new Amp(1);
        unknown.mode=6;
        reject(()->read(unknown));
        unknown.part=-1;
        reject(()->read(unknown));
        assert unknown.writes.isEmpty();
        System.out.println("OK EQ both amps, custom, presets, no-op, stale, timeout, partial failure, restore");
    }
}
