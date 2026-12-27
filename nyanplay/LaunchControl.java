package dev.univ.nyanplay;

import android.widget.*;
import org.json.JSONObject;
import static dev.univ.nyanui.NyanHome.*;

/** A manual request for the factory switch, not a command to launch the vehicle. */
public final class LaunchControl extends CarMenu {
    private TextView state,detail,availability,warning,change,refresh;
    private JSONObject snapshot;
    private volatile boolean active;
    private boolean busy,known;
    private volatile int generation;

    @Override protected String title(){return "Launch Control";}

    @Override protected void content(){
        state=label("Проверяем состояние…",34,WHITE);
        body.addView(state,new LinearLayout.LayoutParams(-1,px(64)));
        detail=label("",21,DIM);
        body.addView(detail,new LinearLayout.LayoutParams(-1,px(52)));
        availability=label("Экспериментальный доступ",21,0xffffc476);
        body.addView(availability,new LinearLayout.LayoutParams(-1,px(42)));
        LinearLayout actions=new LinearLayout(this);
        change=screen.button("Запросить включение",true,()->{
            if(known && !busy)operate(snapshot.optInt("raw",-1)==1?"off":"on");
        });
        change.setEnabled(false);
        LinearLayout.LayoutParams main=new LinearLayout.LayoutParams(0,px(78),1);
        main.rightMargin=px(16);
        actions.addView(change,main);
        refresh=screen.button("Обновить",false,()->operate("read"));
        actions.addView(refresh,new LinearLayout.LayoutParams(px(200),px(78)));
        LinearLayout.LayoutParams buttons=new LinearLayout.LayoutParams(-1,px(78));
        buttons.topMargin=px(18);
        body.addView(actions,buttons);
        warning=label("Только для закрытой площадки. Двигатель и коробка должны быть прогреты; между применениями требуется охлаждение коробки.\n\nЭкспериментальный запрос меняет штатный переключатель. Ответ контроллера не подтверждает готовность автомобиля к старту.",20,DIM);
        warning.setPadding(px(24),px(22),px(24),0);
        body.addView(warning,new LinearLayout.LayoutParams(-1,-2));
    }

    private void operate(String action){
        if(!active || busy)return;
        busy=true;
        known=false;
        change.setEnabled(false);
        change.setAlpha(.4f);
        refresh.setEnabled(false);
        state.setText("read".equals(action)?"Проверяем состояние…":"Ожидаем ответ контроллера…");
        detail.setText("read".equals(action)?"Читаем ответ контроллера…":"Запрос отправляется. Ожидаем ответ контроллера…");
        int token=++generation;
        LaunchControlBridge.request(this,action,snapshot,()->active && token==generation,result->{
            if(!active || token!=generation)return;
            busy=false;
            refresh.setEnabled(true);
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
            state.setText(raw==1?"Штатный переключатель включён":"Штатный переключатель выключен");
            detail.setText("confirmed".equals(kind)?"Контроллер подтвердил изменение настройки":"Состояние прочитано из контроллера");
            if(!acc)detail.setText(Boolean.FALSE.equals(result.opt("acc"))?"Зажигание неактивно":"Не удалось проверить зажигание");
        }else{
            boolean uncertain="unknown".equals(kind) && !"read".equals(action);
            boolean timeout=uncertain && "READBACK_TIMEOUT".equals(result.optString("reason"));
            state.setText(timeout?("on".equals(action)?"Включение не подтверждено":"Выключение не подтверждено")
                    :uncertain?"Результат запроса неизвестен":"Состояние не подтверждено");
            detail.setText(timeout?"Ожидаемое состояние не получено. Нажми «Обновить»; запрос не повторялся"
                    :uncertain?"Обнови состояние. Отправленный запрос не повторяется":reason(result.optString("reason","UNAVAILABLE")));
        }
        Object cap=result.opt("capability");
        availability.setText(cap instanceof Number && ((Number)cap).intValue()==0
                ?"Экспериментально · пункт скрыт заводской конфигурацией":"Экспериментальный доступ");
        change.setText(raw==1?"Запросить выключение":"Запросить включение");
        boolean current=LaunchControlBridge.Runner.currentCommands(result);
        if(known && !current)detail.setText(reason("BACKEND_UPDATE_REQUIRED"));
        change.setEnabled(known && acc && current);
        change.setAlpha(known && acc && current?1f:.4f);
    }

    private static String reason(String code){
        switch(code){
            case "ACC_OFF":return "Зажигание неактивно. Обнови состояние после включения";
            case "ACC_UNKNOWN":return "Не удалось проверить зажигание";
            case "STATE_CHANGED":case "STALE_STATE":return "Состояние изменилось. Нажми «Обновить»";
            case "BUSY":return "Предыдущий запрос ещё обрабатывается";
            case "INSTANCE_MISMATCH":case "INSTANCE_CHANGED":return "Служба перезапущена. Нажми «Обновить»";
            case "WRITE_FAILED":case "READBACK_TIMEOUT":case "READBACK_FAILED":case "TIMEOUT":
                return "Результат запроса неизвестен. Обнови состояние; запрос не повторяется";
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
