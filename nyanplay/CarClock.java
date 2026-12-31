package dev.univ.nyanplay;

import android.content.BroadcastReceiver;
import dev.univ.nyanui.PhoneTime;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.time.Instant;
import java.util.TimeZone;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public final class CarClock extends BroadcastReceiver {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("car_clock",0);}
    static String selected(Context c){return prefs(c).getString("zone","");}
    static void select(Context c,String zone){
        prefs(c).edit().putString("zone",zone).remove("zoneResult").apply();
        restore(c);
    }
    static void restore(Context c){
        if(!selected(c).isEmpty())c.sendBroadcast(new Intent(c,CarClock.class));
    }

    @Override public void onReceive(Context c,Intent event) {
        boolean phone=event.hasExtra("seconds");
        if(!phone && selected(c).isEmpty())return;
        Context app=c.getApplicationContext();
        long deadline=SystemClock.elapsedRealtime()+7000;
        PendingResult pending=goAsync();
        worker.execute(()->{
            try { sync(app,event,phone,deadline); }
            catch(Exception e){
                prefs(app).edit().putString(phone?"clock":"zoneResult","Ошибка проверки · "+e.getClass().getSimpleName()).apply();
            } finally {pending.finish();}
        });
    }

    private static void sync(Context c,Intent event,boolean phone,long deadline) {
        SharedPreferences p=prefs(c);
        long seconds=event.getLongExtra("seconds",0);
        long received=event.getLongExtra("received",-1);
        long unix=PhoneTime.unix(seconds);
        boolean sample=phone && unix>0 && PhoneTime.fresh(received,SystemClock.elapsedRealtime());
        long base=unix*1000-received;
        long delta=sample?base+SystemClock.elapsedRealtime()-System.currentTimeMillis():0;
        boolean write=sample && ClockPolicy.adjust(delta);
        String zone=selected(c);
        String actual=TimeZone.getDefault().getID();
        boolean change=!zone.isEmpty() && !zone.equals(actual);
        String info="";
        if(phone){
            if(seconds==0)info="CarPlay подключён · время от iPhone пока не получено";
            else if(!sample)info="iPhone · устаревшие или некорректные данные ("+seconds+")";
            else info="iPhone · "+Instant.ofEpochSecond(unix)+" · "+ClockPolicy.offset(event.getIntExtra("offset",Integer.MIN_VALUE))
                    +"\nРазница iPhone − ГУ до проверки "+ClockPolicy.difference(delta)
                    +(write?"":" · часы совпадают");
            p.edit().putString("clock",write?info+" · синхронизация…":info).apply();
        }
        if(!change && !write)return;
        // Compute the target only after the authenticated shell prompt.
        String[] requested={change?zone:""};
        String result=AdbProbe.clock(
                ()->{
                    String current=selected(c);
                    requested[0]=current.equals(TimeZone.getDefault().getID())?"":current;
                    long target=write?base+SystemClock.elapsedRealtime():0;
                    return ClockPolicy.script(requested[0],target);
                },
                new ShellPassword(c)::read,
                ()->SystemClock.elapsedRealtime()<deadline,
                deadline-SystemClock.elapsedRealtime());
        boolean replied=result.startsWith("NYAN_TIME {");
        String failure=replied?"ГУ не подтвердило изменение":result;
        SharedPreferences.Editor edit=p.edit();
        zone=requested[0];
        if(!zone.isEmpty() && zone.equals(selected(c))){
            boolean match=result.equals("NYAN_TIME {\"zone\":\""+zone+"\"}");
            edit.putString("zoneResult",match?"":failure);
        }
        if(write){
            long after=base+SystemClock.elapsedRealtime()-System.currentTimeMillis();
            edit.putString("clock",info+"\n"
                    +(ClockPolicy.adjust(after)?failure:"Часы синхронизированы")
                    +" · остаток "+ClockPolicy.difference(after));
        }
        edit.apply();
    }

    static String report(Context c){
        SharedPreferences p=prefs(c);
        TimeZone z=TimeZone.getDefault();
        String zone=selected(c);
        String state=p.getString("zoneResult","");
        if(zone.equals(z.getID()))state="Пояс совпадает";
        else state=state.isEmpty()?"Пояс отличается от выбранного":"Пояс · "+state;
        return "Android · "+z.getID()+" · "+ClockPolicy.offset(z.getOffset(System.currentTimeMillis())/60000)
                +(zone.isEmpty()?"":"\n"+state)
                +"\n"+p.getString("clock","Ожидаем первое подключение CarPlay");
    }
}
