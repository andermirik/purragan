package dev.univ.nyanplay;

import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.ArraySet;
import android.util.Log;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final int RANGE_REMAINING=291504904;
    private static final String INVALID="Проверьте команду", UNAVAILABLE="Нет данных от автомобиля";
    private static final String UNCONFIRMED="Автомобиль не подтвердил результат";

    private interface Write {void send() throws Exception;}
    private interface Check {boolean reached() throws Exception;}
    private static final class Refusal extends Exception {
        Refusal(String message){super(message);}
    }

    private final Context context;
    private CarServiceAdapter car;
    private final BooleanSupplier valid;
    private long generation=-1,connectUntil;
    private CarPropertyManager manager;
    private final Set<String> targets=new HashSet<>();
    private final ArraySet<Integer> properties=new ArraySet<>();
    private final List<Write> writes=new ArrayList<>();
    private final List<Check> checks=new ArrayList<>();
    private final List<String> labels=new ArrayList<>();
    private boolean sent,movingBody,autoOn,hvacOff,defogOn,acOn;
    private Intent projection;
    private static final AtomicBoolean seatBusy=new AtomicBoolean();
    private static final Object seatChannel=new Object();
    // One dispatch marker shared by menu and voice, never an active profile.
    // Even an ambiguous Binder failure may have started a move.
    static final class SeatMove {
        final int target;
        final long startedAt;
        private volatile boolean reached;
        SeatMove(int target){this.target=target;startedAt=SystemClock.elapsedRealtime();}
        void observed(int position){if(position==target)reached=true;}
        boolean reached(){return reached;}
        boolean pending(){
            return !reached && SystemClock.elapsedRealtime()-startedAt<SEAT_RECHECK_MS[SEAT_RECHECK_MS.length-1];
        }
    }
    static volatile SeatMove lastSeatMove;
    static boolean seatInUse(){return seatBusy.get();}
    private static final int[] SEAT_RECHECK_MS={2000,5000,9000};
    private boolean ownsSeat,seatAccepted;
    private boolean returnFromInternet;
    private String reading;
    // Values already sampled during preparation. Only completed plans reach the island.
    private final Map<String,Number> samples=new LinkedHashMap<>();

    private VoiceActions(Context context,CarServiceAdapter car,BooleanSupplier valid){
        this.context=context;
        this.car=car;
        this.valid=valid;
    }

    // Both clarification and dispatch consult the same equipment contract.
    static String unavailable(String packet){
        for(String action:packet.split(" ")){
            int end=action.indexOf(':');
            switch(end<0?action:action.substring(0,end)){
                case "roof":return "В машине есть только шторка";
                // C281RU uses area 2 for closing with the key, not a confirmed actuator.
                case "trunk":return "Голосовое управление багажником недоступно";
                case "save":return "Голосовая запись профилей недоступна";
            }
        }
        return null;
    }

    static final class Result {
        final String outcome,packet;
        final boolean partial;
        final Map<String,Number> samples;
        Result(String outcome,String packet){this(outcome,packet,false,java.util.Collections.emptyMap());}
        Result(String outcome,String packet,boolean partial,Map<String,Number> samples){
            this.samples=samples;
            this.partial=partial;
            this.outcome=outcome;
            this.packet=packet;
        }
    }

    // A plan owns its prepared writes, confirmations and seat lock. A compound
    // utterance shares one connection generation, config lookup and wait budget.
    private String display;
    private String problem;

    static Result dispatch(Context context,CarServiceAdapter car,String packet,BooleanSupplier valid)throws Exception{
        if(packet==null || !packet.contains(" "))return run(context,car,packet,valid);
        List<String> input=Arrays.asList(packet.split(" ",-1));
        if(input.contains(""))return new Result("!"+INVALID,"");
        List<String> codes=VoiceNluPlan.independent(input);
        Map<String,List<String>> groups=new LinkedHashMap<>();
        for(String code:codes)
            groups.computeIfAbsent(VoiceNluPlan.group(code,codes),key->new ArrayList<>()).add(code);
        if(groups.isEmpty())return new Result("!Команды противоречат друг другу","");
        VoiceActions owner=new VoiceActions(context,car,valid);
        List<VoiceActions> plans=new ArrayList<>();
        try{
            for(List<String> group:groups.values()){
                owner.active();
                VoiceActions plan=new VoiceActions(context,owner.car,valid);
                plans.add(plan);
                plan.generation=owner.generation;
                plan.connectUntil=owner.connectUntil;
                plan.manager=owner.manager;
                try{
                    plan.display=String.join(" ",plan.prepare(String.join(" ",group)));
                    owner.properties.addAll(plan.properties);
                }catch(Refusal refused){
                    if(INVALID.equals(refused.getMessage()))throw refused;
                    plan.problem=refused.getMessage();
                }catch(Exception | LinkageError error){
                    plan.problem=UNAVAILABLE;
                }
                owner.car=plan.car;
                owner.manager=plan.manager;
                owner.generation=plan.generation;
                owner.connectUntil=plan.connectUntil;
                owner.checkSession();
            }
            if(!owner.properties.isEmpty()){
                try{owner.findUnwritable();}
                catch(Exception | LinkageError error){
                    for(VoiceActions plan:plans)if(!plan.properties.isEmpty())plan.problem=UNAVAILABLE;
                }
            }
            owner.checkSession();
            boolean moving=false;
            for(VoiceActions plan:plans){
                if(plan.problem!=null)continue;
                if(!java.util.Collections.disjoint(owner.properties,plan.properties)){
                    plan.problem="Автомобиль не поддерживает эту команду";
                    continue;
                }
                try{plan.send();}
                catch(Exception | LinkageError error){plan.failed(error);}
                owner.checkSession();
                moving|=plan.movingBody;
            }
            long until=SystemClock.elapsedRealtime()+(moving?5000:1500);
            for(VoiceActions plan:plans){
                if(plan.problem!=null || plan.projection!=null)continue;
                try{plan.confirm(until);}
                catch(Exception | LinkageError error){plan.failed(error);}
                owner.checkSession();
            }
            for(VoiceActions plan:plans)if(plan.problem==null && plan.projection!=null){
                try{plan.confirm(until);}
                catch(Exception | LinkageError error){plan.failed(error);}
            }
            List<String> done=new ArrayList<>(),readings=new ArrayList<>();
            String failure=null;
            List<String> descriptions=new ArrayList<>();
            for(VoiceActions plan:plans){
                if(plan.problem!=null){
                    if(failure==null || plan.sent)failure=plan.failure(plan.problem);
                }else{
                    done.add(plan.display);
                    owner.samples.putAll(plan.samples);
                    descriptions.addAll(plan.labels);
                    if(plan.reading!=null)readings.add(plan.reading);
                }
            }
            if(done.isEmpty())return new Result(failure,"");
            String outcome=descriptions.size()==1?descriptions.get(0):"Выполнено действий · "+descriptions.size();
            if(!readings.isEmpty())outcome="?"+String.join("\n",readings);
            return new Result(outcome,String.join(" ",done),failure!=null || new HashSet<>(input).size()!=codes.size(),owner.samples);
        }catch(Refusal stopped){
            for(VoiceActions plan:plans)if(plan.sent || plan.seatAccepted)
                return new Result(plan.failure(stopped.getMessage()),"");
            return new Result("!"+stopped.getMessage(),"");
        }finally{
            for(VoiceActions plan:plans)if(plan.ownsSeat)seatBusy.set(false);
            if(car==null && owner.car!=null)owner.car.close();
        }
    }

    private void checkSession()throws Refusal{
        if(generation>=0)connected();else active();
    }

    private void failed(Throwable error){
        problem=error instanceof Refusal?error.getMessage():UNAVAILABLE;
    }

    // A caller may supply its existing adapter. Otherwise open only when the
    // first property is needed (no car session for an empty seat or CarPlay).
    static Result run(Context context,CarServiceAdapter car,String packet,BooleanSupplier valid)throws Exception{
        VoiceActions plan=new VoiceActions(context,car,valid);
        try {
            String[] display=plan.prepare(packet);
            return new Result(plan.execute(),String.join(" ",display),false,plan.samples);
        } catch(Refusal refused){
            return new Result(plan.failure(refused.getMessage()),"");
        } catch(Exception | LinkageError failure){
            Log.w("Purragan","Voice action "+failure.getClass().getSimpleName());
            return new Result(plan.failure("Команда недоступна на этом автомобиле"),"");
        } finally{
            if(plan.ownsSeat)seatBusy.set(false);
            if(car==null && plan.car!=null)plan.car.close();
        }
    }

    private String failure(String reason){
        if(seatAccepted)return "!Команда креслу принята. Проверьте остальные действия";
        return "!"+(sent?UNCONFIRMED:reason);
    }

    // Separate input from the menu. A voice packet can never enter this path.
    static String saveSeat(Context context,CarServiceAdapter car,int slot,int expected,BooleanSupplier valid){
        VoiceActions plan=new VoiceActions(context,car,valid);
        try{
            require(car!=null,UNAVAILABLE);
            require(plan.lockSeat(slot)==expected,"Профиль изменился. Проверьте его ещё раз");
            plan.seatEquipment();
            plan.writable();
            int position=plan.readSeat();
            if(expected!=position)SeatProfiles.store(context,slot,position);
            return "Профиль "+slot+" сохранён";
        }catch(Refusal refused){
            return "!"+refused.getMessage();
        }catch(Exception | LinkageError failure){
            Log.w("Purragan","Save seat "+failure.getClass().getSimpleName());
            return "!Не удалось сохранить профиль "+slot;
        }finally{
            if(plan.ownsSeat)seatBusy.set(false);
        }
    }

    private int readSeat()throws Exception{
        byte[] reply=exchangeSeat(0);
        require(reply.length>=5,"Нет координат кресла");
        int position=SeatProfiles.position(reply[1],reply[3],reply[4]);
        require(position>0,"Некорректное положение кресла");
        connected();
        return position;
    }

    // A snapshot uses the OEM position request, without storing a slot. Keep
    // one adapter for the series, but never reserve the seat between samples.
    static int measureSeat(Context context,SeatMove move,BooleanSupplier valid){
        VoiceActions plan=new VoiceActions(context,null,
                ()->valid.getAsBoolean() && lastSeatMove==move && !seatInUse());
        try{
            plan.seatEquipment();
            plan.writable();
            if(move==null || !move.pending())return plan.readSeat();
            // The ACK may arrive before the motors finish. Never light up
            // another position passed on the way, or replay missed checks.
            boolean matched=false;
            for(int delay:SEAT_RECHECK_MS){
                long due=move.startedAt+delay;
                long remaining=due-SystemClock.elapsedRealtime();
                if(remaining<0)continue;
                while(remaining>0){
                    plan.active();
                    SystemClock.sleep(Math.min(remaining,100));
                    remaining=due-SystemClock.elapsedRealtime();
                }
                int position=plan.readSeat();
                // The motor can pass through the target and stop one code away.
                // Keep the final reading for diagnostics, even on a mismatch.
                if((matched && position==move.target) || delay==SEAT_RECHECK_MS[SEAT_RECHECK_MS.length-1]){
                    move.observed(position);
                    return position;
                }
                matched=position==move.target;
            }
        }catch(Refusal ignored){
            // Loss of telemetry or a superseding command clears the highlight.
        }catch(Exception | LinkageError error){
            Log.w("Purragan","Seat position "+error.getClass().getSimpleName());
        }finally{
            if(plan.car!=null)plan.car.close();
        }
        return 0;
    }

    private static void require(boolean ok,String message)throws Refusal{
        if(!ok)throw new Refusal(message);
    }

    private void active()throws Refusal{
        require(valid.getAsBoolean() && !Thread.currentThread().isInterrupted(),"Отменено");
    }

    private void connected()throws Refusal{
        active();
        if(car==null)car=CarServiceAdapter.open(context,null);
        if(generation<0){
            // Same cold connection budget as CabinPanel. Never move a prepared
            // command to a replacement connection or replay a write.
            if(connectUntil==0)connectUntil=SystemClock.elapsedRealtime()+8000;
            require(SystemClock.elapsedRealtime()<connectUntil,UNAVAILABLE);
            while(car.status()==CarServiceAdapter.Status.CONNECTING){
                require(SystemClock.elapsedRealtime()<connectUntil,UNAVAILABLE);
                SystemClock.sleep(30);
                active();
            }
            require(car.isConnected(),UNAVAILABLE);
            generation=car.generation();
        }
        require(car.isConnected() && generation==car.generation(),UNAVAILABLE);
    }

    private <T>CarPropertyValue<T> sample(Class<T> type,int property,int area)throws Exception{
        connected();
        if(manager==null){
            manager=car.manager("property",CarPropertyManager.class);
            connected();
        }
        // The OEM SDK checks exact class equality. Gear vectors can arrive as
        // Object[] or Integer[] after unparcelling, as in CarSensorManager.
        CarPropertyValue<T> result=property==SprintSpeed.GEAR?manager.getProperty(property,area):
                manager.getProperty(type,property,area);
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
        findUnwritable();
        require(properties.isEmpty(),"Автомобиль не поддерживает эту команду");
    }

    private void findUnwritable()throws Exception{
        connected();
        List<?> configs=(List<?>)manager.getClass().getMethod("getPropertyList",ArraySet.class)
                .invoke(manager,properties);
        for(Object config:configs){
            int access=(Integer)config.getClass().getMethod("getAccess").invoke(config);
            if((access&2)!=0)properties.remove(config.getClass().getMethod("getPropertyId").invoke(config));
        }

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

    private String[] prepare(String packet)throws Exception{
        active();
        require(packet!=null && !packet.isEmpty(),INVALID);
        String[] commands=packet.split(" ",-1);
        for(int i=0;i<commands.length;i++){
            active();
            String[] parts=commands[i].split(":",-1);
            String name=parts[0];
            boolean screen=name.equals("camera")||name.equals("carplay");
            require(parts.length==(screen?1:name.equals("window")||name.equals("seat")?3:2),INVALID);
            String value=parts[parts.length-1];
            if(name.equals("window")){
                window(parts[1],number(value,0,100));
                continue;
            }
            if(name.equals("seat")){
                commands[i]="seat:"+parts[1]+":"+seat(parts[1],value);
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
                case "ventilation":
                    commands[i]="ventilation:"+level(VENT,1,value,VoiceNluData.maxLevel("driver"),"Вентиляция кресла водителя");
                    break;
                case "climate":case "delta":commands[i]="climate:"+temperature(value,name.equals("delta"));break;
                case "fan":case "fan_delta":commands[i]="fan:"+fan(value,name.equals("fan_delta"));break;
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
                    integer(SHADE,GLOBAL,state(SHADE,GLOBAL,0,100),target);
                    labels.add(target==100?"Шторка открыта":"Шторка закрыта");
                    break;
                }
                case "camera":camera();break;
                case "spoiler":spoiler(value);break;
                case "recall":recall(number(value,1,SeatProfiles.COUNT));break;
                case "carplay":
                    projection=new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    require(context.getPackageManager().resolveActivity(projection,0)!=null,"CarPlay недоступен");
                    returnFromInternet=InternetSession.active(context);
                    checkProjection();
                    labels.add(returnFromInternet?"Возвращаюсь в CarPlay":"Запускаю CarPlay");
                    break;
                case "status":
                    if(value.equals("range")){
                        // Android Vehicle HAL RANGE_REMAINING is a global float in metres.
                        float metres=read(Float.class,RANGE_REMAINING,0);
                        require(Float.isFinite(metres) && metres>=0,UNAVAILABLE);
                        reading="Запас хода · "+(metres>0 && metres<1000?"<1":Long.toString((long)(metres/1000)))+" км";
                        break;
                    }
                    require(value.equals("engine"),INVALID);
                    SprintTelemetry gauges=new SprintTelemetry();
                    CarPropertyValue<Integer> sample=sample(Integer.class,SprintTelemetry.TEMP,0);
                    gauges.accept(SprintTelemetry.TEMP,0,sample.getValue(),sample.getTimestamp(),
                            SystemClock.elapsedRealtimeNanos());
                    require(gauges.coolant!=SprintTelemetry.UNKNOWN,UNAVAILABLE);
                    samples.put("engine",gauges.coolant);
                    reading="Температура двигателя "+gauges.coolant+" °C";
                    break;
                default:
                    String reason=unavailable(name);
                    throw new Refusal(reason==null?"Команда недоступна":reason);
            }
        }
        boolean manual=targets.contains("fan") || targets.contains("direction") || defogOn;
        require(!(autoOn && manual) && !(hvacOff && (manual || targets.contains("climate") || autoOn || acOn)),
                "Команды климата противоречат друг другу");
        return commands;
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
            if(property==WINDOW || property==SHADE)movingBody=true;
            sent=true;
            manager.setProperty(Integer.class,writeId,area,command);
        });
    }

    private int lockSeat(int slot)throws Exception{
        active();
        require(slot>=1 && slot<=SeatProfiles.COUNT,INVALID);
        require(seatBusy.compareAndSet(false,true),"Уже выполняется команда кресла");
        ownsSeat=true;
        try{return SeatProfiles.read(context,slot);}
        catch(IOException error){
            Log.w("Purragan","Seat profile read "+error.getClass().getSimpleName());
            throw new Refusal("Не удалось прочитать профиль "+slot);
        }
    }

    private void seatEquipment()throws Exception{
        require(SeatProfiles.supported(read(byte[].class,SonyDsp.CONFIG,0)),
                "Память кресла недоступна в этой комплектации");
        properties.add(SeatProfiles.PROPERTY);
    }

    private void recall(int slot)throws Exception{
        int position=lockSeat(slot);
        require(position>0,"Сначала сохраните профиль "+slot+" в разделе «Автомобиль»");
        seatEquipment();
        // Preflight every target before registering. Stop the rest of the
        // packet if the driving state or the DSM response disallows recall.
        writes.add(0,()->{
            // Match the stock recall protocol. The controller need not
            // answer a coordinate query before accepting a saved position.
            exchangeSeat(position);
            seatAccepted=true;
            labels.add("Профиль "+slot+" · Команда принята");
        });
    }

    private void parked()throws Exception{
        require(read(Integer.class,IsgMemory.IGNITION,0)==4,"Включите зажигание");
        Object[] gear=read(Object[].class,SprintSpeed.GEAR,0);
        require(gear.length>=2 && Integer.valueOf(0).equals(gear[0]) && gear[1] instanceof Integer,UNAVAILABLE);
        require(Integer.valueOf(0).equals(gear[1]),"Переведите селектор в P");
        require(read(Integer.class,SprintSpeed.VALID,0)==0,UNAVAILABLE);
        float speed=read(Float.class,SprintSpeed.SPEED,0);
        // 281RU BodySettings compares the whole part of the OEM speed with 3.
        require(Float.isFinite(speed) && speed>=0 && (int)speed<=3,"Остановите автомобиль");
    }

    private byte[] exchangeSeat(int position)throws Exception{
        // The channel has no correlation ID. Give explicit commands priority
        // until a measurement is on the wire, then drain its reply first.
        synchronized(seatChannel){
            return exchangeSeatLocked(position);
        }
    }

    private byte[] exchangeSeatLocked(int position)throws Exception{
        int id=SeatProfiles.PROPERTY;
        SeatReply reply=new SeatReply();
        connected();
        try{
            require(manager.registerListener(reply,id,0f),"Нет связи с памятью кресла");
            parked();
            byte[] request=SeatProfiles.request(position);
            connected();
            if(position!=0)lastSeatMove=new SeatMove(position);
            reply.start=SystemClock.elapsedRealtimeNanos();
            boolean dispatched=false;
            try{
                manager.setProperty(byte[].class,id,0,request);
                dispatched=true;
            }catch(Exception | LinkageError error){
                Log.w("Purragan","Seat command "+error.getClass().getSimpleName());
            }
            // No request ID. A binder exception can occur *after* dispatch.
            // Drain the ambiguous reply window even on cancellation or error.
            while((!dispatched || reply.bytes==null) && SystemClock.elapsedRealtimeNanos()-reply.start<SeatReply.WINDOW)
                SystemClock.sleep(15);
            require(dispatched,"Не удалось подтвердить команду кресла");
            connected();
            require(reply.bytes!=null,position==0?"Нет ответа на запрос положения кресла":"Кресло не подтвердило команду");
            require(reply.bytes.length>0 && reply.bytes[0]==10,"Кресло отклонило команду");
            return reply.bytes;
        }finally{
            // The SDK may have added the local listener even when registration failed.
            try{manager.unregisterListener(reply,id);}
            catch(RuntimeException | LinkageError error){
                Log.w("Purragan","Seat unsubscribe "+error.getClass().getSimpleName());
            }
        }
    }

    private static final class SeatReply implements CarPropertyManager.CarPropertyEventListener {
        static final long WINDOW=1_000_000_000L;
        volatile long start=Long.MAX_VALUE;
        volatile byte[] bytes;

        public synchronized void onChangeEvent(CarPropertyValue event){
            if(event==null || bytes!=null || event.getPropertyId()!=SeatProfiles.PROPERTY ||
                    event.getAreaId()!=0 || event.getTimestamp()<=start)return;
            long now=SystemClock.elapsedRealtimeNanos();
            if(event.getTimestamp()>now || now-start>WINDOW)return;
            if(event.getStatus()!=CarPropertyValue.STATUS_AVAILABLE || !(event.getValue() instanceof byte[])){
                bytes=new byte[0];
                return;
            }
            byte[] raw=(byte[])event.getValue();
            if(raw.length>0 && (raw[0]==9 || raw[0]==10))bytes=raw.clone();
        }
        public synchronized void onErrorEvent(int id,int area){
            if(id==SeatProfiles.PROPERTY && area==0 && start!=Long.MAX_VALUE && bytes==null)bytes=new byte[0];
        }
    }

    private String seat(String zone,String value)throws Exception{
        claim("seat:"+zone);
        switch(zone){
            case "driver":return level(HEAT,1,value,VoiceNluData.maxLevel(zone),"Подогрев кресла водителя");
            case "passenger":return level(HEAT,4,value,VoiceNluData.maxLevel(zone),"Подогрев кресла пассажира");
            case "rear_left":return level(HEAT,16,value,VoiceNluData.maxLevel(zone),"Подогрев сзади слева");
            case "rear_right":return level(HEAT,64,value,VoiceNluData.maxLevel(zone),"Подогрев сзади справа");
            default:throw new Refusal(INVALID);
        }
    }

    private String level(int property,int area,String value,int max,String label)throws Exception{
        int target=value.equals("on")?max:value.equals("off")?0:number(value,1,max);
        if(area==1 && target>0)claim("driverComfort");
        integer(property,area,state(property,area,0,max),target);
        labels.add(label+" · "+(target==0?"выкл.":target));
        return target==0?"off":Integer.toString(target);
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
        int before=state(WINDOW,area,0,100);
        samples.put(zone,before);
        integer(WINDOW,area,before,percent);
        labels.add(label+(percent==0?" закрыто":" · "+percent+"%"));
    }

    // CarControlHelper.getElectricTail: area 3 reports height (1..101),
    // area 4 reports motion. A command in area 3 is NOT a height.
    private int spoilerState()throws Exception{
        int height=state(SprintTelemetry.WING,3,1,101);
        int motion=state(SprintTelemetry.WING,4,1,3);
        if(motion!=1)return 0;
        return height>=95?1:height==1?2:0;
    }

    private void spoiler(String value)throws Exception{
        require(value.equals("up") || value.equals("down"),INVALID);
        int command=value.equals("up")?1:2;
        int before=spoilerState();
        require(before!=0,"Положение спойлера не подтверждено");
        labels.add(command==1?"Спойлер поднят":"Спойлер опущен");
        checks.add(()->spoilerState()==command);
        if(before==command)return;
        properties.add(SprintTelemetry.WING);
        writes.add(()->{
            int current=spoilerState();
            if(current==command)return;
            require(current==before,"Положение спойлера изменилось");
            connected();
            movingBody=true;
            sent=true;
            manager.setProperty(Integer.class,SprintTelemetry.WING,3,command);
        });
    }

    private String temperature(String text,boolean relative)throws Exception{
        float n;
        try {n=Float.parseFloat(text);}
        catch(NumberFormatException invalid){throw new Refusal(INVALID);}
        require(degrees(n).equals(text) && n*2==(int)(n*2) &&
                (relative?n!=0 && Math.abs(n)<=14:n>=18 && n<=32),INVALID);
        float before=read(Float.class,TEMP,1);
        require(before>=17.5f && before<=32.5f && before*2==(int)(before*2),UNAVAILABLE);
        samples.put("climate",before);
        float target=relative?Math.max(18,Math.min(32,before+n)):n;
        require(!relative || (target-before)*n>=0,"Достигнут предел температуры");
        checks.add(()->read(Float.class,TEMP,1)==target);
        if(before!=target){
            properties.add(TEMP);
            writes.add(()->{
                if(relative)require(read(Float.class,TEMP,1)==before,"Температура изменилась");
                connected();
                sent=true;
                manager.setProperty(Float.class,TEMP,1,target);
            });
        }
        labels.add("Климат · "+degrees(target).replace('.',',')+" °C");
        return degrees(target);
    }

    private int fanSpeed()throws Exception{
        // Both 0 and 9 mean off in C281 AirVolumeView and VehicleControlAction.
        int speed=state(FAN,FRONT,0,9);
        return speed==9?0:speed;
    }

    private int fan(String value,boolean relative)throws Exception{
        int before=fanSpeed();
        int n=relative?number(value,-7,7):number(value,1,8);
        require(n!=0,INVALID);
        int target=relative?Math.max(1,Math.min(8,before+n)):n;
        require(!relative || (target-before)*n>=0,"Вентилятор уже выключен");
        if(relative && target!=before)
            writes.add(()->require(fanSpeed()==before,"Скорость вентилятора изменилась"));
        integer(FAN,FRONT,before,target);
        labels.add("Вентилятор · "+target);
        return target;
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
        connected();
        require(reply!=null,"Камеры недоступны");
        List<?> data=(List<?>)reply.getClass().getMethod("getDataList").invoke(reply);
        require(data!=null && !data.isEmpty(),"Нет данных от камер");
        Object first=data.get(0);
        require(first!=null,"Нет данных от камер");
        int status=(Integer)first.getClass().getMethod("getIntValue").invoke(first);
        require(status==1 || status==2,"Нет данных от камер");
        return status;
    }

    private void camera()throws Exception{
        connected();
        Object evs=car.manager("car_ext_evs");
        if(cameraState(evs)!=1){
            writes.add(()->{
                connected();
                sent=true;
                evs.getClass().getMethod("sendMessage",int.class).invoke(evs,1);
            });
        }
        checks.add(()->cameraState(evs)==1);
        labels.add("Обзор 360°");
    }

    private void checkProjection()throws Refusal{
        require(!LocalWifiService.internetSwitching() && (!returnFromInternet || !LocalWifiService.isBusy()),
                "Переключается Wi-Fi");
        require(!returnFromInternet || !UpdatePanel.downloading(),"Сначала дождитесь загрузки обновления");
    }

    private String execute()throws Exception{
        // All targets have been read before the first write. OEM calls are not
        // transactional. On failure never undo a later manual change or replay.
        if(!properties.isEmpty())writable();
        send();
        return confirm(SystemClock.elapsedRealtime()+(movingBody?5000:1500));
    }

    private void send()throws Exception{
        for(Write write:writes)write.send();
    }

    private String confirm(long until)throws Exception{
        if(sent){
            int wait=60;
            // Poll only the lagging target. After any wait, verify the whole
            // set again: another switch or the driver may have changed it.
            for(int i=0;i<checks.size();){
                Check check=checks.get(i);
                if(check.reached()){i++;continue;}
                do{
                    require(SystemClock.elapsedRealtime()<until,UNCONFIRMED);
                    active();
                    SystemClock.sleep(wait);
                    wait=Math.min(wait*2,250);
                }while(!check.reached());
                i=i==0?1:0;
            }
        }
        if(generation>=0)connected();else active();
        if(projection!=null){
            checkProjection();
            require(returnFromInternet==InternetSession.active(context),"Режим подключения изменился");
            active();
            // Same operation as «Вернуться в CarPlay». Launching MainActivity
            // directly during the temporary Wi-Fi session reopens Internet only.
            if(returnFromInternet)InternetSession.request(context,false,true);
            else context.startActivity(projection);
        }
        if(reading!=null)return "?"+reading;
        return labels.size()==1?labels.get(0):"Выполнено действий · "+labels.size();
    }
}
