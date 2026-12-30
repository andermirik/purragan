package dev.univ.nyanplay;

import android.car.hardware.CarPropertyValue;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.ArraySet;
import android.util.Log;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Worker only. The caller owns the adapter and the lifetime of this utterance. */
final class VoiceActions {
    // C281 Climate (FrontAirPresenter, Chair202ruPresenter) and CarInfo.VehicleControlAction.
    private static final int GLOBAL=16777216,FRONT=15;
    private static final int WHEEL=692073816,WINDSHIELD=557855830,DEFROST=322962692;
    private static final int HEAT=356517131,VENT=356517139,WINDOW=322964416,SHADE=557903927;
    private static final int TEMP=358614275,FAN=356517140,SET_FAN=624957704,DIRECTION=356517121;
    private static final int POWER=356517136,AUTO=356517130,AC=356517125,RECIRC=356517128;
    private static final String INVALID="Проверьте команду", UNAVAILABLE="Нет данных от автомобиля";
    private static final String UNCONFIRMED="Автомобиль не подтвердил результат";

    private interface Write {void send() throws Exception;}
    private interface Check {boolean reached() throws Exception;}
    private static final class Refusal extends Exception {
        Refusal(String message){super(message);}
    }

    private final Context context;
    private final CarServiceAdapter car;
    private final BooleanSupplier valid;
    private final long generation;
    private final Set<String> targets=new HashSet<>();
    private final ArraySet<Integer> properties=new ArraySet<>();
    private final List<Write> writes=new ArrayList<>();
    private final List<Check> checks=new ArrayList<>();
    private final List<String> labels=new ArrayList<>();
    private boolean sent,movingGlass,autoOn,hvacOff,defogOn,acOn;
    private Intent projection;
    private String engine;

    private VoiceActions(Context context,CarServiceAdapter car,BooleanSupplier valid){
        this.context=context;
        this.car=car;
        this.valid=valid;
        generation=car==null?-1:car.generation();
    }

    static int maxLevel(String zone){
        return "rear_left".equals(zone)||"rear_right".equals(zone)?2:3;
    }

    static String run(Context context,CarServiceAdapter car,String packet,BooleanSupplier valid)throws Exception{
        VoiceActions plan=new VoiceActions(context,car,valid);
        try {
            plan.prepare(packet);
            return plan.execute();
        } catch(Refusal refused){
            return "!"+(plan.sent?UNCONFIRMED:refused.getMessage());
        } catch(Exception | LinkageError failure){
            Log.w("Purragan","Voice action "+failure.getClass().getSimpleName());
            return "!"+(plan.sent?UNCONFIRMED:"Команда недоступна на этом автомобиле");
        }
    }

    private static void require(boolean ok,String message)throws Refusal{
        if(!ok)throw new Refusal(message);
    }

    private void active()throws Refusal{
        require(valid.getAsBoolean() && !Thread.currentThread().isInterrupted(),"Отменено");
    }

    private void connected()throws Refusal{
        active();
        require(car!=null && car.isConnected() && generation==car.generation(),UNAVAILABLE);
    }

    private <T>CarPropertyValue<T> sample(Class<T> type,int property,int area)throws Exception{
        connected();
        CarPropertyValue<T> result=car.read(type,property,area);
        connected();
        require(result!=null && result.getPropertyId()==property && result.getAreaId()==area &&
                result.getStatus()==CarPropertyValue.STATUS_AVAILABLE && result.getTimestamp()>0 &&
                result.getTimestamp()<=SystemClock.elapsedRealtimeNanos() && type.isInstance(result.getValue()),UNAVAILABLE);
        return result;
    }

    private <T>T read(Class<T> type,int property,int area)throws Exception{
        return sample(type,property,area).getValue();
    }

    // The C281 SDK filters its cached configuration locally. Check the actual
    // write IDs (fan speed has a separate ACK) before dispatching any command.
    private void writable()throws Exception{
        connected();
        Object manager=car.manager("property");
        connected();
        List<?> configs=(List<?>)manager.getClass().getMethod("getPropertyList",ArraySet.class)
                .invoke(manager,properties);
        for(Object config:configs){
            int access=(Integer)config.getClass().getMethod("getAccess").invoke(config);
            if((access&2)!=0)properties.remove(config.getClass().getMethod("getPropertyId").invoke(config));
        }
        require(properties.isEmpty(),"Автомобиль не поддерживает эту команду");
    }

    private int state(int property,int area,int min,int max)throws Exception{
        int n=read(Integer.class,property,area);
        require(n>=min && n<=max,UNAVAILABLE);
        return n;
    }

    private void claim(String target)throws Refusal{
        require(targets.add(target),"Команды противоречат друг другу");
    }

    private static boolean on(String text)throws Refusal{
        require("on".equals(text)||"off".equals(text),INVALID);
        return "on".equals(text);
    }

    private static int number(String value,int min,int max)throws Refusal{
        try {
            int n=Integer.parseInt(value);
            require(n>=min && n<=max && Integer.toString(n).equals(value),INVALID);
            return n;
        } catch(NumberFormatException invalid){throw new Refusal(INVALID);}
    }

    private static String degrees(float n){
        return n==(int)n?Integer.toString((int)n):Float.toString(n);
    }

    private void prepare(String packet)throws Exception{
        active();
        require(packet!=null && !packet.isEmpty(),INVALID);
        for(String command:packet.split(" ",-1)){
            active();
            String[] parts=command.split(":",-1);
            String name=parts[0];
            boolean screen=name.equals("camera")||name.equals("carplay");
            require(parts.length==(screen?1:name.equals("window")||name.equals("seat")?3:2),INVALID);
            String value=parts[parts.length-1];
            if(name.equals("window")){
                window(parts[1],number(value,0,100));
                continue;
            }
            if(name.equals("seat")){
                seat(parts[1],value);
                continue;
            }
            claim(screen?"screen":name.equals("delta")?"climate":name.equals("fan_delta")?"fan":name);
            switch(name){
                case "wheel":
                    wheelReady();
                    binary(WHEEL,0,on(value),"Обогрев руля");
                    break;
                case "windshield":{
                    // This heater alone uses 1 for on, unlike the HVAC defroster.
                    boolean enabled=on(value);
                    integer(WINDSHIELD,GLOBAL,state(WINDSHIELD,GLOBAL,1,2),enabled?1:2);
                    labels.add("Обогрев лобового"+suffix(enabled));
                    break;
                }
                case "rear_glass":binary(DEFROST,2,on(value),"Обогрев заднего стекла");break;
                case "defog":
                    defogOn=on(value);
                    binary(DEFROST,1,defogOn,"Обдув лобового");
                    break;
                case "ventilation":level(VENT,1,value,maxLevel("driver"),"Вентиляция кресла водителя");break;
                case "climate":case "delta":temperature(value,name.equals("delta"));break;
                case "fan":case "fan_delta":fan(value,name.equals("fan_delta"));break;
                case "direction":direction(value);break;
                case "recirc":{
                    boolean enabled=on(value);
                    integer(RECIRC,FRONT,state(RECIRC,FRONT,0,2),enabled?0:1);
                    labels.add("Рециркуляция"+suffix(enabled));
                    break;
                }
                case "hvac":hvacOff=!on(value);binary(POWER,FRONT,!hvacOff,"Климат");break;
                case "auto":autoOn=on(value);binary(AUTO,FRONT,autoOn,"Авто");break;
                case "ac":acOn=on(value);binary(AC,FRONT,acOn,"Кондиционер");break;
                case "shade":{
                    require(value.equals("open")||value.equals("close"),INVALID);
                    int target=value.equals("open")?100:0;
                    movingGlass=true;
                    integer(SHADE,GLOBAL,state(SHADE,GLOBAL,0,100),target);
                    labels.add(target==100?"Шторка открыта":"Шторка закрыта");
                    break;
                }
                case "camera":camera();break;
                case "carplay":
                    projection=new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    require(context.getPackageManager().resolveActivity(projection,0)!=null,"CarPlay недоступен");
                    labels.add("Запускаю CarPlay");
                    break;
                case "status":
                    require(value.equals("engine"),"Запас хода недоступен");
                    SprintTelemetry gauges=new SprintTelemetry();
                    CarPropertyValue<Integer> sample=sample(Integer.class,SprintTelemetry.TEMP,0);
                    gauges.accept(SprintTelemetry.TEMP,0,sample.getValue(),sample.getTimestamp(),
                            SystemClock.elapsedRealtimeNanos());
                    require(gauges.coolant!=SprintTelemetry.UNKNOWN,UNAVAILABLE);
                    engine="Температура двигателя "+gauges.coolant+" °C";
                    break;
                case "roof":throw new Refusal("В машине есть только шторка");
                case "trunk":throw new Refusal("Голосовое управление багажником недоступно");
                case "recall":case "save":throw new Refusal("Управление профилями недоступно");
                default:throw new Refusal("Команда недоступна");
            }
        }
        boolean manual=targets.contains("fan") || targets.contains("direction") || defogOn;
        require(!(autoOn && manual) && !(hvacOff && (manual || targets.contains("climate") || autoOn || acOn)),
                "Команды климата противоречат друг другу");
    }

    private static String suffix(boolean enabled){return enabled?" · вкл.":" · выкл.";}

    private void wheelReady()throws Exception{
        int status=state(WHEEL,1,0,6);
        require(status!=2 && status<4,"Обогрев руля недоступен");
    }

    private void binary(int property,int area,boolean enabled,String label)throws Exception{
        integer(property,area,state(property,area,1,2),enabled?2:1);
        labels.add(label+suffix(enabled));
    }

    private void integer(int property,int area,int before,int target){
        checks.add(()->read(Integer.class,property,area)==target);
        if(before==target)return;
        int writeId=property==FAN?SET_FAN:property;
        properties.add(writeId);
        writes.add(()->{
            if(property==WHEEL)wheelReady();
            // The OEM switches accept REQUEST (3), a toggle. Never replay it.
            boolean toggle=property==POWER || property==AC || property==AUTO;
            if(toggle && state(property,area,1,2)==target)return;
            int command=toggle?3:property==SHADE?target+103:target;
            connected();
            sent=true;
            car.set(Integer.class,writeId,area,command);
        });
    }

    private void seat(String zone,String value)throws Exception{
        claim("seat:"+zone);
        switch(zone){
            case "driver":level(HEAT,1,value,maxLevel(zone),"Подогрев кресла водителя");break;
            case "passenger":level(HEAT,4,value,maxLevel(zone),"Подогрев кресла пассажира");break;
            case "rear_left":level(HEAT,16,value,maxLevel(zone),"Подогрев сзади слева");break;
            case "rear_right":level(HEAT,64,value,maxLevel(zone),"Подогрев сзади справа");break;
            default:throw new Refusal(INVALID);
        }
    }

    private void level(int property,int area,String value,int max,String label)throws Exception{
        int target=value.equals("on")?max:value.equals("off")?0:number(value,1,max);
        if(area==1 && target>0)claim("driverComfort");
        integer(property,area,state(property,area,0,max),target);
        labels.add(label+" · "+(target==0?"выкл.":target));
    }

    private void window(String zone,int percent)throws Exception{
        switch(zone){
            case "all":window("front",percent);window("rear",percent);return;
            case "front":window("driver",percent);window("passenger",percent);return;
            case "rear":window("rear_left",percent);window("rear_right",percent);return;
        }
        claim("window:"+zone);
        int area;
        String label;
        switch(zone){
            case "driver":area=16;label="Окно водителя";break;
            case "passenger":area=64;label="Окно пассажира";break;
            case "rear_left":area=256;label="Окно сзади слева";break;
            case "rear_right":area=1024;label="Окно сзади справа";break;
            default:throw new Refusal(INVALID);
        }
        movingGlass=true;
        integer(WINDOW,area,state(WINDOW,area,0,100),percent);
        labels.add(label+(percent==0?" закрыто":" · "+percent+"%"));
    }

    private void temperature(String text,boolean relative)throws Exception{
        float n;
        try {n=Float.parseFloat(text);}
        catch(NumberFormatException invalid){throw new Refusal(INVALID);}
        require(degrees(n).equals(text) && n*2==(int)(n*2) &&
                (relative?n!=0 && Math.abs(n)<=14:n>=18 && n<=32),INVALID);
        float before=read(Float.class,TEMP,1);
        require(before>=17.5f && before<=32.5f && before*2==(int)(before*2),UNAVAILABLE);
        float target=relative?Math.max(18,Math.min(32,before+n)):n;
        checks.add(()->read(Float.class,TEMP,1)==target);
        if(before!=target){
            properties.add(TEMP);
            writes.add(()->{
                if(relative)require(read(Float.class,TEMP,1)==before,"Температура изменилась");
                connected();
                sent=true;
                car.set(Float.class,TEMP,1,target);
            });
        }
        labels.add("Климат · "+degrees(target).replace('.',',')+" °C");
    }

    private void fan(String value,boolean relative)throws Exception{
        int before=state(FAN,FRONT,0,8);
        int n=relative?number(value,-7,7):number(value,1,8);
        require(n!=0,INVALID);
        int target=relative?Math.max(1,Math.min(8,before+n)):n;
        if(relative && target!=before)
            writes.add(()->require(state(FAN,FRONT,0,8)==before,"Скорость вентилятора изменилась"));
        integer(FAN,FRONT,before,target);
        labels.add("Вентилятор · "+target);
    }

    private void direction(String value)throws Exception{
        int mode;
        String title;
        switch(value){
            case "face":mode=1;title="в лицо";break;
            case "feet":mode=2;title="в ноги";break;
            case "feet_face":mode=3;title="в ноги и лицо";break;
            case "feet_glass":mode=5;title="в ноги и на лобовое";break;
            default:throw new Refusal(INVALID);
        }
        integer(DIRECTION,FRONT,state(DIRECTION,FRONT,1,5),mode);
        labels.add("Обдув "+title);
    }

    // The optional car_ext_evs manager is absent from the Android 9 public SDK.
    // CommonService.CanManager.sendAvmCmd reads GET_AVM_STATUS_CMD (3), data[0].
    private int cameraState(Object manager)throws Exception{
        connected();
        Object reply=manager.getClass().getMethod("sendMessage",int.class).invoke(manager,3);
        require(reply!=null,"Камеры недоступны");
        List<?> data=(List<?>)reply.getClass().getMethod("getDataList").invoke(reply);
        require(data!=null && !data.isEmpty(),"Нет данных от камер");
        Object first=data.get(0);
        int status=(Integer)first.getClass().getMethod("getIntValue").invoke(first);
        require(status==1 || status==2,"Нет данных от камер");
        return status;
    }

    private void camera()throws Exception{
        connected();
        Object manager=car.manager("car_ext_evs");
        if(cameraState(manager)!=1){
            writes.add(()->{
                connected();
                sent=true;
                manager.getClass().getMethod("sendMessage",int.class).invoke(manager,1);
            });
        }
        checks.add(()->cameraState(manager)==1);
        labels.add("Обзор 360°");
    }

    private String execute()throws Exception{
        // All targets have been read before the first write. OEM calls are not
        // transactional. On failure never undo a later manual change or replay.
        if(!properties.isEmpty())writable();
        for(Write write:writes)write.send();
        if(!writes.isEmpty()){
            long until=SystemClock.elapsedRealtime()+(movingGlass?5000:1500);
            int wait=60;
            for(Check check:checks){
                while(!check.reached()){
                    require(SystemClock.elapsedRealtime()<until,UNCONFIRMED);
                    active();
                    SystemClock.sleep(wait);
                    wait=Math.min(wait*2,250);
                }
            }
        }
        active();
        if(projection!=null)context.startActivity(projection);
        if(engine!=null)return "?"+engine;
        return labels.size()==1?labels.get(0):"Выполнено действий · "+labels.size();
    }
}
