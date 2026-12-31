package dev.univ.nyanplay;

import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.TextView;
import android.widget.Toast;

// Optional OEM client. Only the app's own desired position is persistent.
public final class IsgMemory extends Service {
    static final int IGNITION=289408009;
    private static final String KEY="isg_position";
    private static final String IDLE="Положением ISG управляет автомобиль.";
    private static final String WAIT="Проверяем положение ISG…";
    private static final String DENIED="ГУ не разрешило Purragan управлять ISG. Откройте штатные настройки.";
    private static volatile String status=IDLE;
    private static volatile IsgMemory active;
    private static volatile int revision;
    private static int wanted(Context c) {
        int value=c.getSharedPreferences(PlaySettings.PREFERENCES,0).getInt(KEY,0);
        return value==IsgPolicy.ON || value==IsgPolicy.OFF?value:0;
    }

    static String label(){return status;}

    static void sync(Context c) {
        Intent service=new Intent(c,IsgMemory.class);
        if(wanted(c)==0){
            status=IDLE;
            IsgMemory stopping=active;
            if(stopping!=null){
                stopping.closed=true;
                c.stopService(service);
            }
            return;
        }
        if(active!=null && !active.closed)return;
        status=WAIT;
        try{c.startForegroundService(service);}
        catch(RuntimeException e){status="ГУ не запустило службу ISG.";}
    }

    static TextView controls(PlaySettings host) {
        host.section("Автостарт-стоп · ISG");
        host.segments(new String[]{"Не менять","Выключено","Включено"},wanted(host),index->{
            host.getSharedPreferences(PlaySettings.PREFERENCES,0).edit().putInt(KEY,index).apply();
            revision++;
            status=index==0?IDLE:WAIT;
            sync(host);
        });
        sync(host);
        TextView current=host.note(label());
        host.note("Выбранное положение сохраняется в Purragan. Применение проверяется по ответу автомобиля, в том числе после ручного переключения.");
        host.row("ISG в настройках автомобиля","Открыть  ›",()->{
            try {
                host.startActivity(new Intent().setClassName("com.incall.apps.vehiclesetting",
                        "com.incall.apps.vehiclesetting.ui.activity.VehicleActivity").putExtra("VEHICLE_MODEL",524288));
            }catch(ActivityNotFoundException | SecurityException unavailable){
                Toast.makeText(host,"Штатный экран автомобиля недоступен",Toast.LENGTH_LONG).show();
            }
        });
        return current;
    }

    private final HandlerThread thread=new HandlerThread("purragan-isg");
    private final IsgPolicy policy=new IsgPolicy();
    private Handler worker;
    private volatile boolean closed;
    private CarServiceAdapter adapter;
    private int observedRevision;
    private Client client;
    @Override public IBinder onBind(Intent intent){return null;}

    @Override public void onCreate(){
        super.onCreate();
        thread.start();
        worker=new Handler(thread.getLooper());
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("isg","ISG",NotificationManager.IMPORTANCE_LOW));
        startForeground(66,new Notification.Builder(this,"isg").setSmallIcon(getApplicationInfo().icon)
                .setContentTitle("Purragan").setContentText("Контроль положения ISG").build());
        active=this;
    }

    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(wanted(this)==0){closed=true;stopSelf();return START_NOT_STICKY;}
        if(adapter==null)try{
            adapter=CarServiceAdapter.open(this,()->{
                if(!closed){worker.removeCallbacks(tick);worker.post(tick);}
            });
        }catch(SecurityException denied){fail(DENIED);}
        catch(Exception | LinkageError unavailable){
            android.util.Log.w("Purragan","ISG adapter start "+unavailable.getClass().getSimpleName());
            fail("Служба автомобиля недоступна на этой прошивке.");
        }
        if(!closed){worker.removeCallbacks(tick);worker.post(tick);}
        return START_STICKY;
    }

    private void fail(String message){
        if(!closed && wanted(this)!=0)status=message;
        closed=true;
        stopSelf();
    }
    @Override public void onDestroy(){
        closed=true;
        if(active==this)active=null;
        worker.removeCallbacksAndMessages(null);
        if(adapter!=null)adapter.close();
        thread.quitSafely();
        super.onDestroy();
    }

    private boolean current(int desired,int version){
        return !closed && adapter!=null && adapter.isConnected() && client!=null
                && client.generation==adapter.generation() && desired!=0 && version==revision && desired==wanted(this);
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            int version=revision;
            int desired=wanted(IsgMemory.this);
            try{
                if(closed || desired==0 || version!=revision)return;
                if(adapter==null || !adapter.isConnected()){
                    policy.interrupted();
                    status=adapter==null?WAIT:connectionStatus(adapter.status());
                    return;
                }
                if(client==null || client.generation!=adapter.generation()){
                    policy.interrupted();
                    client=new Client(adapter);
                }
                if(!current(desired,version))return;
                if(observedRevision!=version){
                    policy.observe(0,0,0,SystemClock.elapsedRealtime());
                    observedRevision=version;
                }
                int ignition=client.ignition();
                int actual=ignition==4?client.position():0;
                long now=SystemClock.elapsedRealtime();
                if(!current(desired,version)){policy.interrupted();return;}
                IsgPolicy.State state=policy.observe(desired,ignition,actual,now);
                if(state==IsgPolicy.State.APPLY){
                    if(client.ignition()!=4 || client.position()!=actual){
                        if(current(desired,version))status=WAIT;
                        return;
                    }
                    if(!current(desired,version))return;
                    policy.sent(SystemClock.elapsedRealtime());
                    try{client.set(desired);}
                    catch(SecurityException denied){throw denied;}
                    catch(Exception failure){
                        android.util.Log.w("Purragan","ISG write outcome unknown "+failure.getClass().getSimpleName());
                        if(current(desired,version))status="Не удалось переключить ISG. Проверяем состояние.";
                        return;
                    }
                    state=IsgPolicy.State.WAIT;
                }
                if(current(desired,version))status=describe(state,actual);
            }catch(SecurityException denied){fail(DENIED);}
            catch(LinkageError unsupported){fail("Версия службы автомобиля не поддерживается.");}
            catch(Exception unavailable){
                android.util.Log.w("Purragan","ISG read "+unavailable.getClass().getSimpleName());
                policy.interrupted();
                if(current(desired,version))status="Не удалось прочитать положение ISG.";
            }finally{
                if(!closed && wanted(IsgMemory.this)!=0){
                    worker.removeCallbacks(this);
                    worker.postDelayed(this,1000);
                }
            }
        }
    };

    private static String describe(IsgPolicy.State state,int raw){
        switch(state){
            case CONFIRMED:return raw==IsgPolicy.ON?"Сейчас в машине включено":"Сейчас в машине выключено";
            case CHECK:return "Проверяем изменение положения…";
            case WAIT:return "Ждём подтверждения от автомобиля…";
            case UNCONFIRMED:return "Автомобиль не подтвердил изменение ISG.";
            case CONFLICT:return "ISG часто меняется. Восстановление приостановлено.";
            case POWER:return "Ожидаем включения зажигания.";
            default:return "Положение ISG неизвестно.";
        }
    }

    private static String connectionStatus(CarServiceAdapter.Status state){
        switch(state){
            case DENIED:return DENIED;
            case UNAVAILABLE:return "Адаптер автомобиля недоступен. Проверьте диагностику.";
            case DISCONNECTED:return "Связь с автомобилем потеряна. Ожидаем подключения.";
            default:return "Ожидаем подключения к автомобилю.";
        }
    }

    // Only the optional client loads OEM SDK classes. A valid read retains the
    // property's availability and timestamp instead of treating absent data as 0.
    private static final class Client {
        final long generation;
        private final android.car.hardware.property.CarPropertyManager properties;
        private static final int ISG=557846434, AREA=16777216;
        Client(CarServiceAdapter adapter)throws Exception{
            generation=adapter.generation();
            properties=adapter.manager("property",android.car.hardware.property.CarPropertyManager.class);
        }
        int read(int property,int area)throws Exception{
            android.car.hardware.CarPropertyValue<Integer> observed=properties.getProperty(Integer.class,property,area);
            if(observed==null || observed.getStatus()!=0 || observed.getValue()==null || observed.getTimestamp()<0)
                return 0;
            return observed.getValue();
        }
        int ignition()throws Exception{return read(IGNITION,0);}
        int position()throws Exception{return read(ISG,AREA);}
        void set(int value)throws Exception{properties.setProperty(Integer.class,ISG,AREA,value);}
    }
}
