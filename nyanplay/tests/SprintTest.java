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
        assert r.phase==Sprint.Phase.RUNNING && r.recovering() && Double.isNaN(r.kmh);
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
        r=ready();send(r,.2,2);send(r,.8,4);assert r.measuring() && r.estimated && r.gapRecovered;
        r=ready();send(r,.2,2);send(r,.8,6);assert !r.measuring();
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
        send(r,.45,99);assert !r.rolling();send(r,.5,99);send(r,.55,99);assert !r.rolling();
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
        send(r,16.1,110);assert !r.fromRoll && r.rolling() && r.attempt==1;near(recorded[0],16.025);
        // Missing/malformed samples can bridge within 500ms. Explicit invalidity
        // and available zero/sub-100 readings are real measurement boundaries.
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
            if(fault==0 || fault==4){
                near(r.hundred,10);near(r.twoHundred,10);near(r.elapsed,Math.sqrt(288));
            }else if(fault==1 || fault==2 || fault==3){
                assert r.phase==Sprint.Phase.STOPPED && r.hundred==0:
                        "known-invalid interval or a real stop cannot yield standing 0-100";
            }else{
                // The second real dip is 99 at20s, followed by201 at20.1s.
                // This new crossing contains the entire independent100-200 split.
                near(r.hundred,10);near(r.twoHundred,.1*100/102.);
                assert r.phase==Sprint.Phase.FINISHED && r.elapsed>Math.sqrt(288):
                        "available lower speeds must affect actual distance integration";
            }
        }
        r=ready();send(r,.1,10);r.validity(false);send(r,.2,200);send(r,.4,250);
        r.expire(ns(.601));assert !r.measuring() && r.hundred==0;
        r=ready();send(r,.1,10);send(r,.2,0);send(r,.2,0);assert !r.measuring();
        send(r,.3,0);assert !r.measuring();near(r.elapsed,.2);
        r=ready();send(r,.1,5);send(r,.2,Double.NaN);send(r,.6,30);
        assert r.measuring();near(r.elapsed,.6);
        r=ready();send(r,.1,5);send(r,.2,Double.NaN);send(r,.601,30);
        assert !r.measuring() && r.attempt==1;
        r=ready();send(r,.1,99);send(r,.2,101);send(r,.3,99);send(r,.4,103);
        assert r.rolling();near(r.rollingTime,.075);
        r.gear(1);assert !r.measuring();

        for(int low:new int[]{0,99}){
            r=ready();send(r,.1,99);send(r,.2,101);
            send(r,.25,low);send(r,.3,low);
            assert !r.rolling();near(r.kmh,low);
            assert low==0?!r.measuring():r.measuring();
            send(r,.35,104);
            if(low==0){assert !r.rolling();near(r.rollingTime,0);} // unconfirmed zero cannot be a new 100 crossing
            else near(r.rollingTime,(104-100)*.05/(104-low));
            assert r.attempt==1;
        }
        // Open at rest, already in D. Android may reorder initial property delivery.
        for(String order:new String[]{"SGV","SVG","VGS","VSG","GSV","GVS"}){
            r=new Sprint(()->{});
            r.resetFeed("wait","valid");
            for(char event:order.toCharArray()){
                if(event=='S')send(r,0,0);
                if(event=='V')r.validity(true);
                if(event=='G')r.gear(3);
            }
            assert r.ready():order;
            for(int i=1;i<=60;i++)send(r,i*.05,i*.6);
            assert r.attempt==1 && r.measuring() && !r.estimated:order;
            near(r.elapsed,3);near(r.metres,15);
        }
        r=new Sprint(()->{});r.validity(true);r.gear(0);send(r,0,0);
        assert !r.ready();r.gear(3);assert r.ready();send(r,.1,4);assert r.measuring();
        r=ready();send(r,.1,Double.NaN);send(r,.2,4);assert r.measuring();near(r.elapsed,.2);
        r=ready();r.expire(ns(5));assert !r.ready() && r.quietZero && !r.retry();
        send(r,5.1,1);send(r,5.2,3);assert r.estimated && r.measuring();
        near(r.elapsed,.1);near(r.metres,.2/3.6);
        for(boolean firstSpeed:new boolean[]{false,true}){
            r=new Sprint(()->{});r.resetFeed("opening","waiting");
            if(firstSpeed)r.sample(ns(0),ns(5),0);
            r.gear(3);r.validity(true);
            if(!firstSpeed)r.sample(ns(0),ns(5),0);
            assert !r.ready() && r.quietZero && Double.isNaN(r.kmh);
            send(r,5.1,1);send(r,5.2,3);assert r.measuring() && r.estimated;
            near(r.elapsed,.1);
        }
        r=new Sprint(()->{});r.resetFeed("opening","waiting");r.gear(3);r.validity(true);
        r.sample(ns(0),ns(5),0);r.unavailable("error");send(r,5.1,3);assert !r.measuring();
        r=ready();send(r,4,3);assert r.estimated && r.measuring();near(r.elapsed,0);
        r=ready();send(r,4,30);assert r.measuring() && r.estimated;near(r.elapsed,0);
        r=ready();r.expire(ns(2));r.resetFeed("lost","waiting");r.gear(3);r.validity(true);
        send(r,3,2);send(r,3.1,5);assert !r.measuring();
        r=ready();r.expire(ns(2));r.unavailable("lost");send(r,3,3);assert !r.measuring();
        r=ready();r.gear(1);send(r,.1,0);r.gear(3);send(r,.2,6);assert !r.measuring();
        r=new Sprint(()->{});r.validity(true);send(r,0,0);send(r,.1,2);
        r.gear(3);send(r,.2,4);assert !r.measuring();
        r=new Sprint(()->{});r.gear(3);r.validity(true);
        send(r,0,30);send(r,.1,0);assert !r.ready();send(r,.2,35);assert !r.measuring();
        send(r,.3,0);send(r,.4,0);assert r.ready();send(r,.5,4);assert r.measuring();
        System.out.println("OK D start: six event orders, single zero, 15m, sparse idle, reverse, false zero, disconnect");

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
