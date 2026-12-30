"""LaunchSession + real Sprint with controlled time and in-memory switch replies.
No Android services, shell transport, vehicle, or real timers are involved.
"""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess

root = Path(__file__).resolve().parents[1]
tools = Path('/opt/homebrew/opt/openjdk/bin')
files = {
    'org/json/JSONObject.java': '''package org.json;
import java.util.*;
public final class JSONObject {
    private final Map<String,Object> fields=new HashMap<>();
    public JSONObject put(String name,Object value){fields.put(name,value);return this;}
    public Object opt(String name){return fields.get(name);}
    public String optString(String name){return optString(name,"");}
    public String optString(String name,String fallback){Object v=opt(name);return v==null?fallback:v.toString();}
    public int optInt(String name){return optInt(name,0);}
    public int optInt(String name,int fallback){Object v=opt(name);return v instanceof Number?((Number)v).intValue():fallback;}
}''',
    'dev/univ/nyanplay/LaunchControlBridge.java': '''package dev.univ.nyanplay;
import org.json.JSONObject;
final class LaunchControlBridge {
    static final class Runner {
        static boolean currentCommands(JSONObject state){
            Object version=state.opt("commandVersion");
            return version instanceof Number && ((Number)version).doubleValue()==3;
        }
        static boolean raw(Object value){
            return value instanceof Number && (((Number)value).doubleValue()==1 || ((Number)value).doubleValue()==2);
        }
    }
}''',
    'dev/univ/nyanplay/SprintSpeed.java': '''package dev.univ.nyanplay;
final class SprintSpeed {static final int OPEN_TIMEOUT_MS=2500;}''',
    'dev/univ/nyanplay/LaunchSessionTest.java': r'''package dev.univ.nyanplay;
import java.util.*;
import java.util.function.*;
import org.json.JSONObject;

public final class LaunchSessionTest {
    static final String INSTANCE="11223344-2222-3333-4444-555555555555";
    static final String OTHER="55667788-2222-3333-4444-555555555555";
    static final int P=0,R=1,D=3,ON=1,OFF=2;

    static JSONObject state(String kind,int raw){
        return new JSONObject().put("kind",kind).put("raw",raw).put("instance",INSTANCE)
                .put("acc",true).put("commandVersion",3).put("capability",0);
    }
    static JSONObject read(int raw){return state("read",raw);}
    static JSONObject confirmed(int raw){return state("confirmed",raw);}
    static JSONObject unknown(String why){return new JSONObject().put("kind","unknown").put("reason",why);}

    // A reply from a command already sent can arrive after pause or close,
    // even if the guard would now prevent a new dispatch.
    static final class Command {
        final String action;
        final BooleanSupplier valid;
        final Consumer<JSONObject> reply;
        Command(String action,BooleanSupplier valid,Consumer<JSONObject> reply){
            this.action=action;this.valid=valid;this.reply=reply;
        }
    }
    static final class Fixture implements LaunchSession.Port {
        final Sprint feed=new Sprint(()->{});
        final LaunchSession session=new LaunchSession(this);
        final Deque<Command> queue=new ArrayDeque<>();
        final List<String> sent=new ArrayList<>(),warnings=new ArrayList<>();
        long now=10_000_000_000L;
        int notifications;
        public long nowNanos(){return now;}
        public void warn(String message){warnings.add(message);}
        public void send(String action,JSONObject previous,long expiresMs,BooleanSupplier valid,Consumer<JSONObject> reply){
            if("on".equals(action))assert expiresMs>now/1_000_000L && expiresMs<=now/1_000_000L+SprintSpeed.OPEN_TIMEOUT_MS;
            if(!"read".equals(action)){
                assert action.equals("on") || action.equals("off"):action;
                assert previous!=null && INSTANCE.equals(previous.optString("instance")):action;
                assert previous.optInt("raw")==("on".equals(action)?OFF:ON):action;
                assert Boolean.TRUE.equals(previous.opt("acc")) && LaunchControlBridge.Runner.currentCommands(previous);
            }
            sent.add(action);
            queue.addLast(new Command(action,valid,reply));
        }
        void enter(boolean auto){session.resume(feed,auto,()->notifications++);}
        void sample(int gear,double speed){
            feed.gear(gear);feed.validity(true);now+=10_000_000L;feed.sample(now,now,speed);
        }
        void tick(){session.checkEntry();}
        void manyTicks(){
            tick();
            int calls=sent.size(),renders=notifications;
            for(int i=0;i<100;i++)tick();
            assert calls==sent.size() && renders==notifications:"Idle ticks repeated work";
        }
        Command next(String action){
            assert !queue.isEmpty():"Missing "+action+" after "+sent;
            Command c=queue.removeFirst();
            assert c.action.equals(action):"Wanted "+action+" but got "+c.action+" in "+sent;
            return c;
        }
        void respond(String action,JSONObject result){
            Command c=next(action);
            assert c.valid.getAsBoolean():"Dispatch invalid for "+action+" in "+sent;
            c.reply.accept(result);
        }
        void counts(int on,int off){
            assert Collections.frequency(sent,"on")==on && Collections.frequency(sent,"off")==off:sent;
        }
        void end(){
            assert queue.isEmpty():"Unexpected pending command in "+sent;
        }
    }

    static Fixture waitingOn(){
        Fixture f=new Fixture();f.enter(true);f.sample(D,0);
        f.respond("read",read(OFF));f.manyTicks();
        assert f.session.pending();f.counts(1,0);return f;
    }
    static void coldSubscription(){
        // SprintSpeed resets once in the constructor, again asynchronously when
        // reconcile() registers the first subscription. No sample has arrived yet.
        Fixture f=new Fixture();
        f.feed.resetFeed("Ждём скорость ГУ","Ждём подтверждения скорости");
        f.enter(true);
        f.feed.resetFeed("Ждём скорость ГУ","Ждём подтверждения скорости");f.tick();
        f.sample(P,0);f.respond("read",read(OFF));f.manyTicks();
        f.counts(1,0);f.respond("on",confirmed(ON));
        f.session.close();f.respond("off",confirmed(OFF));f.end();
    }
    static void automatic(){
        for(int gear:new int[]{P,D}){
            Fixture f=new Fixture();f.enter(true);
            assert f.session.pending() && f.session.raw()==0;
            // P: first the switch, then a fresh zero. D: opposite order.
            if(gear==P){f.respond("read",read(OFF));f.tick();f.counts(0,0);}
            f.sample(gear,0);
            if(gear==D)f.respond("read",read(OFF));
            f.manyTicks();f.session.press();f.counts(1,0);
            f.respond("on",confirmed(ON));f.manyTicks();
            assert f.session.raw()==ON && !f.session.pending();f.end();
            f.session.pause();f.counts(1,0);
            f.enter(true);f.respond("read",read(ON));f.manyTicks();f.counts(1,0);
            f.session.close();f.session.close();f.respond("off",confirmed(OFF));f.manyTicks();
            f.counts(1,1);f.end();
        }
    }
    static void preserveExisting(){
        Fixture f=new Fixture();f.enter(true);f.sample(P,0);f.respond("read",read(ON));
        f.manyTicks();assert f.session.raw()==ON;
        f.session.close();f.counts(0,0);f.end();assert f.warnings.isEmpty();
        Fixture g=waitingOn();g.respond("on",confirmed(ON));g.session.pause();g.enter(true);
        g.respond("read",read(ON).put("instance",OTHER));g.manyTicks();
        g.session.close();g.counts(1,0);g.end();
    }
    static void guards(){
        for(JSONObject input:new JSONObject[]{read(OFF).put("acc",false),read(OFF).put("acc",null),
                read(OFF).put("commandVersion",2),read(0),unknown("BACKEND_NOT_READY")}){
            Fixture f=new Fixture();f.enter(true);f.sample(D,0);f.respond("read",input);
            f.manyTicks();assert !f.session.writable();f.session.close();f.counts(0,0);f.end();
        }
        for(int gear:new int[]{R,-1}){
            Fixture f=new Fixture();f.enter(true);f.sample(gear,0);f.respond("read",read(OFF));
            f.manyTicks();f.session.close();f.counts(0,0);f.end();
        }
        Fixture old=new Fixture();old.enter(true);old.sample(P,0);old.now+=Sprint.GAP+1;
        old.respond("read",read(OFF));old.tick();old.counts(0,0);
        old.now+=SprintSpeed.OPEN_TIMEOUT_MS*1_000_000L;old.tick();
        old.sample(P,0);old.manyTicks();old.session.close();old.counts(0,0);old.end();

        Fixture moving=new Fixture();moving.enter(true);moving.sample(D,15);
        moving.respond("read",read(OFF));moving.tick();moving.sample(D,0);moving.manyTicks();
        moving.session.close();moving.counts(0,0);moving.end();
    }
    static void beforeDispatch(){
        for(int mode=0;mode<7;mode++){
            Fixture f=waitingOn();Command on=f.next("on");assert on.valid.getAsBoolean();
            switch(mode){
                case 0:f.now+=Sprint.GAP+1;break;
                case 1:f.sample(D,1);f.sample(D,0);break;
                case 2:f.feed.validity(false);break;
                case 3:f.sample(R,0);break;
                case 4:f.session.pause();break;
                case 5:f.now+=SprintSpeed.OPEN_TIMEOUT_MS*1_000_000L;f.sample(P,0);break;
                default:f.feed.resetFeed("Ждём скорость ГУ","Ждём подтверждения скорости");f.sample(P,0);
            }
            assert !on.valid.getAsBoolean():"ON still valid in case "+mode;
            on.reply.accept(new JSONObject().put("kind","rejected").put("reason","CANCELLED_BEFORE_DISPATCH"));
            f.manyTicks();f.session.close();f.counts(1,0);f.end();
        }
    }
    static void lateReply(){
        Fixture f=waitingOn();Command on=f.next("on");assert on.valid.getAsBoolean();
        f.session.pause();f.session.close();f.counts(1,0);
        int notifications=f.notifications;
        on.reply.accept(confirmed(ON));f.session.close();f.manyTicks();
        f.respond("off",confirmed(OFF));f.counts(1,1);f.end();
        assert f.notifications==notifications:"Notified detached view";
        Fixture g=new Fixture();g.enter(true);g.sample(P,0);
        Command read=g.next("read");g.session.close();read.reply.accept(read(OFF));
        g.manyTicks();g.counts(0,0);g.end();
    }
    static void quickReopen(){
        Fixture old=waitingOn();Command on=old.next("on");
        assert on.valid.getAsBoolean();old.session.close();
        Fixture next=new Fixture();next.enter(true);next.enter(true);next.sample(P,0);
        next.manyTicks();next.session.press();
        assert next.session.pending() && next.sent.isEmpty():"New screen overtook old ON";
        on.reply.accept(confirmed(ON));old.counts(1,1);
        assert next.sent.isEmpty():"New screen overtook old OFF";
        old.respond("off",confirmed(OFF));old.end();
        next.respond("read",read(OFF));next.respond("on",confirmed(ON));
        next.session.close();next.respond("off",confirmed(OFF));
        next.counts(1,1);next.end();
        assert old.warnings.isEmpty() && next.warnings.isEmpty();

        Fixture a=waitingOn();a.session.close();
        Fixture b=new Fixture();b.enter(true);b.session.close();
        a.next("on").reply.accept(confirmed(ON));a.respond("off",confirmed(OFF));
        assert b.sent.isEmpty():"Queued visit survived close";
        a.end();b.end();
    }
    static void pauseDuringRead(){
        Fixture f=new Fixture();f.enter(true);
        Command first=f.next("read");
        f.session.pause();assert !first.valid.getAsBoolean();
        f.enter(true);f.sample(P,0);f.manyTicks();f.end();
        first.reply.accept(unknown("RESULT_NOT_OBSERVED"));
        f.respond("read",read(OFF));f.manyTicks();f.counts(0,0);
        assert f.session.writable() && f.session.raw()==OFF;
        f.session.close();f.end();
    }
    static void cancelledRefresh(){
        for(String why:new String[]{"CANCELLED_BEFORE_DISPATCH","RESULT_NOT_OBSERVED"}){
            for(boolean closeFirst:new boolean[]{true,false}){
                Fixture f=waitingOn();f.respond("on",confirmed(ON));
                f.session.pause();f.enter(false);Command refresh=f.next("read");
                f.session.pause();assert !refresh.valid.getAsBoolean();
                if(closeFirst)f.session.close();
                refresh.reply.accept(unknown(why));
                if(!closeFirst)f.session.close();
                f.respond("off",confirmed(OFF));f.counts(1,1);f.end();
                assert f.warnings.isEmpty();
            }
        }
    }
    static void releaseAfterFailedRefresh(){
        for(JSONObject result:new JSONObject[]{read(ON),read(OFF),read(ON).put("instance",OTHER),
                unknown("READBACK_TIMEOUT"),read(ON).put("acc",false),read(ON).put("commandVersion",2)}){
            Fixture f=waitingOn();f.respond("on",confirmed(ON));
            f.session.pause();f.enter(false);f.respond("read",unknown("READ_FAILED"));
            f.session.close();f.session.close();f.respond("read",result);
            boolean ours=result.optInt("raw")==ON && INSTANCE.equals(result.optString("instance"))
                    && Boolean.TRUE.equals(result.opt("acc")) && result.optInt("commandVersion")==3;
            if(ours)f.respond("off",confirmed(OFF));
            f.counts(1,ours?1:0);f.end();
            assert f.warnings.isEmpty()==(ours || result.optInt("raw")==OFF);
        }
    }
    static void uncertain(){
        for(String why:new String[]{"READBACK_TIMEOUT","INSTANCE_CHANGED"}){
            Fixture f=waitingOn();f.respond("on",unknown(why));f.manyTicks();
            assert f.session.raw()==0 && !f.session.writable();
            f.session.pause();f.enter(true);f.respond("read",read(ON));f.manyTicks();
            f.session.close();f.counts(1,0);f.end();assert !f.warnings.isEmpty():"Lost uncertainty after reading ON";
        }
        Fixture g=waitingOn();g.respond("on",confirmed(ON));g.session.close();
        g.respond("off",unknown("READBACK_TIMEOUT"));g.session.close();g.manyTicks();
        g.counts(1,1);g.end();assert !g.warnings.isEmpty():"Lost final OFF uncertainty";
        Fixture h=waitingOn();Command on=h.next("on");assert on.valid.getAsBoolean();
        h.session.close();on.reply.accept(unknown("READBACK_TIMEOUT"));
        h.counts(1,0);h.end();assert !h.warnings.isEmpty():"Lost final ON uncertainty";
    }
    static void manual(){
        Fixture f=new Fixture();f.enter(false);f.sample(D,0);f.respond("read",read(OFF));
        f.manyTicks();f.counts(0,0);assert f.session.writable();
        f.session.press();f.session.press();f.respond("on",confirmed(ON));assert f.session.raw()==ON;
        f.session.press();f.respond("off",confirmed(OFF));assert f.session.raw()==OFF;
        f.session.press();f.respond("on",confirmed(ON));f.session.close();
        f.respond("off",confirmed(OFF));f.counts(2,2);f.end();
        Fixture g=new Fixture();g.enter(true);g.respond("read",read(OFF));
        g.session.pause();assert !g.session.attached();g.session.note();g.enter(true);assert g.session.attached();g.sample(P,0);g.respond("read",read(OFF));
        g.manyTicks();g.session.close();g.counts(0,0);g.end();
    }
    public static void main(String[] args){
        String ticket=LaunchSession.issue();
        assert !LaunchSession.consume(null) && !LaunchSession.consume("unexpected");
        assert LaunchSession.consume(ticket) && !LaunchSession.consume(ticket);
        automatic();preserveExisting();guards();beforeDispatch();lateReply();quickReopen();
        pauseDuringRead();cancelledRefresh();releaseAfterFailedRefresh();uncertain();manual();coldSubscription();
        System.out.println("OK LaunchSession: entry, guards, ownership, pause/resume, close, late replies, manual and tickets");
    }
}'''
}

with TemporaryDirectory() as directory:
    folder = Path(directory)
    for name, body in files.items():
        path = folder / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body, encoding='utf-8')
    subprocess.run([tools / 'javac', '-encoding', 'UTF-8', '-d', folder,
                    *folder.rglob('*.java'), root / 'Sprint.java', root / 'LaunchSession.java'], check=True)
    subprocess.run([tools / 'java', '-ea', '-cp', folder, 'dev.univ.nyanplay.LaunchSessionTest'],
                   check=True, timeout=12)
