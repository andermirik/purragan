package dev.univ.nyanplay;

import android.util.Log;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.univ.nyanui.NyanDialog;
import dev.univ.nyanui.NyanHome;
import java.io.IOException;
import static dev.univ.nyanplay.SeatProfiles.COUNT;

/** Local slots stay usable while a worker verifies the physical position. */
final class SeatPanel {
    private final PlaySettings host;
    private final NyanHome screen;
    private final LinearLayout[] buttons=new LinearLayout[COUNT];
    private final ImageView[] icons=new ImageView[COUNT];
    private final Integer[] positions=new Integer[COUNT];
    private final ImageView edit;
    private final TextView title,status;
    private boolean visible,busy,needsCheck;
    private int activeSlot;
    private VoiceActions.SeatMove checkedMove,failedMove;
    private volatile int request;
    private NyanDialog dialog;

    SeatPanel(PlaySettings host,NyanHome screen,LinearLayout list){
        this.host=host;
        this.screen=screen;
        LinearLayout row=new LinearLayout(host);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams strip=new LinearLayout.LayoutParams(-1,-2);
        strip.topMargin=screen.px(20);
        list.addView(row,strip);

        LinearLayout labels=new LinearLayout(host);
        labels.setOrientation(LinearLayout.VERTICAL);
        title=screen.label("",26,NyanHome.WHITE);
        status=screen.label("Чтение профилей…",20,Glass.SECONDARY);
        title.setGravity(Gravity.START);
        status.setGravity(Gravity.START);
        labels.addView(title,-1,-2);
        LinearLayout.LayoutParams note=new LinearLayout.LayoutParams(-1,-2);
        note.topMargin=screen.px(4);
        labels.addView(status,note);
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));

        int seat=drawable("seat_profile");
        for(int i=0;i<COUNT;i++){
            int index=i;
            LinearLayout button=buttons[i]=new LinearLayout(host);
            button.setGravity(Gravity.CENTER);
            button.setFocusable(true);
            button.setOnClickListener(v->choose(index));
            icons[i]=new ImageView(host);
            icons[i].setImageResource(seat);
            button.addView(icons[i],screen.px(46),screen.px(46));
            TextView number=screen.label(String.valueOf(i+1),30,NyanHome.WHITE);
            number.setPadding(screen.px(10),0,0,0);
            button.addView(number,-2,-2);
            LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(screen.px(124),screen.px(80));
            cell.leftMargin=screen.px(12);
            row.addView(button,cell);
        }
        edit=new ImageView(host);
        edit.setFocusable(true);
        int pad=screen.px(22);
        edit.setPadding(pad,pad,pad,pad);
        edit.setOnClickListener(v->{
            if(available())mode(!edit.isSelected());
        });
        LinearLayout.LayoutParams tool=new LinearLayout.LayoutParams(screen.px(80),screen.px(80));
        tool.leftMargin=screen.px(24);
        row.addView(edit,tool);
        mode(false);
    }

    private int drawable(String name){
        return host.getResources().getIdentifier(name,"drawable",host.getPackageName());
    }

    private boolean available(){
        return visible && !busy && (dialog==null || !dialog.isShowing());
    }

    private String hint(){
        boolean saved=false;
        for(int i=0;i<COUNT;i++){
            Integer value=positions[i];
            if(value==null)return "Ошибка чтения. Нажмите "+(i+1)+" для повтора";
            if(value<0 && !edit.isSelected())return "Профиль "+(i+1)+" повреждён. Запишите заново";
            saved|=value>0;
        }
        if(edit.isSelected())return "Выберите номер для сохранения";
        return saved?"Кресло начнёт движение сразу":"Для записи нажмите на карандаш";
    }

    private void mode(boolean writing){
        edit.setSelected(writing);
        edit.setImageResource(drawable(writing?"seat_cancel":"seat_edit"));
        edit.setColorFilter(writing?Glass.ACCENT:NyanHome.WHITE);
        edit.setContentDescription(writing?"Отменить запись":"Записать положение кресла");
        title.setText(writing?"Запись положения":"Память кресла водителя");
        title.setTextColor(writing?Glass.ACCENT:NyanHome.WHITE);
        if(visible)status.setText(hint());
        Glass.Style style=writing?Glass.Style.ACTION:Glass.Style.BUTTON;
        edit.setBackground(Glass.tap(screen,style));
        update();
    }

    private void update(){
        boolean writing=edit.isSelected(),ready=visible && !busy;
        EqPage.enable(edit,ready);
        for(int i=0;i<COUNT;i++){
            Integer value=positions[i];
            boolean stored=value!=null && value>0;
            boolean active=!writing && stored && activeSlot==i+1;
            buttons[i].setSelected(active);
            buttons[i].setBackground(Glass.tap(screen,writing || active?Glass.Style.ACTION:Glass.Style.BUTTON));
            icons[i].setColorFilter(active?Glass.ACCENT:stored?NyanHome.WHITE:Glass.SECONDARY);
            String name="профиль "+(i+1);
            String action;
            if(value==null)action="Повторить чтение профиля "+(i+1);
            else if(writing)action=(value==0?"Сохранить ":"Заменить ")+name;
            else if(stored)action="Вызвать "+name+(active?", активен":"");
            else action=(value==0?"Свободный ":"Повреждённый ")+name;
            buttons[i].setContentDescription(action);
            EqPage.enable(buttons[i],ready && (stored || writing || value==null));
        }
    }

    void resume(){
        if(visible)return;
        visible=true;
        run(-1,false);
    }

    // The existing settings tick only checks the in-process dispatch marker.
    // A voice command can move the seat without leaving this page.
    void refresh(){
        if(!visible || busy)return;
        VoiceActions.SeatMove move=VoiceActions.lastSeatMove;
        if(!needsCheck && move==checkedMove)return;
        if(activeSlot!=0){
            activeSlot=0;
            update();
        }
        if(VoiceActions.seatInUse())return;
        boolean fresh=!needsCheck && move!=null && move!=checkedMove && move.reached();
        checkedMove=move;
        needsCheck=false;
        if(fresh){
            ++request;
            activeSlot=SeatProfiles.match(positions,move.target);
            update();
            return;
        }
        boolean tracking=move!=null && move.pending();
        int slot=tracking?SeatProfiles.match(positions,move.target):0;
        if(tracking){
            if(slot==0)return;
        }else if(!SeatProfiles.canMatch(positions))return;
        int id=++request;
        new Thread(()->{
            int measured=VoiceActions.measureSeat(host,move,()->request==id);
            host.runOnUiThread(()->{
                if(id!=request || move!=VoiceActions.lastSeatMove)return;
                boolean missed=tracking && measured!=move.target;
                activeSlot=missed?0:SeatProfiles.match(positions,measured);
                if(tracking && move!=failedMove && !edit.isSelected()){
                    if(measured<=0)status.setText("Нет данных о положении кресла");
                    else if(missed)status.setText(height(measured)!=height(move.target)?
                            "Код высоты "+height(measured)+" · В профиле "+slot+" — "+height(move.target):
                            "Высота "+height(measured)+" · Отличается спинка или сдвиг");
                    else status.setText("Положение совпало · Код высоты "+height(measured));
                }
                update();
            });
        },"purragan-seat-position").start();
    }

    private static int height(int position){return (position>>>8)&255;}

    void pause(){
        if(!visible)return;
        visible=false;
        request++;
        activeSlot=0;
        if(dialog!=null)dialog.dismiss();
        dialog=null;
        busy=false;
        mode(false);
    }

    private void choose(int index){
        if(!available())return;
        Integer old=positions[index];
        if(!edit.isSelected() || old==null){run(index,false);return;}
        // Consume edit mode before showing the dialog. Back, close and cancel
        // all return to recall, and only the positive action can write.
        mode(false);
        boolean replace=old!=0;
        String action=replace?"Заменить":"Сохранить";
        NyanDialog confirm=new NyanDialog(host,action+" профиль "+(index+1)+"?",
                replace?"Текущее положение кресла заменит сохранённое.":
                        "Сохранится текущее положение кресла водителя.");
        dialog=confirm;
        confirm.action("Отмена",false,confirm::dismiss);
        confirm.action(action,true,()->{
            if(dialog!=confirm || !confirm.isShowing())return;
            confirm.dismiss();
            run(index,true);
        });
        confirm.show();
    }

    private Integer read(int slot){
        try{return SeatProfiles.read(host,slot);}
        catch(IOException failure){
            Log.w("Purragan","Seat profile read "+failure.getClass().getSimpleName());
            return null;
        }
    }

    private void run(int index,boolean store){
        if(!visible || busy)return;
        int slot=index+1;
        Integer expected=index<0?null:positions[index];
        if(!store && expected!=null && expected<=0)return;
        VoiceActions.SeatMove before=VoiceActions.lastSeatMove;
        boolean savingInMotion=store && before!=null && before.pending();
        activeSlot=0;
        busy=true;
        update();
        int id=++request;
        status.setText(expected==null?"Чтение профилей…":store?"Сохраняем профиль "+slot+"…":"Вызываем профиль "+slot+"…");
        new Thread(()->{
            String message="";
            if(expected!=null && request==id){
                try(CarServiceAdapter car=CarServiceAdapter.open(host,null)){
                    message=store?VoiceActions.saveSeat(host,car,slot,expected,()->request==id):
                            VoiceActions.run(host,car,"recall:"+slot,()->request==id).outcome;
                }catch(Exception | LinkageError failure){
                    Log.w("Purragan","Seat command "+failure.getClass().getSimpleName());
                    message="!Не удалось выполнить команду кресла";
                }
            }
            String result=message.startsWith("!")?message.substring(1):message;
            Integer[] all=index<0?new Integer[COUNT]:null;
            if(all!=null)for(int i=0;i<COUNT;i++)all[i]=read(i+1);
            boolean refresh=index>=0 && (expected==null || store || message.startsWith("!"));
            Integer current=refresh?read(slot):null;
            boolean messageFailed=message.startsWith("!");
            boolean saved=store && !message.isEmpty() && !message.startsWith("!");
            host.runOnUiThread(()->{
                if(id!=request)return;
                if(all!=null)System.arraycopy(all,0,positions,0,COUNT);
                else if(refresh)positions[index]=current;
                failedMove=messageFailed?VoiceActions.lastSeatMove:null;
                needsCheck=expected==null || (before!=null && before.pending() && before==VoiceActions.lastSeatMove);
                // A successful save has already read and committed the actual
                // coordinates. Reuse that reading unless another move began.
                if(saved && before==VoiceActions.lastSeatMove){
                    checkedMove=before;
                    // The user may save a position while a previous recall
                    // is still moving. Keep checking that move in this case.
                    needsCheck=savingInMotion;
                    if(!needsCheck && current!=null)activeSlot=SeatProfiles.match(positions,current);
                }
                status.setText(saved && current!=null && current>0?result+" · Код высоты "+height(current):
                        result.isEmpty()?hint():result);
                busy=false;
                update();
                refresh();
            });
        },"purragan-seat").start();
    }
}
