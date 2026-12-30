package dev.univ.nyanplay;

import android.content.*;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import dev.univ.nyanui.NyanDialog;
import java.io.IOException;

/** Settings can prepare a session but can never start recording. */
final class VoiceSettings {
    static final int PERMISSION=84;
    private static final String TITLE="Помощник Purragan";
    private final PlaySettings host;
    private final LinearLayout row;
    private final Switch control;
    private final TextView state,download,progress,recover,discard;
    private VoiceFiles files;
    private boolean waitingForKeyAccess;
    private String detail="";

    VoiceSettings(PlaySettings host){
        this.host=host;
        try{files=VoicePack.catalog(host);}
        catch(IOException e){android.util.Log.w("Purragan","Voice manifest unavailable");}
        control=new Switch(host);
        row=host.switchRow(TITLE,VoiceService.enabled(host),control);
        row.setOnClickListener(v->toggle());
        state=host.note("");
        recover=host.row("Штатный помощник","Вернуть iFlytek",()->VoiceService.off(host,""));
        host.note("Кнопка микрофона на руле начинает разговор. Повторное нажатие отменяет команду.");
        host.section("Голосовой пакет");
        download=host.row("Русский язык","",this::packageAction);
        progress=host.note("");
        discard=host.row("Неполная загрузка","Удалить файлы",()->confirm("Удалить загруженные части?",
                "При следующей установке загрузка начнётся заново.","Удалить",()->VoicePack.change(host,true)));
        host.toggle("Держать модели в памяти",VoiceService.KEEP,false);
        host.note("Быстрее после паузы, но занимает больше оперативной памяти. Если выключено, модели выгружаются через минуту простоя.");
        host.section("Отклик");
        host.toggle("Озвучивать уточнения",VoiceService.SPEECH,true);
        host.toggle("Сигнал при выполнении",VoiceService.SOUND,true);
        refresh();
    }
    private void confirm(String title,String message,String action,Runnable task){
        NyanDialog dialog=new NyanDialog(host,title,message);
        dialog.action("Отмена",false,dialog::dismiss);
        dialog.action(action,true,()->{dialog.dismiss();task.run();});
        dialog.show();
    }

    private boolean ready(){return files!=null && files.missing()==0;}
    private void packageAction(){
        if(files==null || VoiceService.enabled(host))return;
        if(VoicePack.busy){VoicePack.cancel();return;}
        if(ready())confirm("Удалить голосовой пакет?","Для повторного включения потребуется скачать его заново.",
                "Удалить",()->VoicePack.change(host,true));
        else confirm("Скачать голосовой пакет?",size()+" через Wi-Fi. Точка доступа iPhone расходует мобильный трафик. "+
                "Обновление приложения сохраняет установленные файлы.","Скачать",()->VoicePack.change(host,false));
    }
    private String size(){return (files.missing()+999999)/1000000+" МБ";}

    private void toggle(){
        detail="";
        waitingForKeyAccess=false;
        if(VoiceService.enabled(host)){
            VoiceService.off(host,"");
            refresh();
        }else if(!ready())packageAction();
        else confirm("Включить Purragan?",
                "После проверки кнопки попробуем отключить весь голосовой пакет iFlytek, включая штатные подсказки. "+
                "Перед удалением приложения выключите помощника здесь, чтобы вернуть iFlytek.",
                "Продолжить",()->{
                    if(!VoiceService.mic(host))host.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO},PERMISSION);
                    else permissionResult();
                });
    }

    void permissionResult(){
        if(!VoiceService.mic(host)){
            detail="Разрешите Purragan доступ к микрофону.";
        }else if(!VoiceService.connected()){
            confirm("Кнопка на руле","В специальных возможностях Android включите «Purragan · кнопка голоса» "+
                    "и вернитесь сюда. Purragan не читает содержимое экрана.","Открыть",()->{
                try{
                    waitingForKeyAccess=true;
                    host.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                }catch(ActivityNotFoundException | SecurityException failure){
                    waitingForKeyAccess=false;
                    detail="Не удалось открыть специальные возможности Android.";
                    android.util.Log.w("Purragan","Voice key settings unavailable");
                }
            });
        }else VoiceService.enable(host);
        refresh();
    }

    void resume(){
        if(waitingForKeyAccess){
            waitingForKeyAccess=false;
            if(VoiceService.connected())VoiceService.enable(host);
            else detail="Нет доступа к кнопке. После выдачи разрешения включите помощника.";
        }
        refresh();
    }

    void refresh(){
        boolean enabled=VoiceService.enabled(host);
        boolean busy=VoicePack.busy;
        boolean repair=VoiceService.recovering(host);
        boolean ready=ready();
        control.setChecked(enabled);
        row.setContentDescription(TITLE+(enabled?", включено":", выключено"));
        row.setEnabled(enabled || (!busy && !repair && files!=null));
        row.setAlpha(row.isEnabled()?1f:.5f);
        String label=!detail.isEmpty() && !enabled?detail:VoiceService.label();
        if(label.isEmpty())label=ready?"Помощник выключен":"Сначала скачайте пакет для работы без интернета.";
        if(!label.contentEquals(state.getText()))state.setText(label);
        ((View)recover.getParent()).setVisibility(repair?View.VISIBLE:View.GONE);
        String action=files==null?"Недоступно":busy?"Остановить":enabled?"Установлен":ready?"Удалить":"Скачать · "+size();
        if(!action.contentEquals(download.getText()))download.setText(action);
        ((View)download.getParent()).setEnabled(!enabled && files!=null);
        ((View)discard.getParent()).setVisibility(!ready && !busy && !enabled && files!=null &&
                files.root.isDirectory()?View.VISIBLE:View.GONE);
        String note=VoicePack.status;
        if(note.isEmpty())note=ready?"Пакет "+files.version+" установлен. Голос обрабатывается на устройстве.":
                "Загружается отдельно от APK. Подключение настраивается в разделе «Интернет с iPhone».";
        if(!note.contentEquals(progress.getText()))progress.setText(note);
    }
}
