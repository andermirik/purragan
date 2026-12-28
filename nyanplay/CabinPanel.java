package dev.univ.nyanplay;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.provider.Settings;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.univ.nyanui.NyanHome;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static dev.univ.nyanui.NyanHome.*;

/** Sound field for all sources. Dragging edits a draft, never the MCU. */
final class CabinPanel {
    final LinearLayout body;
    private final PlaySettings host;
    private final NyanHome screen;
    private final Seats seats;
    private final TextView driver,all,center,reload,status;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private CarServiceAdapter car;
    private CabinBalance current,draft;
    private volatile int request;
    private boolean visible,busy,allowed=true;
    private long observed=-1;
    private String message="";

    CabinPanel(PlaySettings host,NyanHome screen){
        this.host=host;
        this.screen=screen;
        body=new LinearLayout(host);
        body.setGravity(Gravity.CENTER_VERTICAL);
        seats=new Seats();
        body.addView(seats,px(318),px(318));
        LinearLayout controls=new LinearLayout(host);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(px(28),0,0,0);
        body.addView(controls,new LinearLayout.LayoutParams(0,px(318),1));

        TextView title=CarMenu.heading(screen,"Баланс салона");
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(31));
        controls.addView(title,-1,px(68));

        LinearLayout presets=new LinearLayout(host);
        presets.setBackground(new Glass(screen,Glass.Style.TRACK));
        presets.setPadding(px(5),px(5),px(5),px(5));
        driver=preset(presets,"Водитель",CabinBalance.DRIVER);
        all=preset(presets,"Весь салон",CabinBalance.ALL);
        controls.addView(presets,-1,px(66));
        status=screen.label("",20,Glass.SECONDARY);
        status.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        controls.addView(status,-1,px(88));

        LinearLayout footer=new LinearLayout(host);
        center=button("По центру",()->run(CabinBalance.CENTER));
        reload=button("Обновить",this::reload);
        reload.setContentDescription("Обновить данные баланса салона");
        footer.addView(center,new LinearLayout.LayoutParams(0,-1,1));
        LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-1,1);
        right.leftMargin=px(12);
        footer.addView(reload,right);
        controls.addView(footer,-1,px(64));
        render();
    }

    private int px(int n){return screen.px(n);}
    private TextView button(String title,Runnable task){
        TextView view=Glass.button(screen,title,false,task);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX,px(22));
        view.setPadding(0,0,0,0);
        return view;
    }
    private TextView preset(LinearLayout row,String title,CabinBalance value){
        TextView view=screen.label(title,22,Glass.SECONDARY);
        view.setFocusable(true);
        view.setOnClickListener(v->run(value));
        row.addView(view,new LinearLayout.LayoutParams(0,-1,1));
        return view;
    }
    private static String axis(int value,String low,String high){
        return value==128?"центр":(value<128?low:high)+" "+Math.round(Math.abs(value-128)*100/127f)+"%";
    }
    private static String label(CabinBalance value){
        if(value==CabinBalance.DRIVER || value==CabinBalance.ALL)return "Штатный режим";
        if(value.same(CabinBalance.CENTER))return "Ручной баланс · центр";
        return axis(value.x,"Влево","Вправо")+"  ·  "+axis(value.y,"вперёд","назад");
    }
    private void render(){
        boolean ready=allowed && !busy && current!=null;
        boolean changed=draft!=null && !draft.same(current);
        Glass.select(screen,driver,draft==CabinBalance.DRIVER);
        Glass.select(screen,all,draft==CabinBalance.ALL);
        EqPage.enable(driver,ready);
        EqPage.enable(all,ready);
        seats.setEnabled(ready);
        seats.setAlpha(ready?1:.52f);
        seats.invalidate();
        EqPage.enable(reload,allowed && !busy);
        EqPage.enable(center,ready && !CabinBalance.CENTER.same(draft));
        String detail=message;
        if(!busy && draft!=null){
            detail=changed?label(draft)+"\nОтпустите точку, чтобы задать баланс":
                    label(current)+"\nКоснитесь схемы или потяните точку";
        }
        status.setText(detail);
        String preset=draft==CabinBalance.DRIVER?"Водитель. ":draft==CabinBalance.ALL?"Весь салон. ":"";
        seats.setContentDescription("Баланс салона. "+preset+detail);
    }

    void allow(boolean enabled){
        if(allowed==enabled)return;
        allowed=enabled;
        if(!enabled)seats.cancel();
        render();
    }
    private final android.graphics.Rect visibleArea=new android.graphics.Rect();
    void resumeIfVisible(){
        if(visible || !body.getLocalVisibleRect(visibleArea))return;
        visible=true;
        reload();
    }
    void pause(){
        visible=false;
        close();
    }
    void destroy(){pause();worker.shutdownNow();}
    private void close(){
        seats.cancel();
        request++;
        observed=-1;
        if(car!=null)car.close();
        car=null;
        busy=false;
        current=draft=null;
    }

    private void reload(){
        if(!visible || busy)return;
        close();
        busy=true;
        message="Читаем баланс салона…";
        render();
        int id=request;
        try{
            car=CarServiceAdapter.open(host,this::connected);
            body.postDelayed(()->{if(id==request)fail("ГУ не ответило. Нажмите «Обновить».");},8000);
        }catch(RuntimeException failure){
            Log.w("Purragan","Cabin connect "+failure.getClass().getSimpleName());
            fail("Не удалось подключиться. Нажмите «Обновить».");
        }
    }

    private void connected(){
        if(car==null || !visible)return;
        if(!car.isConnected()){
            if(car.status()!=CarServiceAdapter.Status.CONNECTING || observed!=-1)
                fail("Связь с ГУ потеряна. Нажмите «Обновить».");
        }else if(observed==-1){
            observed=car.generation();
            run(null);
        }else if(observed!=car.generation())fail("Связь с ГУ изменилась. Нажмите «Обновить».");
    }

    private void fail(String error){
        close();
        message=error;
        render();
    }

    private void run(CabinBalance target){
        if(!visible || car==null || (target!=null && (busy || !allowed || current==null)))return;
        if(target!=null){
            seats.cancel();
            if(target.same(current)){render();return;}
            draft=target;
        }
        busy=true;
        message=target==null?"Читаем баланс салона…":"Применяем баланс…";
        render();
        CabinBalance expected=current;
        int id=++request;
        CarServiceAdapter adapter=car;
        long generation=observed;
        String error=target==null?"Нет данных о балансе. Нажмите «Обновить».":"ГУ не подтвердило баланс. Нажмите «Обновить».";
        body.postDelayed(()->{if(id==request)fail(error);},8000);
        worker.execute(()->{
            try{
                CabinBalance value;
                synchronized(SoundEq.class){
                    if(id!=request)return;
                    int part=Settings.Global.getInt(host.getContentResolver(),"car.vehicle.hard.part",-1);
                    byte[] config=part==0?ProfileDsp.readValue(adapter,generation,byte[].class,SonyDsp.CONFIG,0):null;
                    if(!CabinBalance.supported(part,config)){
                        host.runOnUiThread(()->{if(id==request)fail("Внешний усилитель не обнаружен");});
                        return;
                    }
                    CabinBalance.Port port=new CabinBalance.Port(){
                        private void check(){
                            if(id!=request || !adapter.isConnected() || generation!=adapter.generation())
                                throw new IllegalStateException("Cabin session ended");
                        }
                        public int read(int area)throws Exception{
                            check();
                            return ProfileDsp.readValue(adapter,generation,Integer.class,CabinBalance.PROPERTY,area);
                        }
                        public void write(int area,int value)throws Exception{
                            check();
                            adapter.set(Integer.class,CabinBalance.PROPERTY,area,value);
                        }
                        public void waitForCallback()throws Exception{Thread.sleep(60);}
                    };
                    value=target==null?CabinBalance.read(port):CabinBalance.apply(port,expected,target);
                }
                host.runOnUiThread(()->{
                    if(id!=request)return;
                    if(!adapter.isConnected() || generation!=adapter.generation()){fail(error);return;}
                    request++;
                    current=draft=value;
                    busy=false;
                    render();
                });
            }catch(Exception | LinkageError failure){
                Log.w("Purragan","Cabin "+(target==null?"read ":"apply ")+failure.getClass().getSimpleName());
                host.runOnUiThread(()->{if(id==request)fail(error);});
            }
        });
    }

    private final class Seats extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path cabin=new Path(),seat=new Path(),wheel=new Path();
        private boolean pressed,drag;
        private float touchX,touchY;
        Seats(){
            super(screen.getContext());
            setBackground(new Glass(screen,Glass.Style.PLOT));
            cabin.moveTo(px(20),px(225));
            cabin.cubicTo(px(16),px(175),px(15),px(75),px(40),px(30));
            cabin.cubicTo(px(83),px(5),px(235),px(5),px(278),px(30));
            cabin.cubicTo(px(303),px(75),px(302),px(175),px(298),px(225));
            cabin.cubicTo(px(292),px(298),px(284),px(301),px(159),px(301));
            cabin.cubicTo(px(34),px(301),px(26),px(298),px(20),px(225));
            seat.moveTo(-px(38),px(12));
            seat.cubicTo(-px(41),-px(40),-px(30),-px(39),0,-px(39));
            seat.cubicTo(px(30),-px(39),px(41),-px(40),px(38),px(12));
            seat.cubicTo(px(36),px(29),-px(36),px(29),-px(38),px(12));
            wheel.moveTo(px(77),px(47));
            wheel.cubicTo(px(65),px(44),px(65),px(22),px(77),px(21));
            wheel.lineTo(px(101),px(21));
            wheel.cubicTo(px(113),px(22),px(113),px(44),px(101),px(47));
            wheel.close();
        }
        private float at(int value){return px(24)+(getWidth()-2f*px(24))*(value-1)/254;}
        private int coordinate(float pos){
            int value=1+Math.round(254*(pos-px(24))/(getWidth()-2f*px(24)));
            return Math.max(1,Math.min(255,value));
        }
        void cancel(){
            if(!pressed)return;
            pressed=drag=false;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            draft=current;
        }
        @Override public boolean onTouchEvent(MotionEvent event){
            if(!isEnabled() || current==null)return false;
            float x=event.getX(),y=event.getY();
            int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                pressed=true;
                touchX=x;
                touchY=y;
                drag=Math.hypot(x-at(current.x),y-at(current.y))<px(38);
                if(drag)getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            }
            if(!pressed)return false;
            if(action==MotionEvent.ACTION_CANCEL || action==MotionEvent.ACTION_POINTER_DOWN
                    || (!drag && Math.hypot(x-touchX,y-touchY)>px(10))){
                cancel();
                render();
                return true;
            }
            if(action!=MotionEvent.ACTION_UP && (action!=MotionEvent.ACTION_MOVE || !drag))return true;
            int column=coordinate(drag?at(current.x)+x-touchX:x);
            int row=coordinate(drag?at(current.y)+y-touchY:y);
            CabinBalance next=column==current.x && row==current.y?current:CabinBalance.manual(column,row);
            if(action==MotionEvent.ACTION_UP)run(next);
            else if(!next.same(draft)){
                draft=next;
                render();
            }
            return true;
        }

        @Override protected void onDraw(Canvas canvas){
            float mid=getWidth()/2f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(px(2));
            paint.setColor(0x809d958e);
            canvas.drawPath(cabin,paint);
            canvas.drawLine(mid,px(24),mid,getHeight()-px(24),paint);
            canvas.drawLine(px(24),mid,getWidth()-px(24),mid,paint);
            paint.setStrokeWidth(px(3));
            paint.setColor(Glass.SECONDARY);
            canvas.drawPath(wheel,paint);
            canvas.drawLine(px(69),px(32),px(109),px(32),paint);
            canvas.drawLine(px(89),px(32),px(89),px(47),paint);
            for(int i=0;i<4;i++){
                int mark=canvas.save();
                canvas.translate(px(i%2==0?89:229),px(i<2?96:229));
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xff363434);
                canvas.drawPath(seat,paint);
                paint.setColor(0xff504b48);
                canvas.drawRoundRect(-px(25),-px(33),px(25),px(14),px(10),px(10),paint);
                canvas.drawRoundRect(-px(37),px(20),px(37),px(36),px(7),px(7),paint);
                paint.setColor(0xff686059);
                canvas.drawRoundRect(-px(18),px(24),px(18),px(40),px(6),px(6),paint);
                canvas.restoreToCount(mark);
            }
            if(draft==null)return;
            float x=at(draft.x),y=at(draft.y);
            paint.setColor(0x24ff913e);
            canvas.drawCircle(x,y,px(32),paint);
            paint.setColor(0x99ff913e);
            canvas.drawLine(px(12),y,getWidth()-px(12),y,paint);
            canvas.drawLine(x,px(12),x,getHeight()-px(12),paint);
            paint.setColor(Glass.ACCENT);
            canvas.drawCircle(x,y,px(17),paint);
            paint.setColor(0xff331c10);
            canvas.drawCircle(x,y,px(8),paint);
        }
    }
}
