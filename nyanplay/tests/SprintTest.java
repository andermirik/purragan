package dev.univ.nyanplay;
public class SprintTest {
    static long ns(double t){return 1_000_000_000L+Math.round(t*1e9);}
    static void send(Sprint r,double t,double v){r.sample(ns(t),ns(t),v);}
    static Sprint ready(){
        Sprint r=new Sprint(()->{});
        assert !r.measuring();
        r.gear(3);r.validity(true);
        send(r,-.4,0);send(r,0,0);
        assert r.stationary();
        return r;
    }
    static void near(double n,double expected){
        if(Math.abs(n-expected)>1e-6 || !Double.isFinite(n))throw new AssertionError(n+" != "+expected);
    }
    public static void main(String[] args){
        for(double step:new double[]{.05,.10,.17,.25,.40}){
            Sprint r=ready();
            // Constant acceleration 3 m/s². Clock starts on last zero, independent of sample rate.
            for(int i=1;i<=20/step;i++)send(r,i*step,i*step*10.8);
            assert r.phase==Sprint.Phase.FINISHED;
            near(r.hundred,100/10.8);
            near(r.metres,400);
            near(r.elapsed,Math.sqrt(800/3.));
            near(r.exitKmh,r.elapsed*10.8);
            near(r.twoHundred,100/10.8);
        }
        Sprint r=ready();
        for(int i=1;i<=300;i++)send(r,.1*i,Math.min(i,72));
        assert r.phase==Sprint.Phase.FINISHED && r.hundred==0;
        near(r.elapsed,23.6);near(r.exitKmh,72);
        r=ready();
        for(int i=1;i<=110;i++)send(r,i*.1,i);
        near(r.hundred,10);
        send(r,11,0);r.sample(ns(10),ns(11),0);
        assert r.measuring();
        r.expire(ns(11.51));
        assert r.phase==Sprint.Phase.STOPPED && Double.isNaN(r.kmh);
        near(r.hundred,10); assert r.metres<400;
        send(r,12,100);assert r.phase==Sprint.Phase.STOPPED;
        send(r,12.1,0);send(r,12.5,0);
        assert r.stationary() && r.hundred>0;
        int n=r.attempt;
        send(r,12.6,1);send(r,12.7,0);
        assert r.phase==Sprint.Phase.STOPPED && n==r.attempt;
        for(int gear:new int[]{-1,0,1,2,14,15}){
            r=ready();r.gear(gear);send(r,.1,15);assert !r.measuring();
        }
        for(double v:new double[]{-5,321,Double.NaN,Double.POSITIVE_INFINITY}){
            r=ready();send(r,.1,v);assert !r.measuring() && Double.isNaN(r.kmh);
        }
        r=ready();send(r,.2,2);send(r,.8,4);assert !r.measuring();
        r=ready();r.sample(ns(.3),ns(.1),1);assert !r.measuring();
        r=ready();r.validity(false);assert !r.measuring();
        send(r,.1,0);send(r,.5,0);r.validity(true);send(r,.6,12);assert !r.measuring();
        r.unavailable("denied");r.validity(false);assert r.blocked().equals("denied");
        r=ready();r.expire(ns(.6));assert !r.measuring();
        r=ready();r.stop("cancel");send(r,.1,15);assert r.metres==0 && !r.measuring();
        r=ready();r.switchReading=1;send(r,.1,1);send(r,.2,2);send(r,.3,3);
        near(r.elapsed,.3);near(r.metres,.125);assert r.launchSwitch==1;
        r=ready();send(r,.1,1);send(r,.2,0);assert r.attempt==0;
        r=ready();r.stop("open while moving");
        send(r,.1,120);send(r,.2,135);assert !r.measuring();
        send(r,.3,99);send(r,.4,100);assert r.rolling();
        send(r,.45,99);send(r,.5,99);assert r.rolling();send(r,.55,99);assert !r.rolling();
        send(r,.6,99);send(r,.7,101);send(r,.8,151);send(r,.9,201);
        near(r.twoHundred,.248);assert r.fromRoll && r.hundred==0 && r.metres==0;
        r=ready();for(int i=1;i<=180;i++)send(r,.1*i,1.8*i);
        near(r.twoHundred,100/18.);near(r.elapsed,Math.sqrt(160));
        assert !r.measuring() && r.phase==Sprint.Phase.FINISHED;
        r=ready();for(int i=1;i<=130;i++)send(r,.1*i,i);
        assert r.rolling();r.unavailable("lost");send(r,13.1,150);send(r,13.2,205);
        assert !r.rolling() && r.twoHundred==0;near(r.hundred,10);
        r=ready();for(int i=1;i<=150;i++)send(r,.1*i,i);
        r.gear(1);r.gear(3);send(r,15.1,210);assert r.twoHundred==0;
        r=ready();
        for(int i=1;i<=2000;i++)send(r,i*.4,2);
        send(r,800.1,5);assert r.attempt==0 && r.metres==0;
        // A 400 m finish one sample before an independent rolling start must be committed.
        Sprint[] current=new Sprint[1];double[] recorded={0};
        r=new Sprint(()->{
            if(current[0].phase==Sprint.Phase.FINISHED)recorded[0]=current[0].elapsed;
        });
        current[0]=r;r.gear(3);r.validity(true);send(r,-.4,0);send(r,0,0);
        for(int i=1;i<=321;i++)send(r,i*.05,90);
        send(r,16.1,110);assert r.fromRoll && r.rolling();near(recorded[0],16.025);
        // Short gaps must not change the result, even at a split.
        for(int fault=0;fault<6;fault++){
            r=ready();
            for(int i=1;i<=210;i++){
                double t=.1*i;
                if(i==100 || i==150 || i==200){
                    switch(fault){
                        case 0:send(r,t,Double.NaN);break;
                        case 1:r.validity(false);send(r,t,0);r.validity(true);break;
                        case 2:r.gear(-1);send(r,t,250);r.gear(3);break;
                        case 3:send(r,t,0);break;
                        case 4:r.missed("error",ns(t));break;
                        case 5:send(r,t,i==100?100:99);break;
                    }
                }else send(r,t,i);
                assert r.attempt==(i<3?0:1):fault+" at "+i;
            }
            near(r.hundred,10);near(r.twoHundred,10);near(r.elapsed,Math.sqrt(288));
        }
        r=ready();send(r,.1,10);r.validity(false);send(r,.2,200);send(r,.4,250);
        r.expire(ns(.601));assert !r.measuring() && r.hundred==0;
        r=ready();send(r,.1,10);send(r,.2,0);send(r,.2,0);assert r.measuring();
        send(r,.3,0);assert !r.measuring();near(r.elapsed,.2);
        r=ready();send(r,.1,5);send(r,.2,Double.NaN);send(r,.6,30);
        assert r.measuring();near(r.elapsed,.6);
        r=ready();send(r,.1,5);send(r,.2,Double.NaN);send(r,.601,30);
        assert !r.measuring() && r.attempt==1;
        r=ready();send(r,.1,99);send(r,.2,101);send(r,.3,99);send(r,.4,103);
        assert r.rolling();near(r.rollingTime,.25);
        r.gear(1);assert !r.measuring();

        for(int low:new int[]{0,99}){
            r=ready();send(r,.1,99);send(r,.2,101);
            send(r,.25,low);send(r,.3,low);
            assert r.rolling() && r.measuring();near(r.kmh,101);
            send(r,.35,104);near(r.rollingTime,.2);assert r.attempt==1;
        }
        SprintReadout ui=new SprintReadout();
        ui.update(0,40,false);assert ui.tenths==400 && !ui.moving;
        ui.update(400,45,false);assert ui.moving;
        ui.update(510,45,false);assert ui.tenths==425;
        ui.update(620,45,false);assert ui.tenths==450 && !ui.moving;
        ui.update(700,Double.NaN,true);assert ui.tenths==450 && !ui.warning;
        ui.update(800,46,false);assert ui.tenths==460 && !ui.warning;
        for(int i=0;i<5;i++){
            ui.update(900+200*i,46,true);assert !ui.warning;
            ui.update(1000+200*i,46,false);assert !ui.warning;
        }
        ui.update(2000,Double.NaN,true);
        ui.update(2200,Double.NaN,true);assert !ui.warning && ui.tenths==-1;
        ui.update(2700,Double.NaN,true);assert ui.warning;
        ui.update(2800,0,false);assert !ui.warning && ui.tenths==0;
        System.out.println("OK display: short faults, bounded interpolation, missing samples, sustained loss, recovery");
        System.out.println("OK sprint: interpolated splits, finish below 100, stale/invalid events, stops, gear, automatic start, creep, rolling, 400 m before/after 200");
    }
}
