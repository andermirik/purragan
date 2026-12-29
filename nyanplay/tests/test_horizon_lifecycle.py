"""Run the actual activity/session callbacks with an in-memory Android UI and bridge.
The panel synchronously ticks during open(), before LaunchControl binds its session.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
tools = Path('/opt/homebrew/opt/openjdk/bin')
files = {
    'android/R': 'public class R {public static class drawable {public static int list_selector_background;}}',
    'android/os/Bundle': 'public class Bundle {}',
    'android/os/SystemClock': '''public class SystemClock {
        public static long now=10_000_000_000L;
        public static long elapsedRealtimeNanos(){return now;}
    }''',
    'android/content/Context': '''public class Context {
        public static final Context APP=new Context();
        public Context getApplicationContext(){return APP;}
    }''',
    'android/graphics/Canvas': '''public class Canvas {
        public void save(){}public void scale(float x,float y){}public void restore(){}
    }''',
    'android/view/View': '''public class View {
        public boolean enabled=true;
        public String description="";
        public interface Click {void click(View v);}
        public interface Layout {void layout(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}
        private Click click;
        public View(android.content.Context c){}
        public int getWidth(){return 1920;}
        public int getHeight(){return 720;}
        public void setContentDescription(CharSequence text){description=text.toString();}
        public void setEnabled(boolean value){enabled=value;}
        public void setFocusable(boolean focusable){}
        public void setOnClickListener(Click listener){click=listener;}
        public void performClick(){assert enabled && click!=null;click.click(this);}
        public void addOnLayoutChangeListener(Layout listener){}
        public void setBackgroundResource(int id){}
        public void setLayoutParams(Object params){}
        public void invalidate(){}
        protected void onDraw(android.graphics.Canvas canvas){}
    }''',
    'android/widget/FrameLayout': '''import android.view.View;
    public class FrameLayout extends View {
        public static class LayoutParams {
            public int leftMargin,topMargin;
            public LayoutParams(int width,int height){}
        }
        public final java.util.List<View> children=new java.util.ArrayList<>();
        public FrameLayout(android.content.Context c){super(c);}
        public void removeAllViews(){children.clear();}
        public void addView(View v,int width,int height){children.add(v);}
    }''',
    'android/widget/TextView': '''public class TextView extends android.view.View {
        public TextView(android.content.Context c){super(c);}
    }''',
    'android/widget/Toast': '''public class Toast {
        public static final int LENGTH_LONG=1;
        public static Toast makeText(android.content.Context c,String message,int duration){throw new AssertionError(message);}
        public void show(){}
    }''',
    'org/json/JSONObject': '''public class JSONObject {
        final java.util.Map<String,Object> fields=new java.util.HashMap<>();
        public JSONObject put(String name,Object value){fields.put(name,value);return this;}
        public Object opt(String name){return fields.get(name);}
        public String optString(String name){return fields.getOrDefault(name,"").toString();}
        public int optInt(String name,int fallback){return ((Number)fields.getOrDefault(name,fallback)).intValue();}
    }''',
    'dev/univ/nyanplay/CarMenu': '''import android.content.Context;
    import android.os.Bundle;
    import android.widget.FrameLayout;
    class CarMenu extends Context {
        final FrameLayout screen=new FrameLayout(this);
        String ticket;
        boolean optedIn,changing;
        Object retained;
        int backs;
        protected String title(){return "";}
        protected void content(){}
        protected void onCreate(Bundle state){content();}
        protected void onResume(){}
        protected void onPause(){}
        protected void onStop(){}
        public void onBackPressed(){backs++;}
        public Object onRetainNonConfigurationInstance(){return null;}
        Object getLastNonConfigurationInstance(){return retained;}
        boolean isChangingConfigurations(){return changing;}
        CarMenu getIntent(){return this;}
        String getStringExtra(String key){assert key.equals(LaunchSession.ENTRY);return ticket;}
        CarMenu getSharedPreferences(String name,int mode){assert name.equals("sprint");return this;}
        boolean getBoolean(String key,boolean fallback){assert key.equals(LaunchSession.AUTO) && !fallback;return optedIn;}
    }''',
    'dev/univ/nyanplay/HorizonHeader': '''final class HorizonHeader {
        boolean disabled;
        static HorizonHeader instance; HorizonHeader(LaunchControl host){instance=this;}
        void draw(android.graphics.Canvas c,int raw,boolean pending,boolean compact,String note){}
    }''',
    'dev/univ/nyanplay/SuperRaceService': '''final class SuperRaceService {
        static boolean visible;
        static void launchUi(android.content.Context app,boolean value){
            assert app==android.content.Context.APP;visible=value;
        }
    }''',
    'dev/univ/nyanplay/SprintSpeed': 'final class SprintSpeed {static final int OPEN_TIMEOUT_MS=2500;}',
    'dev/univ/nyanplay/SprintPanel': '''import android.view.View;
    import android.widget.TextView;
    import android.os.SystemClock;
    final class SprintPanel {
        static SprintPanel latest;
        final LaunchControl host;
        final Sprint run=new Sprint(()->{});
        boolean opening,active,comparison;
        int updates;
        SprintPanel(LaunchControl h,View top){
            latest=this;host=h;
            h.mount(new View(h),new View(h),top,new TextView(h),new TextView(h));
        }
        Sprint model(){return run;}
        void open(){
            assert !active;active=true;opening=true;
            run.resetFeed("Ждём скорость ГУ","Ждём подтверждения скорости");
            host.updateLaunch();
            opening=false;
        }
        void close(){assert active;active=false;run.stop("Экран закрыт");}
        void switchReading(int value){
            assert active && !opening:"Activity reflected a detached session during open()";
            updates++;run.switchReading=value;
        }
        void parked(){
            long now=SystemClock.now+=10_000_000L;
            run.gear(0);run.validity(true);run.sample(now,now,0);host.updateLaunch();
        }
        boolean dismissComparison(){boolean shown=comparison;comparison=false;return shown;}
    }''',
    'dev/univ/nyanplay/LaunchControlBridge': '''import java.util.*;
    import java.util.function.*;
    import org.json.JSONObject;
    import android.content.Context;
    import android.os.SystemClock;
    final class LaunchControlBridge {
        static final class Runner {
            static boolean currentCommands(JSONObject state){return Integer.valueOf(2).equals(state.opt("commandVersion"));}
            static boolean raw(Object value){return Integer.valueOf(1).equals(value)||Integer.valueOf(2).equals(value);}
        }
        static final class Request {
            final String action;
            final BooleanSupplier valid;
            final Consumer<JSONObject> reply;
            Request(String action,BooleanSupplier valid,Consumer<JSONObject> reply){
                this.action=action;this.valid=valid;this.reply=reply;
            }
            void deliver(int raw){
                reply.accept(new JSONObject().put("kind",action.equals("read")?"read":"confirmed")
                        .put("instance","11223344-2222-3333-4444-555555555555").put("raw",raw)
                        .put("commandVersion",2).put("acc",true));
            }
        }
        static final Deque<Request> queue=new ArrayDeque<>();
        static void request(Context app,String action,JSONObject previous,long expiresMs,
                            BooleanSupplier valid,Consumer<JSONObject> reply){
            assert app==Context.APP;
            if(action.equals("on"))assert expiresMs>SystemClock.now/1_000_000L;
            queue.addLast(new Request(action,valid,reply));
        }
        static Request dispatch(String action){
            assert !queue.isEmpty():"Missing "+action;
            Request r=queue.removeFirst();
            assert action.equals(r.action):"Expected "+action+", got "+r.action;
            assert r.valid.getAsBoolean():"Cancelled "+action;
            return r;
        }
        static void idle(){assert queue.isEmpty():"Unexpected "+queue.peek().action;}
    }''',
    'dev/univ/nyanplay/LifecycleTest': r'''import android.os.Bundle;
import android.view.View;
import static dev.univ.nyanplay.LaunchControlBridge.*;

import android.os.SystemClock;
public class LifecycleTest {
    static final int ON=1,OFF=2;
    static SprintPanel enter(LaunchControl page,boolean opt,String ticket,Bundle state){
        page.optedIn=opt;page.ticket=ticket;
        page.onCreate(state);page.onResume();
        assert SuperRaceService.visible;
        return SprintPanel.latest;
    }
    static View rocket(LaunchControl page){
        for(View child:page.screen.children)if(child.description.startsWith("Launch Control"))return child;
        throw new AssertionError("Missing Launch Control");
    }
    static void stop(LaunchControl page){page.onPause();page.onStop();}
    static void released(){idle();assert !SuperRaceService.visible;}

    // Regression: an OFF snapshot is still present when the paused Activity reopens
    // its speed feed. The first synchronous dashboard tick must ignore this session.
    static void pauseResumeOff(){
        SuperPurr page=new SuperPurr();SprintPanel panel=enter(page,false,null,null);
        panel.parked();dispatch("read").deliver(OFF);idle();
        assert panel.run.switchReading==OFF && rocket(page).enabled;
        page.onPause();assert !panel.active;idle();
        page.onResume();assert panel.active && panel.run.switchReading==0;
        assert !rocket(page).enabled;
        dispatch("read").deliver(OFF);idle();
        assert panel.run.switchReading==OFF && !rocket(page).enabled:"Stale speed allowed an ON request";
        panel.parked();assert rocket(page).enabled;
        rocket(page).performClick();dispatch("on").deliver(ON);
        assert panel.run.switchReading==ON;
        panel.comparison=true;page.onBackPressed();assert !panel.comparison && page.backs==0;
        page.onBackPressed();assert page.backs==1;
        stop(page);dispatch("off").deliver(OFF);released();
    }

    static void readOnly(LaunchControl page,boolean opt,String ticket,Bundle state){
        SprintPanel panel=enter(page,opt,ticket,state);
        panel.parked();dispatch("read").deliver(OFF);page.updateLaunch();idle();
        assert panel.run.switchReading==OFF;
        stop(page);released();
    }

    static void explicitEntryOnly(){
        readOnly(new SuperPurr(),true,null,null);
        readOnly(new SuperPurr(),true,"unknown",null);
        readOnly(new SuperPurr(),false,LaunchSession.issue(),null);
        readOnly(new SuperPurr(),true,LaunchSession.issue(),new Bundle());
        readOnly(new LaunchControl(),true,LaunchSession.issue(),null);

        String ticket=LaunchSession.issue();
        SuperPurr page=new SuperPurr();SprintPanel panel=enter(page,true,ticket,null);
        dispatch("read").deliver(OFF);idle();
        panel.parked();dispatch("on").deliver(ON);idle();
        assert panel.run.switchReading==ON;
        page.onPause();idle();assert SuperRaceService.visible;
        page.onResume();panel.parked();dispatch("read").deliver(ON);idle();
        stop(page);dispatch("off").deliver(OFF);released();

        // Same intent and saved option, returning from background after onStop.
        page.onResume();panel.parked();dispatch("read").deliver(OFF);page.updateLaunch();idle();
        stop(page);released();
        readOnly(new SuperPurr(),true,ticket,null);
    }

    static void configurationChange(){
        SuperPurr old=new SuperPurr();SprintPanel before=enter(old,true,LaunchSession.issue(),null);
        before.parked();dispatch("read").deliver(OFF);dispatch("on").deliver(ON);
        old.changing=true;stop(old);idle();
        SuperPurr page=new SuperPurr();page.retained=old.onRetainNonConfigurationInstance();
        assert page.retained!=null;
        SprintPanel panel=enter(page,true,old.ticket,new Bundle());
        panel.parked();dispatch("read").deliver(ON);idle();
        stop(page);dispatch("off").deliver(OFF);released();
    }

    static void lateConfirmation(){
        SuperPurr page=new SuperPurr();SprintPanel panel=enter(page,true,LaunchSession.issue(),null);
        panel.parked();dispatch("read").deliver(OFF);
        Request on=dispatch("on");int updates=panel.updates;
        stop(page);idle();assert !panel.active;
        on.deliver(ON);dispatch("off").deliver(OFF);released();
        assert updates==panel.updates:"Late confirmation updated stopped screen";
    }

    static void sparseZero(){
        SuperPurr page=new SuperPurr();SprintPanel panel=enter(page,false,null,null);
        panel.parked();dispatch("read").deliver(OFF);idle();
        View button=rocket(page);
        String label=button.description;
        assert !HorizonHeader.instance.disabled;
        for(int i=0;i<3;i++){
            SystemClock.now+=600_000_000L;
            panel.run.expire(SystemClock.now);page.updateLaunch();
            assert panel.run.quietZero && !button.enabled:"a quiet zero cannot enable LC";
            assert !HorizonHeader.instance.disabled:"OFF changed tint on an expired zero";
            assert label.equals(button.description):"sparse zeros changed the LC note";
            SystemClock.now+=390_000_000L;panel.parked();
            assert button.enabled && label.equals(button.description) && !HorizonHeader.instance.disabled;
        }
        panel.run.gear(3);
        SystemClock.now+=100_000_000L;
        panel.run.sample(SystemClock.now,SystemClock.now,1);page.updateLaunch();
        assert !button.enabled && label.equals(button.description):"nudge changed readback or enabled LC";
        stop(page);released();
    }

    public static void main(String[] args){
        sparseZero();pauseResumeOff();explicitEntryOnly();configurationChange();lateConfirmation();
        System.out.println("OK SuperPurr + LaunchControl + LaunchSession: immediate tick, tickets, pause, stop, restore, late ON");
    }
}'''
}

with TemporaryDirectory() as directory:
    folder = Path(directory)
    for name, body in files.items():
        path = folder / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        package = name.rsplit('/', 1)[0].replace('/', '.')
        path.write_text('package ' + package + ';\n' + body, encoding='utf-8')
    sources = [root / name for name in ('LaunchControl.java', 'SuperPurr.java', 'LaunchSession.java', 'Sprint.java')]
    subprocess.run([tools / 'javac', '-encoding', 'UTF-8', '-d', folder,
                    *folder.rglob('*.java'), *sources], check=True)
    subprocess.run([tools / 'java', '-ea', '-cp', folder, 'dev.univ.nyanplay.LifecycleTest'],
                   check=True, timeout=12)
