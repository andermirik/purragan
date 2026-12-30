package dev.univ.nyanplay;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.JSONObject;

/** One foreground visit. Only the dispatch guard crosses threads. */
final class LaunchSession {
    static final String AUTO="launch_while_open",ENTRY="super_purr_entry";
    private static String ticket;
    static String issue(){return ticket=UUID.randomUUID().toString();}
    static boolean consume(String value){
        if(value==null || !value.equals(ticket))return false;
        ticket=null;
        return true;
    }

    interface Port {
        long nowNanos();
        void send(String action,JSONObject previous,long expiresMs,BooleanSupplier valid,Consumer<JSONObject> reply);
        void warn(String message);
        default void visible(boolean visible){}
    }

    // Serialize a quick reopen behind a pending ON and its compensating OFF.
    private static LaunchSession current;
    private LaunchSession next;
    private final Port port;
    private Sprint feed;
    private Runnable listener;
    private JSONObject snapshot;
    private boolean entered,automatic,busy,readAgain,closed,uncertain,releaseRead;
    private int departure;
    private long deadline;
    private volatile int generation;
    private String owner;
    private String message="";

    LaunchSession(Port port){this.port=port;}

    void resume(Sprint feed,boolean optedIn,Runnable listener){
        if(closed || this.listener!=null)return;
        this.listener=listener;
        this.feed=feed;
        automatic=!entered && optedIn;
        entered=true;
        departure=feed.departure();
        deadline=port.nowNanos()+SprintSpeed.OPEN_TIMEOUT_MS*1_000_000L;
        if(current!=null && current!=this){
            if(current.next!=this){
                if(current.next!=null)current.next.close();
                current.next=this;
            }
            changed();
            return;
        }
        begin();
    }
    private void begin(){
        current=this;
        port.visible(true);
        if(busy)readAgain=true;
        else if(listener!=null)send("read",false);
    }
    void pause(){
        listener=null;
        generation++;
        automatic=readAgain=false;
        feed=null;
    }
    void close(){
        if(closed)return;
        pause();
        closed=true;
        if(current==this)release();
        else if(current!=null && current.next==this)current.next=null;
    }
    private void release(){
        if(busy)return;
        if(owner!=null && raw()==1 && owner.equals(snapshot.optString("instance")) && capable()){
            send("off",false);
            return;
        }
        if(owner!=null && raw()==0 && !releaseRead){
            releaseRead=true;
            send("read",false);
            return;
        }
        if(owner!=null || uncertain)port.warn("Launch Control мог остаться включён. Проверь переключатель");
        current=null;
        if(next!=null)next.begin();
        else port.visible(false);
    }
    int raw(){
        if(snapshot==null)return 0;
        String kind=snapshot.optString("kind");
        if(!"read".equals(kind) && !"confirmed".equals(kind))return 0;
        return LaunchControlBridge.Runner.raw(snapshot.opt("raw"))?snapshot.optInt("raw",0):0;
    }
    private boolean capable(){
        return snapshot!=null && Boolean.TRUE.equals(snapshot.opt("acc"))
                && LaunchControlBridge.Runner.currentCommands(snapshot);
    }
    boolean attached(){return listener!=null;}
    boolean canPress(){return !pending() && (raw()==0 || !capable() || writable());}
    boolean pending(){return busy || current!=this || automatic;}
    boolean writable(){
        return listener!=null && !pending() && raw()!=0 && capable() && !feed.measuring()
                && (raw()==1 || feed.launchStopped(port.nowNanos()));
    }
    String note(){
        if(busy || current!=this)return "Ждём подтверждения";
        if(automatic)return "Проверяем остановку";
        if(raw()==0)return message.isEmpty()?"Коснись, чтобы проверить":message;
        if(!LaunchControlBridge.Runner.currentCommands(snapshot))return "Перезапусти ГУ для управления";
        if(!capable())return "Проверь зажигание";
        // An on-change rest feed can be silent between zeros. Keep the readback
        // caption stable. canPress(), writable() and dispatch still require fresh data.
        if(raw()==2 && feed!=null && (feed.quietZero || feed.starting()))return message;
        if(raw()==2 && (feed==null || !feed.launchStopped(port.nowNanos())))return "Нужна подтверждённая остановка";
        return raw()==2?message:"";
    }

    void checkEntry(){
        if(!automatic || listener==null || current!=this)return;
        long now=port.nowNanos();
        if(feed.departure()!=departure || now>=deadline){
            automatic=false;
            message="Автовключение пропущено";
            changed();
        }else if(!busy && snapshot!=null){
            if(raw()!=2 || !capable())automatic=false;
            else if(feed.launchStopped(now) && !feed.measuring()){
                automatic=false;
                send("on",true);
            }
        }
    }

    void press(){
        if(listener==null || pending())return;
        if(raw()==0 || !capable())send("read",false);
        else if(writable())send(raw()==1?"off":"on",false);
    }

    private void changed(){if(listener!=null)listener.run();}

    private void send(String action,boolean onEntry){
        busy=true;
        message="";
        int token=generation;
        Sprint guard=feed;
        boolean releaseOwn="off".equals(action) && owner!=null;
        int initial=guard==null?0:guard.departure();
        long limit=onEntry?deadline:port.nowNanos()+SprintSpeed.OPEN_TIMEOUT_MS*1_000_000L;
        changed();
        port.send(action,snapshot,"on".equals(action)?limit/1_000_000L:Long.MAX_VALUE,()->{
            if(releaseOwn)return true;
            if(token!=generation)return false;
            if(!"on".equals(action))return true;
            long now=port.nowNanos();
            return guard.launchStopped(now) && guard.departure()==initial && now<limit;
        },result->complete(action,result));
    }

    private void complete(String action,JSONObject result){
        busy=false;
        boolean read="read".equals(action);
        // A cancelled refresh carries no evidence about the switch. Keep the
        // confirmed ON for teardown whether its callback wins or loses onStop.
        String reason=result.optString("reason");
        boolean cancelled="CANCELLED_BEFORE_DISPATCH".equals(reason) || "RESULT_NOT_OBSERVED".equals(reason);
        if(!read || ((!closed || releaseRead) && !cancelled)){
            snapshot=result;
            boolean confirmed="confirmed".equals(result.optString("kind"));
            if(!read){
                boolean on="on".equals(action);
                boolean ok=confirmed && raw()==(on?1:2);
                owner=ok && on?result.optString("instance"):null;
                uncertain=!ok && (!on || !"rejected".equals(result.optString("kind")));
                if(!ok && on && "STOP_NOT_CONFIRMED".equals(reason))message="Остановка не подтверждена";
                else if(!ok)message=on?"Включение не подтверждено":"Выключение не подтверждено";
            }else if(raw()!=0){
                if(raw()==2)uncertain=false;
                if(owner!=null && (raw()!=1 || !owner.equals(result.optString("instance")))){
                    uncertain=raw()==1;
                    owner=null;
                }
            }else message="Нет ответа. Нажми для проверки";
        }
        if(closed){release();return;}
        if(readAgain){
            readAgain=false;
            send("read",false);
            return;
        }
        checkEntry();
        changed();
    }
}
