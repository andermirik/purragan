"""Exercise the actual C281 balance transaction with a delayed, in-memory MCU."""
from pathlib import Path
import subprocess
import tempfile

root=Path(__file__).resolve().parents[1]
src=(root/"CabinPanel.java").read_text()
touch=src[src.index("        private float at("):src.index("        @Override protected void onDraw")]
test="""
package dev.univ.nyanplay;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class CabinTest implements CabinBalance.Port {
    static class MotionEvent {
        static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5;
        int action,x,y;
        MotionEvent(int action,int x,int y){this.action=action;this.x=x;this.y=y;}
        int getActionMasked(){return action;}
        int getX(){return x;}
        int getY(){return y;}
    }
    interface Touch {boolean onTouchEvent(MotionEvent event);}
    static class Seats implements Touch {
        boolean pressed,drag,held;
        float touchX,touchY;
        int requests;
        CabinBalance current=CabinBalance.CENTER,draft=current;
        int getWidth(){return 318;}
        int px(int size){return size;}
        Seats getParent(){return this;}
        void requestDisallowInterceptTouchEvent(boolean value){held=value;}
        boolean isEnabled(){return true;}
        void render(){}
        void run(CabinBalance target){cancel();current=draft=target;requests++;}
        void event(int action,int x,int y){onTouchEvent(new MotionEvent(action,x,y));}
"""+touch+"""
    }
    int[] values={1,105,159};
    int reads,waits,pending=-1,next,blocked=-1;
    List<String> writes=new ArrayList<>();

    public int read(int area){reads++;return values[area];}
    public void write(int area,int value){
        assert area==0 || values[0]==1;
        assert pending<0;
        writes.add(area+"="+value);
        if(area!=blocked){pending=area;next=value;}
    }
    public void waitForCallback(){
        if(pending>=0)values[pending]=next;
        pending=-1;
        waits++;
    }
    public static void main(String[] args)throws Exception{
        Seats seats=new Seats();
        seats.event(0,159,159);
        for(int i=1;i<=100;i++)seats.event(2,159+i,159-i);
        assert seats.held && seats.requests==0 && !seats.draft.same(seats.current);
        seats.event(3,259,59);
        seats.event(1,259,59);
        assert !seats.held && seats.draft==seats.current && seats.requests==0;
        seats.event(0,70,200);
        seats.event(2,70,50);
        seats.event(1,70,50);
        assert seats.requests==0; // scrolling outside the handle
        seats.event(0,159,159);
        seats.event(2,200,119);
        seats.event(1,239,79);
        assert seats.requests==1 && seats.current.x>128 && seats.current.y<128;
        seats.event(0,24,294);
        seats.event(1,24,294);
        assert seats.requests==2 && seats.current.x==1 && seats.current.y==255;
        byte[] config=new byte[9];
        assert !CabinBalance.supported(0,config);
        config[8]=(byte)128;
        assert CabinBalance.supported(0,config) && !CabinBalance.supported(1,config);
        assert !CabinBalance.supported(-1,null) && !CabinBalance.supported(0,new byte[8]);
        assert CabinBalance.PROPERTY==692076557;
        CabinTest car=new CabinTest();
        CabinBalance saved=CabinBalance.read(car);
        assert saved.x==159 && saved.y==105 && car.writes.isEmpty();
        for(int i=0;i<1000;i++)assert CabinBalance.apply(car,saved,saved).same(saved);
        assert car.writes.isEmpty() && car.waits==0;
        CabinBalance driver=CabinBalance.apply(car,saved,CabinBalance.DRIVER);
        assert driver==CabinBalance.DRIVER && car.writes.equals(Arrays.asList("0=2"));
        assert car.values[1]==105 && car.values[2]==159;
        CabinBalance all=CabinBalance.apply(car,driver,CabinBalance.ALL);
        assert all==CabinBalance.ALL && car.writes.equals(Arrays.asList("0=2","0=3"));
        car.writes.clear();
        CabinBalance x=CabinBalance.apply(car,all,CabinBalance.manual(100,105));
        assert car.writes.equals(Arrays.asList("0=1","2=100"));
        car.writes.clear();
        int reads=car.reads;
        CabinBalance y=CabinBalance.apply(car,x,CabinBalance.manual(100,70));
        int axisReads=car.reads-reads;
        assert car.writes.equals(Arrays.asList("1=70"));
        car.writes.clear();
        CabinBalance center=CabinBalance.apply(car,y,CabinBalance.CENTER);
        assert car.writes.equals(Arrays.asList("2=128","1=128"));
        car.writes.clear();
        car.values[2]=67;
        try{CabinBalance.apply(car,center,driver);throw new AssertionError();}
        catch(IllegalStateException expected){}
        assert car.writes.isEmpty();
        car.values[2]=0;
        try{CabinBalance.read(car);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        car.values[0]=4;
        try{CabinBalance.read(car);throw new AssertionError();}
        catch(IllegalStateException expected){}
        car.values[0]=2;
        car.blocked=0;
        try{CabinBalance.apply(car,driver,center);throw new AssertionError();}
        catch(IllegalStateException expected){}
        assert car.writes.equals(Arrays.asList("0=1"));
        car=new CabinTest();
        car.blocked=2;
        try{CabinBalance.apply(car,saved,center);throw new AssertionError();}
        catch(IllegalStateException expected){}
        assert car.writes.equals(Arrays.asList("2=128")) && car.waits==9;
        System.out.println("OK cabin balance: presets preserve axes, 1000 no-op, one axis "+axisReads+
                " reads / 1 write, center, stale, invalid, timeout and partial update");
    }
}
"""
with tempfile.TemporaryDirectory() as work:
    stub=Path(work,"CabinTest.java")
    stub.write_text(test)
    subprocess.run(["javac","--release","8","-Xlint:-options","-d",work,root/"CabinBalance.java",stub],check=True)
    subprocess.run(["java","-ea","-cp",work,"dev.univ.nyanplay.CabinTest"],check=True)
