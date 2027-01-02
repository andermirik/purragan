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
    private static final String TITLE="Включить помощника";
    private static final String REMOVE="Удалить все файлы";
    private final PlaySettings host;
    private final LinearLayout row;
    private final Switch control;
    private final TextView state,recover,holdHint;
    private final LinearLayout holdDashboard;
    private final VoiceFiles files;
    private boolean waitingForKeyAccess;
    private String detail="";

    VoiceSettings(PlaySettings host){
        this.host=host;
        files=catalog(host);
        control=new Switch(host);
        row=host.switchRow(TITLE,VoiceService.enabled(host),control);
        row.setOnClickListener(v->toggle());
        state=host.note("");
        recover=host.row("Штатный помощник","Вернуть iFlytek",this::returnStock);
        host.note("Кнопка микрофона на руле начинает разговор. Повторное нажатие отменяет команду.");
        host.section("Музыка и ответы");
        host.voiceDucking();
        host.section("Запуск и память");
        host.toggle("Держать модели в памяти",VoiceService.KEEP,VoiceService.KEEP_DEFAULT);
        int mode=VoiceService.holdMode(host);
        host.section("Удержание микрофона");
        host.segments(new String[]{"Выкл.","Открыть GPT","Голос ChatGPT","Звонок Dot"},mode,this::changeHold);
        holdHint=host.note(holdHintWithReceiver(mode));
        holdDashboard=host.toggle("Возвращать карту и музыку",VoiceService.DASH,true);
        holdDashboard.setVisibility(mode==VoiceService.HOLD_OFF?View.GONE:View.VISIBLE);
        refresh();
    }
    private static String holdHint(int mode){
        switch(mode){
            case VoiceService.HOLD_LEGACY:return "Открытие ChatGPT, как раньше. Удерживайте микрофон 0,7 с; для разговора нужен автостарт на iPhone.";
            case VoiceService.HOLD_CHATGPT:return "Удерживайте 0,7 с. Назовите команду iPhone «Speak to ChatGPT Voice».";
            case VoiceService.HOLD_DOT:return "Удерживайте 0,7 с. Назовите команду iPhone «Call Dot» и выберите нужного Dot.";
            default:return "Короткое нажатие запускает Purragan.";
        }
    }
    private static String holdHintWithReceiver(int mode){
        return holdHint(mode)+(mode>=VoiceService.HOLD_CHATGPT && !ReceiverInstaller.ready
                ?" Сначала обновите приёмник до test103.":"");
    }
    private void changeHold(int mode){
        VoiceService.selectHoldMode(host,mode);
        int selected=VoiceService.holdMode(host);
        holdHint.setText(holdHintWithReceiver(selected));
        holdDashboard.setVisibility(selected==VoiceService.HOLD_OFF?View.GONE:View.VISIBLE);
    }
    private static VoiceFiles catalog(PlaySettings host){
        try{return VoicePack.catalog(host);}
        catch(IOException e){android.util.Log.w("Purragan","Voice manifest unavailable");return null;}
    }

    private static void confirm(PlaySettings host,String title,String message,String action,Runnable task){
        NyanDialog dialog=new NyanDialog(host,title,message);
        dialog.action("Отмена",false,dialog::dismiss);
        dialog.action(action,true,()->{dialog.dismiss();task.run();});
        dialog.show();
    }

    private void returnStock(){
        detail="";
        VoiceService.off(host,"");
        refresh();
    }

    private void toggle(){
        detail="";
        waitingForKeyAccess=false;
        if(VoiceService.enabled(host))returnStock();
        else if(files==null || files.missing()!=0)host.openVoiceUpdates();
        else confirm(host,"Включить Purragan?",
                "После проверки кнопки запросим микрофон и отключим iFlytek, включая штатные подсказки. "+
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
            confirm(host,"Кнопка на руле","В специальных возможностях Android включите «Purragan · кнопка голоса» "+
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
        holdHint.setText(holdHintWithReceiver(VoiceService.holdMode(host)));
        boolean enabled=VoiceService.enabled(host);
        boolean busy=VoicePack.busy;
        boolean restoring=VoiceService.restoring();
        boolean repair=VoiceService.recovering(host);
        long missing=files==null?-1:files.missing();
        boolean ready=missing==0;
        boolean local=missing>0 && files.root.isDirectory();
        boolean partial=local && files.partial();
        control.setChecked(enabled);
        row.setContentDescription(TITLE+(enabled?", включено":", выключено"));
        row.setEnabled(enabled || (!busy && !restoring && !repair && files!=null));
        row.setAlpha(row.isEnabled()?1f:.5f);
        if(restoring || repair)detail="";
        String label=!detail.isEmpty() && !enabled?detail:VoiceService.label();
        if(enabled && !VoiceService.connected())label="Ожидаем доступ к кнопке на руле…";
        if(label.isEmpty())label=ready?"Помощник выключен":files==null?"Голосовой пакет недоступен.":
                partial?"Докачайте пакет в разделе «Обновления» и включите помощника.":"Скачайте голосовой пакет в разделе «Обновления».";
        if(!label.contentEquals(state.getText()))state.setText(label);
        ((View)recover.getParent()).setVisibility(repair && !restoring?View.VISIBLE:View.GONE);
    }

    static final class Updates {
        private final PlaySettings host;
        private final VoiceFiles files;
        private final TextView download,progress,discard;

        Updates(PlaySettings host){
            this.host=host;
            files=catalog(host);
            host.section("Русский язык · v33");
            download=host.row("Файлы пакета","",this::packageAction);
            progress=host.note("");
            discard=host.row("Загруженные части",REMOVE,this::removePackage);
            refresh();
        }

        private void removePackage(){
            confirm(host,"Удалить все файлы голосового пакета?",
                    "Удалятся и ранее установленные части. Для повторного включения потребуется скачать весь пакет.",
                    "Удалить",()->VoicePack.change(host,true));
        }

        private static String downloadVerb(boolean partial){return partial?"Докачать":"Скачать";}

        private void packageAction(){
            if(files==null || VoiceService.enabled(host) || VoiceService.restoring())return;
            if(VoicePack.busy){VoicePack.cancel();return;}
            long missing=files.missing();
            if(missing==0){removePackage();return;}
            String verb=downloadVerb(files.partial());
            confirm(host,verb+" голосовой пакет?",size(missing)+" через Wi-Fi. Точка доступа iPhone расходует мобильный трафик. "+
                    "Уже установленные части останутся на устройстве.",verb,()->{
                        if(VoicePack.busy || VoiceService.enabled(host) || VoiceService.restoring())return;
                        long remaining=files.missing();
                        if(remaining>missing)packageAction();
                        else if(remaining>0)VoicePack.change(host,false);
                    });
        }
        private static String size(long bytes){
            if(bytes<10000)return "<0,01 МБ";
            return String.format(java.util.Locale.ROOT,"%.2f МБ",bytes/1e6).replace('.',',');
        }

        void refresh(){
            boolean enabled=VoiceService.enabled(host);
            boolean busy=VoicePack.busy;
            boolean restoring=VoiceService.restoring();
            long missing=files==null?-1:files.missing();
            boolean ready=missing==0;
            boolean local=missing>0 && files.root.isDirectory();
            boolean partial=local && files.partial();
            String action=files==null?"Недоступно":busy?"Остановить":ready?(enabled?"Установлен":REMOVE):
                    downloadVerb(partial)+" · "+size(missing);
            if(!action.contentEquals(download.getText()))download.setText(action);
            ((View)download.getParent()).setEnabled(!enabled && !restoring && files!=null);
            ((View)discard.getParent()).setVisibility(local && !busy && !enabled && !restoring?View.VISIBLE:View.GONE);
            String note=VoicePack.status;
            if(note.isEmpty())note=ready?"Пакет установлен. Команды работают без интернета.":
                    "Загружается отдельно от APK. Подключение настраивается в разделе «Интернет с iPhone».";
            if(!note.contentEquals(progress.getText()))progress.setText(note);
        }
    }
}
