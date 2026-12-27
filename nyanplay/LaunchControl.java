package dev.univ.nyanplay;

import android.view.Gravity;
import android.widget.*;
import org.json.JSONObject;
import static dev.univ.nyanui.NyanHome.*;

/** A manual request for the factory switch, not a command to launch the vehicle. */
public class LaunchControl extends CarMenu {
    private static final int CORAL=0xffffa181;
    private TextView state,detail,availability,change,refresh;
    private JSONObject snapshot;
    private volatile boolean active;
    private boolean busy,known;
    private volatile int generation;

    @Override protected String title(){return "Super Purr";}

    @Override protected void content(){
        LinearLayout row=new LinearLayout(this);
        row.setPadding(0,px(20),0,0);
        body.addView(row,new LinearLayout.LayoutParams(-1,-1));
        row.addView(racePanel(),new LinearLayout.LayoutParams(0,-1,42));
        row.addView(new Space(this),px(24),0);
        row.addView(controls(),new LinearLayout.LayoutParams(0,-1,58));
    }

    private LinearLayout racePanel(){
        LinearLayout left=column();
        LinearLayout hero=column();
        hero.setBackground(panel(screen,0xff643831,0xff291e2a,0x33ffffff,36));
        hero.setPadding(px(16),px(12),px(16),px(16));
        hero.addView(screen.artwork("purr_race",px(320),px(320)),new LinearLayout.LayoutParams(-1,0,1));
        hero.addView(label("Powered by тыгыдык",23,CORAL),-1,px(42));
        left.addView(hero,new LinearLayout.LayoutParams(-1,0,1));

        // Timing acquisition is not available yet.
        LinearLayout times=new LinearLayout(this);
        times.setPadding(0,px(16),0,0);
        times.addView(timing("0–100 км/ч"),new LinearLayout.LayoutParams(0,-1,1));
        times.addView(new Space(this),px(16),0);
        times.addView(timing("0–400 м"),new LinearLayout.LayoutParams(0,-1,1));
        left.addView(times,-1,px(126));
        return left;
    }

    private LinearLayout timing(String name){
        LinearLayout tile=column();
        tile.setGravity(Gravity.CENTER);
        surface(tile);
        tile.addView(label(name,22,DIM),-1,px(36));
        tile.addView(label("— с",32,WHITE),-1,px(46));
        return tile;
    }

    private TextView text(String value,int size,int color){
        TextView view=label(value,size,color);
        view.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        return view;
    }

    private LinearLayout controls(){
        LinearLayout card=column();
        card.setBackground(panel(screen,0xff192938,0xff121b28,0x33ffffff,36));
        card.setPadding(px(32),px(24),px(32),px(24));
        LinearLayout top=new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(heading(screen,"Launch Control"),-2,-1);
        availability=label("Экспериментальный доступ",19,CORAL);
        availability.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        availability.setPadding(px(16),0,0,0);
        top.addView(availability,new LinearLayout.LayoutParams(0,-1,1));
        card.addView(top,-1,px(58));

        LinearLayout status=column();
        status.setGravity(Gravity.CENTER_VERTICAL);
        state=text("Проверяем состояние…",34,WHITE);
        detail=text("",21,DIM);
        status.addView(state,-1,-2);
        status.addView(detail,-1,-2);
        card.addView(status,new LinearLayout.LayoutParams(-1,0,1));

        LinearLayout gearbox=new LinearLayout(this);
        gearbox.setPadding(px(22),0,px(22),0);
        gearbox.setBackground(panel(screen,0xff101c29,0xff0e1823,0x16ffffff,18));
        gearbox.addView(text("Готовность коробки к старту",23,WHITE),new LinearLayout.LayoutParams(0,-1,1));
        gearbox.addView(label("Нет данных",23,DIM),-2,-1);
        card.addView(gearbox,-1,px(64));

        LinearLayout actions=new LinearLayout(this);
        actions.setPadding(0,px(20),0,0);
        change=screen.button("Изменить настройку",true,()->{
            if(known && !busy)operate(snapshot.optInt("raw",-1)==1?"off":"on");
        });
        change.setBackground(panel(screen,0xffff9876,0xffff725c,0x50ffffff,36));
        change.setTextColor(0xff30130e);
        change.setEnabled(false);
        actions.addView(change,new LinearLayout.LayoutParams(0,-1,1));
        actions.addView(new Space(this),px(16),0);
        refresh=screen.button("Обновить",false,()->operate("read"));
        actions.addView(refresh,px(200),-1);
        card.addView(actions,-1,px(98));

        TextView warning=text("Переключатель не подтверждает готовность к старту. Только на закрытой площадке. "
                +"Прогрей двигатель и коробку. Между попытками дай коробке остыть.",20,DIM);
        warning.setPadding(0,px(20),0,0);
        card.addView(warning,-1,-2);
        return card;
    }

    private void operate(String action){
        if(!active || busy)return;
        busy=true;
        known=false;
        change.setEnabled(false);
        change.setAlpha(.4f);
        refresh.setEnabled(false);
        refresh.setAlpha(.5f);
        boolean read="read".equals(action);
        state.setTextColor(WHITE);
        state.setText(read?"Проверяем состояние…":"Ожидаем ответ контроллера…");
        detail.setText(read?"Читаем положение штатного переключателя":"Проверяем изменение настройки");
        change.setText(read?"Изменить настройку":"on".equals(action)?"Запрошено включение":"Запрошено выключение");
        int token=++generation;
        LaunchControlBridge.request(this,action,snapshot,()->active && token==generation,result->{
            if(!active || token!=generation)return;
            busy=false;
            refresh.setEnabled(true);
            refresh.setAlpha(1f);
            render(result,action);
        });
    }

    private void render(JSONObject result,String action){
        snapshot=result;
        String kind=result.optString("kind","unknown");
        int raw=result.optInt("raw",-1);
        known=("read".equals(kind)||"confirmed".equals(kind)) && (raw==1||raw==2);
        boolean acc=Boolean.TRUE.equals(result.opt("acc"));
        if(known){
            state.setTextColor(raw==1?CORAL:WHITE);
            state.setText(raw==1?"Штатный переключатель включён":"Штатный переключатель выключен");
            detail.setText("confirmed".equals(kind)?"Контроллер подтвердил изменение настройки":"Состояние прочитано из контроллера");
            if(!acc)detail.setText(Boolean.FALSE.equals(result.opt("acc"))?"Зажигание неактивно":"Не удалось проверить зажигание");
        }else{
            boolean uncertain="unknown".equals(kind) && !"read".equals(action);
            boolean timeout=uncertain && "READBACK_TIMEOUT".equals(result.optString("reason"));
            state.setText(timeout?("on".equals(action)?"Включение не подтверждено":"Выключение не подтверждено")
                    :uncertain?"Результат запроса неизвестен":"Состояние не подтверждено");
            detail.setText(timeout?"Нажми «Обновить». Запрос не повторялся"
                    :uncertain?"Обнови состояние. Отправленный запрос не повторяется":reason(result.optString("reason","UNAVAILABLE")));
        }
        Object cap=result.opt("capability");
        availability.setText(cap instanceof Number && ((Number)cap).intValue()==0
                ?"Экспериментально · пункт скрыт с завода":"Экспериментальный доступ");
        change.setText(!known?"Изменить настройку":raw==1?"Запросить выключение":"Запросить включение");
        boolean current=LaunchControlBridge.Runner.currentCommands(result);
        if(known && !current)detail.setText(reason("BACKEND_UPDATE_REQUIRED"));
        boolean enabled=known && acc && current;
        change.setEnabled(enabled);
        change.setAlpha(enabled?1f:.4f);
    }

    private static String reason(String code){
        switch(code){
            case "ACC_OFF":return "Зажигание неактивно. Обнови состояние после включения";
            case "ACC_UNKNOWN":return "Не удалось проверить зажигание";
            case "STATE_CHANGED":case "STALE_STATE":return "Состояние изменилось. Нажми «Обновить»";
            case "BUSY":return "Предыдущий запрос ещё обрабатывается";
            case "INSTANCE_MISMATCH":case "INSTANCE_CHANGED":return "Служба перезапущена. Нажми «Обновить»";
            case "WRITE_FAILED":case "READBACK_TIMEOUT":case "READBACK_FAILED":case "TIMEOUT":
                return "Результат запроса неизвестен. Обнови состояние. Запрос не повторяется";
            case "UNKNOWN_RAW":return "Контроллер не вернул известное состояние";
            case "ROOT_UNAVAILABLE":return "Нет доступа к службе автомобиля";
            case "BACKEND_NOT_READY":return "Служба ещё не готова. После обновления может требоваться перезапуск ГУ";
            case "BACKEND_UPDATE_REQUIRED":return "Установлено обновление службы. Перезапусти ГУ для управления Launch Control";
            case "RESULT_UNCONFIRMED":case "RESULT_NOT_OBSERVED":case "REPLY_STATE_MISMATCH":
                return "Нет подтверждённого ответа. Нажми «Обновить»";
            case "EXPIRED":case "EXPIRY_TOO_FAR":return "Запрос устарел. Обнови состояние";
            default:return "Нет связи со службой автомобиля. Нажми «Обновить»";
        }
    }

    @Override protected void onResume(){
        super.onResume();
        active=true;
        SuperRaceService.launchUi(this,true);
        operate("read");
    }
    @Override protected void onPause(){
        active=false;
        generation++;
        busy=false;
        SuperRaceService.launchUi(this,false);
        super.onPause();
    }
}
