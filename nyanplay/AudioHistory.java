package dev.univ.nyanplay;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Last HU startup and most recent request. No track metadata or session IDs are persisted. */
final class AudioHistory {
    private static final String BOOT="eq_hu_start",LAST="eq_last_request",COUNT="eq_boot_count";
    private static AudioHistory current;
    private final SharedPreferences prefs;
    private final boolean startup;
    private final int boot;
    private final String header;
    private String dsp,bt;
    private boolean bound,dspDone;

    private static int boot(Context c){
        try{return Settings.Global.getInt(c.getContentResolver(),"boot_count",-1);}
        catch(SecurityException denied){return -1;}
    }
    private static String time(){
        return new SimpleDateFormat("dd.MM HH:mm:ss",Locale.ROOT).format(new Date());
    }

    private AudioHistory(Context c,String reason,boolean startup,String name){
        prefs=c.getSharedPreferences(PlaySettings.PREFERENCES,0);
        this.startup=startup;
        boot=startup?boot(c):-1;
        header=time()+"  ·  "+reason+"\n"+name;
        dsp="Ожидание DSP";
        bt="Ждём музыку Bluetooth";
    }

    static synchronized AudioHistory begin(Context c,String reason,boolean startup,String name){
        finishStartup();
        AudioHistory entry=new AudioHistory(c,reason,startup,name);
        current=entry;
        entry.save();
        return entry;
    }
    static synchronized AudioHistory stock(Context c,String reason,boolean startup,String name){
        finishStartup();
        current=new AudioHistory(c,reason,startup,name);
        current.bt="";
        current.bound=true;
        current.save();
        return current;
    }
    static synchronized void skipped(Context c,String reason,boolean startup,String why){
        finishStartup();
        current=new AudioHistory(c,reason,startup,why);
        current.dsp=current.bt="";
        current.bound=current.dspDone=true;
        current.save();
    }

    private static void finishStartup(){
        if(current==null || !current.startup || (current.dspDone && current.bound))return;
        if(!current.dspDone)current.dsp="Проверка DSP прервана";
        if(!current.bound)current.bt="До следующего запроса EQ не подтверждён";
        current.save();
    }

    boolean needsCheck(){
        synchronized(AudioHistory.class){return current==this && !bound;}
    }

    void dsp(String result){
        synchronized(AudioHistory.class){
            if(current!=this)return;
            dspDone=true;
            dsp=result;
            save();
        }
    }
    void music(String result,boolean confirmed){
        synchronized(AudioHistory.class){
            if(current!=this || bound || result.equals(bt))return;
            bound=confirmed;
            bt=confirmed?"EQ подключён  ·  "+time():result;
            save();
        }
    }

    private void save(){
        String report=header+(dsp.isEmpty()?"":"\n"+dsp)+(bt.isEmpty()?"":"\n"+bt);
        SharedPreferences.Editor edit=prefs.edit().putString(LAST,report);
        if(startup)edit.putString(BOOT,report).putInt(COUNT,boot);
        edit.apply();
    }

    static synchronized String report(Context c){
        SharedPreferences prefs=c.getSharedPreferences(PlaySettings.PREFERENCES,0);
        int count=boot(c),recorded=prefs.getInt(COUNT,-1);
        String start=prefs.getString(BOOT,"");
        String last=prefs.getString(LAST,"");
        String heading="Последний запуск ГУ";
        if(count>=0 && recorded>=0 && count!=recorded && last.equals(start))last="";
        if(start.isEmpty() || (count>=0 && recorded>=0 && count!=recorded))
            start="Нет записи о запуске в этой загрузке Android";
        else if(count<0 || recorded<0)heading+="  ·  загрузка не сверена";
        return heading+"\n"+start+(last.isEmpty() || last.equals(start)?"":"\n\nПоследний запрос\n"+last);
    }
}
