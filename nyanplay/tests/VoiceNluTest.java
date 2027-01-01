package dev.univ.nyanplay;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;

public final class VoiceNluTest {
    private static void expect(VoiceNlu voice,String text,String expected) throws Exception {
        String actual=voice.accept(text);
        if(!expected.equals(actual))
            throw new AssertionError(text+" expected "+expected+", got "+actual);
    }

    // A later model can either resolve the whole request or abstain. A subset,
    // a reversed direction or a follow-up for only one action is never valid.
    private static void allOrNone(VoiceNlu voice,String text,String expected) throws Exception {
        String actual=voice.accept(text);
        if(!actual.isEmpty() && !actual.equals(expected))
            throw new AssertionError(text+" expected all of "+expected+" or no call, got "+actual);
    }

    private static void compounds(VoiceNlu voice) throws Exception {
        expect(voice,"вызови профиль кресла и включи вторую скорость вентилятора","fan:2");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"включи подогрев кресла водителя на два и выбери профиль кресла","seat:driver:2");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"вызови профиль и включи обогрев сиденья водителя на три","seat:driver:3");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"вызови профиль кресла и поставь двадцать три","climate:23");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"сохрани второй профиль кресла и включи обогрев руля","wheel:on");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"включи вентиляцию задних сидений и согрей руль","wheel:on");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"подними спойлер и закрой окно справа","spoiler:up");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"подними спойлер и открой окно справа на 25%","spoiler:up");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"открой окно слева на 15 процентов и опусти спойлер","spoiler:down");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"включи подогрев кресла водителя на три и открой окно на 25 процентов","seat:driver:3");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"открой окно на 25 процентов и включи подогрев кресла водителя на три","seat:driver:3");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"включи кондиционер и закрой окно сзади","ac:on");
        assert voice.skipped() && voice.pendingTarget().isEmpty();
        expect(voice,"включи обогрев руля и включи камеры и включи карплей","wheel:on");
        expect(voice,"если похолодает включи обогрев руля и открой люк","");
        expect(voice,"«включи обогрев руля и сохрани профиль два»","");
        expect(voice,"включи обогрев руля и не открывай люк","cancel");
        expect(voice,"открой окно и закрой все окна","");
        expect(voice,"открой люк и открой все окна без водительского","");
        expect(voice,"открой люк и открой все окна без задних","");
        expect(voice,"открой люк и открой окно без пассажирского","");
        expect(voice,"открой все окна без водительского и открой люк","");
        expect(voice,"включи обогрев руля и выключи обогрев руля и включи кондиционер","ac:on");
        expect(voice,"поставь климат на 23 и поставь климат на 25 и включи обогрев руля","wheel:on");
        expect(voice,"сохрани профиль два и вызови профиль два","");
        expect(voice,"удали второй профиль и вызови второй профиль","");
        expect(voice,"открой все окна и сохрани профиль после остановки","");
        expect(voice,"сохрани профиль два и вызови профиль два и включи обогрев руля","wheel:on");
        expect(voice,"включи обогрев руля и открой окно и закрой все окна","wheel:on");
        expect(voice,"скажи запас хода и скажи температуру двигателя","status:range status:engine");
        expect(voice,"включи обогрев руля и открой окно","wheel:on");
        expect(voice,"у водителя","");
        expect(voice,"включи обогрев руля","wheel:on");
        assert !voice.skipped();
        for(String text:new String[]{
                "у пассажира спереди подогрей сиденье и закрой окно",
                "у пассажира спереди подогрей сиденье и закрой окно справа",
                "подними спойлер и скажи температуру двигателя и запас хода",
                "скажи запас хода и температуру двигателя и открой все окна",
                "включи вентиляцию моего кресла а пассажиру подогрев послабее"})
            expect(voice,text,"");
        expect(voice,"включи обогрев заднего","?Включить обогрев заднего стекла или кресла?");
        expect(voice,"стекла","rear_glass:on");
        expect(voice,"выключи обогрев заднего","?Выключить обогрев заднего стекла или кресла?");
        if(voice.choices().length!=3 || !voice.select(2).equals("seat:rear_right:off"))throw new AssertionError();
        expect(voice,"включи обогрев сзади","?Включить обогрев заднего стекла или кресла?");
        expect(voice,"кресла","?У какого заднего кресла включить подогрев?");
        expect(voice,"правого","seat:rear_right:on");
        expect(voice,"включи автоматический режим","?Включить автоматический режим климата?");
        expect(voice,"да","auto:on");
        expect(voice,"выключи автоматический режим","?Выключить автоматический режим климата?");
        expect(voice,"нет","cancel");
        expect(voice,"открой все окна и опусти спойлер","window:all:100 spoiler:down");
        expect(voice,"за водителем открой окно, а справа сзади закрой","window:rear_left:100 window:rear_right:0");
        expect(voice,"у пассажира спереди подогрей сиденье и закрой ему окно","seat:passenger:on window:passenger:0");
        expect(voice,"окно мне закрой дай обдув на лобовое и подогрев на заднее стекло",
                "rear_glass:on defog:on window:driver:0");
        expect(voice,"закрой задние окна и открой шторку","window:rear:0 shade:open");
        expect(voice,"подними спойлер и открой заднее правое окно на 25%","window:rear_right:25 spoiler:up");
        expect(voice,"подними спойлер и опусти оба передних окна на 37 процентов","window:front:37 spoiler:up");
        allOrNone(voice,"закрой передние окна и открой задние","window:front:0 window:rear:100");
        expect(voice,"закрой передние окна и открой задние окна","window:front:0 window:rear:100");
        expect(voice,"правое переднее сиденье погрей на самом слабом режиме","seat:passenger:1");
        expect(voice,"выключи электрообогрев лобового и еще вруби подогрев руля и охлади водительское кресло на второй скорости",
                "wheel:on windshield:off ventilation:2");
        expect(voice,"выключи обогрев заднего кресла","?У какого заднего кресла выключить подогрев?");
        expect(voice,"ну давай","?У какого заднего кресла выключить подогрев?");
        expect(voice,"отмена","cancel");
        expect(voice,"у меня от ветра в левое окно ухо продуло","");
        expect(voice,"подогрев моего кресла включи а окна сзади давай","");
        expect(voice,"спереди подогрев обоим на единицу а заднее правое","");
        allOrNone(voice,"обогрев сзади правое кресло на два левое на один","seat:rear_left:1 seat:rear_right:2");
        allOrNone(voice,"мне окно приоткрой на четверть пассажиру закрой и грей его кресло",
                "seat:passenger:on window:driver:25 window:passenger:0");
        allOrNone(voice,"сзади открой правое окно на четверть а левое закрой","window:rear_left:0 window:rear_right:25");
        allOrNone(voice,"закрой передние стёкла за мной окно опусти на четверть за пассажиром полностью",
                "window:rear_left:25 window:rear_right:100 window:front:0");
        allOrNone(voice,"опусти мне стекло полностью пассажиру наполовину а сзади оба на четверть",
                "window:driver:100 window:passenger:50 window:rear:25");
        allOrNone(voice,"спереди закрой окна сзади оба опусти водительское кресло грей на минимуме",
                "seat:driver:1 window:front:0 window:rear:100");
        allOrNone(voice,"слева на обоих креслах подогрев на один","seat:driver:1 seat:rear_left:1");
        allOrNone(voice,"обогрев моего сиденья на минимум пассажиру и за мной на два",
                "seat:driver:1 seat:passenger:2 seat:rear_left:2");
        allOrNone(voice,"включи задним обоим нагрев сидений на единичку и закрой им окна",
                "seat:rear_left:1 seat:rear_right:1 window:rear:0");
        allOrNone(voice,"подними стекло у пассажира мне поставь нагрев кресла на единичку",
                "seat:driver:1 window:passenger:0");
        allOrNone(voice,"мне и пассажиру обогрев сидений на полную и руль согрей",
                "wheel:on seat:driver:3 seat:passenger:3");
        allOrNone(voice,"без кондиционера душно включи его","ac:on");
        allOrNone(voice,"сделай обдув на ноги и ветровое стекло сразу","direction:feet_glass");
        allOrNone(voice,"снизь обдув до единицы","fan:1");
        allOrNone(voice,"на двойке пусть дует и в лицо и в ноги","fan:2 direction:feet_face");
        expect(voice,"переключи обзор на правое переднее колесо","");
        expect(voice,"покажи мне обзор на триста","");
        expect(voice,"я знаю запас хода в километрах","");
        expect(voice,"подогрев кресла у меня двойка у пассажира единица","");
        expect(voice,"переключи с обдува ног на обдув","");
        expect(voice,"хватит с меня подогрева кресла отключи его","");
        expect(voice,"надо лед со стекла убрать запускай нагрев","");
        allOrNone(voice,"нагрей салон на градус, поток к ногам и скорость вентилятора на два",
                "fan:2 direction:feet delta:1");
        expect(voice,"за пассажиром стекло опусти а за мной подними","window:rear_left:0 window:rear_right:100");
        expect(voice,"запрети открывать окна сзади","");
        allOrNone(voice,"выключи кондей подай воздух с улицы на третьей скорости","ac:off recirc:off fan:3");
        expect(voice,"включи обогрев заднего стекла","rear_glass:on");
        expect(voice,"включи обогрев заднего и лобового","windshield:on rear_glass:on");
        expect(voice,"скажи температуру двигателя и выставь 25 градусов","climate:25 status:engine");
        expect(voice,"температуру на градус теплее и скажи запас хода","delta:1 status:range");
        expect(voice,"поставь климат на 22 и открой окно водителя на 50 процентов","climate:22 window:driver:50");
        expect(voice,"открой мое окно на 37 процентов и поставь температуру на 22","climate:22 window:driver:37");
        expect(voice,"открой водительское окно на 25 процентов и вентилятор на два","fan:2 window:driver:25");
        expect(voice,"подогрев водителя на три и открой окно пассажира на 10 процентов","seat:driver:3 window:passenger:10");

        allOrNone(voice,"убери подогрев руля и моего сиденья включи вентиляцию кресла",
                "wheel:off seat:driver:off ventilation:on");
        allOrNone(voice,"вентиляцию сиденья на минимум обдув в лицо на двойку",
                "ventilation:1 fan:2 direction:face");
        allOrNone(voice,"подними все стёкла включи климат на двадцать три градуса",
                "hvac:on climate:23 window:all:0");
        allOrNone(voice,"обогрев лобового выключи а руля и заднего стекла включи",
                "wheel:on windshield:off rear_glass:on");
        allOrNone(voice,"обдув лобового и обогрев заднего включи рециркуляцию отключи",
                "rear_glass:on defog:on recirc:off");
        allOrNone(voice,"вентиляция кресла водителя на один климат на двадцать один с половиной обдув салона на два",
                "ventilation:1 climate:21.5 fan:2");
        allOrNone(voice,"обдув в лицо температуру на градус пониже вентилятор на два деления сильнее",
                "delta:-1 fan_delta:2 direction:face");

        allOrNone(voice,"выключи нагрев руля и водительского кресла включи вентиляцию сиденья",
                "wheel:off seat:driver:off ventilation:on");
        allOrNone(voice,"вентиляцию кресла на двойку обдув в ноги на тройку",
                "ventilation:2 fan:3 direction:feet");
        allOrNone(voice,"закрой окна и включи климат на двадцать два градуса",
                "hvac:on climate:22 window:all:0");
        allOrNone(voice,"обогрев лобового включи а руля и заднего стекла отключи",
                "wheel:off windshield:on rear_glass:off");
        allOrNone(voice,"обдув лобового и нагрев заднего выключи рециркуляцию включи",
                "rear_glass:off defog:off recirc:on");
        allOrNone(voice,"обдув в ноги температуру на градус повыше вентилятор на два деления слабее",
                "delta:1 fan_delta:-2 direction:feet");

        expect(voice,"сделай вентилятор потише до двойки","fan:2");
        expect(voice,"выключи нагрев руля а сиденье обдувай на двойке","wheel:off ventilation:2");
        expect(voice,"мне вентиляцию кресла на всю включи кондей и вентилятор климата на четыре",
                "ac:on ventilation:3 fan:4");
        expect(voice,"включай климат давай двадцать три","hvac:on climate:23");
        expect(voice,"руль хватит греть на заднем стекле включи обогрев на лобовом выключи",
                "wheel:off windshield:off rear_glass:on");
        expect(voice,"дай обдув на лобовое и выключи рециркуляцию","defog:on recirc:off");
        expect(voice,"температуру снизь на один обдув прибавь на две скорости","delta:-1 fan_delta:2");
    }

    private static void cabinSwitches(VoiceNlu voice)throws Exception{
        for(String verb:new String[]{"включи","вруби","включай","врубай","выключи","отключи",
                "выруби","отруби","выключай","отключай","вырубай","отрубай"}){
            String command=verb.startsWith("вк") || verb.startsWith("вр")?"wheel:on":"wheel:off";
            expect(voice,verb+" руль",command);
            expect(voice,"руль "+verb+" пожалуйста",command);
        }
        for(String text:new String[]{"руль горячий","руль слишком горячий","мне жарко от подогрева руля",
                "хорошее охлаждение моего кресла","настроено охлаждение моего сиденья",
                "смотри охлаждение моего сиденья","охлаждение моего сиденья что-то слабое",
                "выключи климат на 22","отключи климат на двадцать два","выключи вентилятор на четыре",
                "выключи подогрев водительского сиденья на 2","выключи обогрев заднего сиденья на вторую ступень",
                "выключи подогрев сиденья на максимум","выключи обогрев руля и климат на 22",
                "выключи руль и вентиляцию на 1","выключи руль и водительское сиденье на 2",
                "выключи вентилятор и выстави климат на 23",
                "выключи мне подогрев на 2","выключи обогрев пассажира на 2","подогрев водительского сиденья на 2 выключи",
                "климат на 22 выключи",
                "выключи подогрев водителя и пассажира на 2","выключи обогрев водительского сиденья и пассажирского на 2",
                "включи обогрев рулей климат на двадцать два","включи обогрев рулей климатна двадцать два",
                "включи обогрев сиденьй справа","включи обогрев сидень слева",
                "у пассажира подогрев на двойке","подогрев кресла пассажира на тройке",
                "дай руль","сними руль","руль убери","включи усилитель руля","включи кнопки на руле",
                "направь обдув в бит","включи климато двадцать три","включи лобовое стекло","включи лобового стекла",
                "подогрев водительского кресла на 0","подогрев передних сидений на ноль",
                "включи подогрев задних сидений на три",
                "через минуту включи подогрев руля","через пять минут отключи обогрев лобового стекла",
                "сегодня вечером включи подогрев моего сиденья","включи охлаждение салона и подогрев сиденья"})
            expect(voice,text,"");
        expect(voice,"не включай руль","cancel");
        expect(voice,"включи обогрев сиденья слева","?Переднее или заднее?");
        expect(voice,"переднее","seat:driver:on");
        expect(voice,"выключи подогрев сиденье справа","?Переднее или заднее?");
        if(voice.choices().length!=2 || !voice.select(1).equals("seat:rear_right:off"))throw new AssertionError();
        expect(voice,"включи обогрев руля и климат на двадцать два","wheel:on hvac:on climate:22");
        expect(voice,"выключи обогрев руля и поставь климат на 22","wheel:off climate:22");
        expect(voice,"выключи климат и включи подогрев водительского сиденья на 2","hvac:off seat:driver:2");
        expect(voice,"выключи подогрев пассажирского сиденья а мне на двойку","seat:driver:2 seat:passenger:off");
        expect(voice,"выключи вентиляцию сиденья и включи подогрев водительского сиденья на 2","seat:driver:2 ventilation:off");
        expect(voice,"включи кондиционер и руль","wheel:on ac:on");
        expect(voice,"включи руль и кондиционер","wheel:on ac:on");
        expect(voice,"включи обогрев всех сидений справа","seat:passenger:on seat:rear_right:on");
        expect(voice,"включи обогрев руля и обоих правых сидений на 1","wheel:on seat:passenger:1 seat:rear_right:1");
        expect(voice,"включи обогрев сидений слева на максимум","seat:driver:on seat:rear_left:on");
        expect(voice,"включи обогрев сидений справа на три","");
        for(boolean right:new boolean[]{false,true}){
            String side=right?"справа":"слева";
            String front=right?"seat:passenger:":"seat:driver:";
            String rear=right?"seat:rear_right:":"seat:rear_left:";
            for(boolean wheel:new boolean[]{false,true}){
                String prefix=wheel?"руля и ":"";
                for(String level:new String[]{"on","off","1","2"}){
                    String verb=level.equals("off")?"выключи":"включи";
                    String command=verb+" обогрев "+prefix+"сидений "+side+(level.length()==1?" на "+level:"");
                    String result=front+level+" "+rear+level;
                    expect(voice,command,(wheel?level.equals("off")?"wheel:off ":"wheel:on ":"")+result);
                }
            }
        }
        expect(voice,"обогрев руля уже включи","?Включить обогрев руля?");
        expect(voice,"да","wheel:on");
        expect(voice,"подогрев руля уже включи","?Включить обогрев руля?");
        if(!voice.select(1).equals("cancel"))throw new AssertionError();
        String both="?Включить обогрев руля и какого кресла?";
        for(String text:new String[]{"подогрев руля и сидений включи","включи подогрев руля и сидений",
                "включи руль и сиденье","включи обогрев руля и кресла пожалуйста"}){
            expect(voice,text,both);
            expect(voice,"водительского","wheel:on seat:driver:on");
        }
        expect(voice,"отключи подогрев руля и подогрев сидений","?Выключить обогрев руля и какого кресла?");
        if(!voice.select(3).equals("wheel:off seat:rear_right:off"))throw new AssertionError();
        expect(voice,"включи руль и сиденье",both);
        expect(voice,"без руля",both);
        expect(voice,"отмена","cancel");
        expect(voice,"включи руль и сиденье",both);
        expect(voice,"да",both);
        expect(voice,"мое на двойку","wheel:on seat:driver:2");
        expect(voice,"направь обдув в ноги","direction:feet");
        expect(voice,"включи обдув лобового стекла","defog:on");
        expect(voice,"включи обогрев лобового стекла","windshield:on");
        expect(voice,"включи мне руль","wheel:on");
        expect(voice,"поставь климат на 27,5","climate:27.5");
        expect(voice,"поставь температуру на 30.5","climate:30.5");
        expect(voice,"верни климат на 20 градусов","climate:20");
        expect(voice,"на климате двадцать два включи климат в авто и переключись на карплей","auto:on climate:22 carplay");
        expect(voice,"включи подогрев сидений","?У какого кресла включить подогрев?");
        expect(voice,"обоих передних","seat:driver:on seat:passenger:on");
        expect(voice,"выключи обогрев стекол","?Выключить обогрев какого стекла?");
        expect(voice,"обоих","windshield:off rear_glass:off");
        expect(voice,"включи обогрев обоих стекол","windshield:on rear_glass:on");
        expect(voice,"включи охлаждение водительского кресла","ventilation:on");
        expect(voice,"отключи охлаждение сиденья","ventilation:off");
        expect(voice,"включи охлаждение пассажирского сиденья","!Вентиляция кресла есть только у водителя");
        expect(voice,"включи режим авто","?Включить автоматический режим климата?");
        expect(voice,"да","auto:on");
        expect(voice,"поставь климат в авто","auto:on");
        expect(voice,"включи все подогревы","wheel:on seat:driver:on seat:passenger:on seat:rear_left:on seat:rear_right:on");
        expect(voice,"включи подогрев задних сидений на максимум","seat:rear_left:2 seat:rear_right:2");
        expect(voice,"подогрев задних сидений на первую ступень","seat:rear_left:1 seat:rear_right:1");
        expect(voice,"включи подогрев передних сидений на третью ступень","seat:driver:3 seat:passenger:3");
        expect(voice,"включи обогрев кресла на втором ряду","?У какого заднего кресла включить подогрев?");
        expect(voice,"с правой стороны","seat:rear_right:on");
        expect(voice,"выключи нагрев руля и моего кресла вернись в кар плей","wheel:off seat:driver:off carplay");
        expect(voice,"включи подогрев руля и моего сиденья на двойку","wheel:on seat:driver:2");
        expect(voice,"включи подогрев руля и задних сидений","wheel:on seat:rear_left:on seat:rear_right:on");
        expect(voice,"включи кондиционер и вентиляцию водительского сиденья","ac:on ventilation:on");
        expect(voice,"выключи подогрев водительского сиденья и кондиционер","ac:off seat:driver:off");
        expect(voice,"выключи обогрев лобового стекла и кондиционер","windshield:off ac:off");
        expect(voice,"выключи обдув лобового стекла и кондиционер","defog:off ac:off");
        expect(voice,"выключи вентиляцию водительского сиденья и обдув лобового стекла","defog:off ventilation:off");
    }

    private static void driverProfiles(VoiceNlu voice)throws Exception{
        for(String text:new String[]{
                "вызови профиль кресла 2 5","вызови профиль кресла два пять",
                "вызови профиль кресла два с половиной","вызови профиль кресла и потом два",
                "включи второй профиль вождения","вызови профиль два в настройках Bluetooth",
                "открой профиль водителя номер два","открой настройки второго профиля",
                "включи второй профиль громкости","выбери второй профиль музыки",
                "выбери второй профиль руля","поставь второй профиль подвески",
                "примени настройку номер два","включи вторую позицию","для музыки выбери второй профиль",
                "верни второму профилю сиденья заводские параметры","в следующий раз включи второй профиль кресла",
                "вызови второй профиль кресла музыки","включи второй профиль громкости водительского кресла",
                "верни профиль два после остановки","напомни выбрать профиль два","я выбрал второй профиль",
                "покажи второй профиль кресла","вызови второй профиль кресла в настройках",
                "покажи третий профиль кресла и включи обогрев руля",
                "включи обогрев руля и покажи первый профиль кресла",
                "включи обогрев руля и выведи первый профиль кресла",
                "сейчас включен второй профиль сиденье и включи обогрев руля",
                "продемонстрируй первый профиль кресла",
                "включи обогрев руля и я включил второй профиль сиденье",
                "я выбрала третий профиль кресла и включи обогрев руля",
                "выведи первый профиль кресла","деактивируй первый профиль кресла",
                "включи второй профиль кондиционера и включи обогрев руля",
                "покажи третий профил кресла и включи обогрев руля",
                "включи обогрев руля и покажи первый профил кресла",
                "сохрани первый профил сиденья","вызови третий профил музыки"})
            expect(voice,text,"");
        expect(voice,"включи первый профил сиденья","recall:1");
        expect(voice,"вызови третий профил кресла","recall:3");
        expect(voice,"покажи запас хода и вызови второй профиль кресла","recall:2 status:range");
        expect(voice,"вызови второй профиль и покажи запас хода","recall:2 status:range");
        expect(voice,"вызови третий профиль","recall:3");
        expect(voice,"верни первый профиль сиденья и мне подогрев на двойку","seat:driver:2 recall:1");
        expect(voice,"выбери профиль сиденья номер два температуру сделай двадцать три","climate:23 recall:2");
        expect(voice,"загрузи профиль кресла номер один открой карплей и поставь двадцать три градуса",
                "climate:23 recall:1 carplay");
        expect(voice,"переключи кресло на второй профиль покажи круговой обзор","recall:2 camera");
        expect(voice,"вызови профиль кресла два и включи вторую скорость вентилятора","fan:2 recall:2");
        String request="вызови профиль кресла",question="?Какой профиль кресла нужен?";
        for(String reply:new String[]{"что два","что у меня в два","у меня два","второй для пассажира",
                "два пять","первый или второй","второй?","второй и включи обогрев руля"}){
            expect(voice,request,question);
            expect(voice,reply,question);
            expect(voice,"отмена","cancel");
        }
        for(String reply:new String[]{"второй профиль кресла","второй из памяти","нужен второй","номер два"}){
            expect(voice,request,question);
            expect(voice,reply,"recall:2");
        }
        expect(voice,"из памяти верни положение сиденья",question);
        expect(voice,"первое","recall:1");
        expect(voice,"загрузи один из профилей кресла",question);
        expect(voice,"запиши второй","");
        expect(voice,"второй","");
        for(int i=0;i<3;i++){
            expect(voice,request,question);
            if(!voice.select(i).equals("recall:"+(i+1)) || !voice.select(i).equals("cancel"))
                throw new AssertionError("Profile choice must be consumed once");
        }
    }

    private static void cabinRequests(VoiceNlu voice)throws Exception{
        driverProfiles(voice);
        cabinSwitches(voice);
        for(String text:new String[]{
                "поставь климат на 21,2","поставь температуру на 21.7","климат 32,5",
                "включи климат на 22,25","поставь климат на 24.0.5","измени на 0,7 градуса температуру в салоне",
                "поставь обогрев кресла на 0","включи подогрев кресла на ноль",
                "включи подогрев кресла на 0,0","включи обогрев заднего сиденья на 0",
                "на ноль поставь подогрев сиденья","на 0 выставь подогрев моего кресла",
                "подогрев задних сидений уже на второй ступени","у пассажира подогрев уже на втором уровне",
                "подогрев водительского кресла на втором уровне","у пассажира подогрев на втором уровне",
                "проверь подогрев руля","посмотри подогрев руля","проверь обогрев сиденья",
                "проверь обогрев руля и скажи запас хода","узнай подогрев руля","подай мне руль",
                "вызови второй профиль пассажирского сиденья","выбери второй профиль заднего сиденья",
                "выбери второй профиль кресла за водителем",
                "вызови профиль кресла пассажира","какой сейчас профиль сиденья",
                "выбран профиль кресла два","активен второй профиль сиденья","проверь профиль кресла номер два"})
            expect(voice,text,"");
        expect(voice,"поставь температуру на 21,0","climate:21");
        expect(voice,"включи климат на 21.00","hvac:on climate:21");
        expect(voice,"поставь климат на 24,50","climate:24.5");
        expect(voice,"измени на 0,5 градуса температуру в салоне","?Теплее или прохладнее?");
        expect(voice,"поднять","delta:0.5");
        expect(voice,"включи подогрев пассажирского сиденья на второй ступени","seat:passenger:2");
        expect(voice,"проверь запас хода и включи подогрев руля","wheel:on status:range");
        expect(voice,"проверь запас хода включи подогрев руля","wheel:on status:range");
        expect(voice,"посмотри температуру двигателя","status:engine");
        expect(voice,"вызови третий профиль кресла водителя","recall:3");
        expect(voice,"вызови профиль кресла 2 и включи подогрев пассажирского сиденья","seat:passenger:on recall:2");
        expect(voice,"вызови профиль кресла 2 и открой окно пассажира","recall:2 window:passenger:100");
        expect(voice,"какой запас хода и вызови профиль кресла два","recall:2 status:range");
        expect(voice,"включи подогрев водительского сиденья и закрой окно пассажира на 0","seat:driver:on window:passenger:0");
        for(String text:new String[]{
                "в пробке без кондиционера тяжело","вчера окно у пассажира заело на половине",
                "я уже посмотрел температуру двигателя на приборке","сколько градусов выставлено на климате",
                "сделай первый профиль кресла из текущего положения","у меня подогрев на минимуме",
                "включи подогрев моего кресла и ещё подогрев","выключи подогрев передних кресел и обогрев",
                "подогрев кресла рядом со мной на тройку и сразу же включи",
                "вруби подогрев сиденья спереди справа и сразу же включи",
                "побрызгай на лобовое стекло","приподними руль","опасно ли открыть окно водителя",
                "открой окно водителя на две трети","открой мое окно на одну треть",
                "включи подачу наружного воздуха и выключи подачу наружного воздуха",
                "нельзя открыть все окна","категорически запрещено закрыть все окна",
                "нельзя включить обогрев руля","разве можно открыть окно водителя","опасно открыть заднее левое окно",
                "выключи карплей","включи рециркуляцию и выключи карплей",
                "открой левые окна на процент","открой правые окна на 0 процентов",
                "открой левые окна 20","открой левые окна до 30",
                "включи наружный воздух и музыку","выключи наружный воздух и фары",
                "включи климат на 23 градуса и установи двадцать градусов","включи климат на 23 и поставь 20",
                "включи климат на 24 и температуру на 21","включи климат на 23 и на 21"})
            expect(voice,text,"");
        allOrNone(voice,"у пассажира и за ним открой окно","window:passenger:100 window:rear_right:100");
        allOrNone(voice,"у пассажира и за ним включи подогрев кресла","seat:passenger:on seat:rear_right:on");
        expect(voice,"открой левые окна на четверть","window:driver:25 window:rear_left:25");
        expect(voice,"открой наполовину оба окна справа","window:passenger:50 window:rear_right:50");
        expect(voice,"закрой правые окна","window:passenger:0 window:rear_right:0");
        expect(voice,"открой одно окно справа","?Переднее или заднее?");
        expect(voice,"заднее","window:rear_right:100");
        expect(voice,"открой левые окна на две четверти","window:driver:50 window:rear_left:50");
        expect(voice,"открой окно на четверть","?Какое окно открыть?");
        expect(voice,"переднее левое и заднее правое","window:driver:25 window:rear_right:25");
        expect(voice,"открой окно на 37 процентов","?Какое окно открыть?");
        expect(voice,"заднее левое и переднее правое","window:passenger:37 window:rear_left:37");
        expect(voice,"открой заднее окно на четверть","?Левое или правое?");
        expect(voice,"переднее левое и заднее правое","?Левое или правое?");
        expect(voice,"левое","window:rear_left:25");
        expect(voice,"открой окно слева на четверть","?Переднее или заднее?");
        expect(voice,"заднее правое и переднее левое","?Переднее или заднее?");
        expect(voice,"оба","window:driver:25 window:rear_left:25");
        expect(voice,"выключи пожалуйста рециркуляцию и кондей","ac:off recirc:off");
        expect(voice,"выключи рециркуляцию и давай обдуем лобовое","defog:on recirc:off");
        expect(voice,"включи кар плей закрой все четыре окна","window:all:0 carplay");
        expect(voice,"включи климат на 23,5","hvac:on climate:23.5");
        expect(voice,"включи климат на двадцать три с половиной","hvac:on climate:23.5");
        expect(voice,"включи климат на 23 и вентилятор на два","hvac:on climate:23 fan:2");
        expect(voice,"включи климат на 22 и подогрев водительского сиденья на первую ступень",
                "hvac:on seat:driver:1 climate:22");
        expect(voice,"открой водительское окно на три четверти","window:driver:75");
        expect(voice,"у пассажира спереди и за ним подогрев сидений отключи","seat:passenger:off seat:rear_right:off");
        expect(voice,"отрубай и рециркуляцию и кондей","ac:off recirc:off");
        expect(voice,"выключи рециркуляцию и включи кондиционер","ac:on recirc:off");
        expect(voice,"запускай климат на двадцать три градуса и включи режим авто","hvac:on auto:on climate:23");
        expect(voice,"включи климат на 23 градуса","hvac:on climate:23");
        expect(voice,"включи подачу наружного воздуха и подними спойлер","recirc:off spoiler:up");
        expect(voice,"подними спойлер и включи подачу наружного воздуха","recirc:off spoiler:up");
        expect(voice,"выключи забор воздуха с улицы и включи кондиционер","ac:on recirc:on");
        expect(voice,"включи кондиционер и выключи забор воздуха с улицы","ac:on recirc:on");
        for(String verb:new String[]{"включи","выключи"}){
            boolean on=verb.equals("включи");
            String mode=on?"on":"off",air=on?" recirc:off":" recirc:on";
            for(String target:new String[]{"кондиционер","обогрев руля"}){
                String packet=(target.equals("кондиционер")?"ac:":"wheel:")+mode+air;
                expect(voice,verb+" подачу наружного воздуха и "+target,packet);
                expect(voice,verb+" "+target+" и подачу наружного воздуха",packet);
                expect(voice,target+" и подачу наружного воздуха "+verb,packet);
                expect(voice,"подачу наружного воздуха и "+target+" "+verb,packet);
                expect(voice,"пожалуйста "+verb+" наружный воздух и "+target,packet);
                expect(voice,target+" и наружный воздух "+verb+" пожалуйста",packet);
                expect(voice,verb+" наружный воздух и ещё "+target,packet);
            }
        }
        expect(voice,"включай приток с улицы и кондей сделай на градус похолоднее","ac:on recirc:off delta:-1");
        expect(voice,"включи наружный воздух и климат","hvac:on recirc:off");
        expect(voice,"включи наружный воздух и вентиляцию водительского кресла","recirc:off ventilation:on");
        expect(voice,"включи наружный воздух и обдув лобового","defog:on recirc:off");
        expect(voice,"включи наружный воздух и кондиционер и обогрев руля","wheel:on ac:on recirc:off");
        expect(voice,"включи наружный воздух и подогрев руля и кресла водителя",
                "wheel:on recirc:off seat:driver:on");
        expect(voice,"включи обогрев стекла","?Включить обогрев какого стекла?");
        expect(voice,"заднего","rear_glass:on");
    }

    private static void smoke(VoiceNlu voice) throws Exception {
        cabinRequests(voice);
        expect(voice,"включи обогрев руля и водительского сиденья","wheel:on seat:driver:on");
        expect(voice,"выключи обогрев руля","wheel:off");
        expect(voice,"отмена","cancel");
        expect(voice,"открой окно","?Какое окно открыть?");
        expect(voice,"у водителя","window:driver:100");
        expect(voice,"открой заднее окно","?Левое или правое?");
        expect(voice,"справа","window:rear_right:100");
        expect(voice,"открой окно на четверть","?Какое окно открыть?");
        expect(voice,"все","window:all:25");
        expect(voice,"включи обогрев стекла","?Включить обогрев какого стекла?");
        expect(voice,"лобовое","windshield:on");
        expect(voice,"включи обогрев сиденья","?У какого кресла включить подогрев?");
        expect(voice,"оба задних","seat:rear_left:on seat:rear_right:on");
        expect(voice,"включи камеры","camera");
        expect(voice,"включи кар плей","carplay");
        expect(voice,"открой окно","?Какое окно открыть?");
        expect(voice,"отмена","cancel");
        expect(voice,"у водителя","");
        expect(voice,"открой окно","?Какое окно открыть?");
        voice.reset();
        expect(voice,"у водителя","");
        expect(voice,"сохрани профиль два","");
        expect(voice,"включи обогрев руля и","");
        expect(voice,"открой окно и закрой шторку","shade:close");
        expect(voice,"что ты сказал","");
        expect(voice,"Как включить обогрев руля?","");
        expect(voice,"открой багажник и включи обогрев руля","wheel:on");
        expect(voice,"включи обогрев руля и закрой багажник","wheel:on");
        expect(voice,"включи обогрев руля и открой багажник и включи кондиционер","wheel:on ac:on");
        expect(voice,"Открой багажник, включи обогрев руля","wheel:on");
        expect(voice,"закрой багажник и открой окно","?Какое окно открыть?");
        expect(voice,"отмена","cancel");
        expect(voice,"включи обогрев руля и закрой багажник и выключи обогрев руля","");
        expect(voice,"не открывай багажник и включи обогрев руля","cancel");
        expect(voice,"открой багажник и закрой багажник","cancel");
        expect(voice,"открой багажник и закрой все окна","window:all:0");
        expect(voice,"открой багажник на ходу","");
        expect(voice,"отпрой багажник","?Открыть багажник?");
        expect(voice,"да","trunk:open");
        expect(voice,"потеплее","delta:1");
        expect(voice,"сделай на шесть градусов менее жарко","delta:-6");
        expect(voice,"температура двигателя","status:engine");
        expect(voice,"какой запас хода","status:range");
        expect(voice,"включи обогрев руля и скажи запас хода","wheel:on status:range");
        expect(voice,"открой мое окно на тридцать семь процентов","window:driver:37");
        for(String text:new String[]{"открой спойлер","подними спойлер","спойлер вверх","выпусти антикрыло",
                "подними спойлер вверх","выдвинь спойлер до конца"})
            expect(voice,text,"spoiler:up");
        for(String text:new String[]{"закрой спойлер","выключи спойлер","спойлер вниз","убери антикрыло","опусти спойлер вниз"})
            expect(voice,text,"spoiler:down");
        for(String text:new String[]{"спойлер","покажи спойлер","спойлер поднялся","как работает спойлер",
                "спойлер и открой окно","подними и опусти спойлер","включи обогрев руля и спойлер",
                "убрать спойлер?","поднять спойлер?","опусти спойлер вверх","закрой шторы"})
            expect(voice,text,"");
        expect(voice,"не поднимай спойлер","cancel");
        expect(voice,"открой спойлер нет отмени","cancel");
        expect(voice,"опусти спойлер и открой все окна","window:all:100 spoiler:down");
        expect(voice,"подними спойлер и закрой шторку","shade:close spoiler:up");
        expect(voice,"открой спойлер и закрой все окна","window:all:0 spoiler:up");
        expect(voice,"подними спойлер и открой все окна","window:all:100 spoiler:up");
        expect(voice,"опусти спойлер и закрой все окна","window:all:0 spoiler:down");
        expect(voice,"закрой штору","shade:close");
        expect(voice,"открой шторку","shade:open");
        expect(voice,"открой окно на 25%","?Какое окно открыть?");
        expect(voice,"что ты сказал","?Какое окно открыть?");
        expect(voice,"у пассажира","window:passenger:25");
        expect(voice,"открой окно","?Какое окно открыть?");
        expect(voice,"","?Какое окно открыть?");
        expect(voice,"","");
        expect(voice,"у водителя","");
        expect(voice,"открой мое окно на четверть","window:driver:25");
        expect(voice,"включи обогрев водителя и пассажира","seat:driver:on seat:passenger:on");
        expect(voice,"включи обогрев руля отбой","cancel");
        expect(voice,"открой окно но я передумал","cancel");
        expect(voice,"включи обогрев руля и сохрани профиль один","wheel:on");
        expect(voice,"добавь настройки кресла в память","");
        expect(voice,"запиши новый профиль","");
        expect(voice,"включи климат в режиме","");
        expect(voice,"подними стекло до уровня","");
        expect(voice,"включи вентиляцию водительского сиденья","ventilation:on");
        comfort(voice);
        expect(voice,"включи подогрев сиденья","?У какого кресла включить подогрев?");
        expect(voice,"пассажирская задняя левая задняя правая","seat:passenger:on seat:rear_left:on seat:rear_right:on");
        expect(voice,"включи подогрев сиденья","?У какого кресла включить подогрев?");
        expect(voice,"задняя левая задняя правая","seat:rear_left:on seat:rear_right:on");
        expect(voice,"включи подогрев сиденья","?У какого кресла включить подогрев?");
        expect(voice,"водительское на двойку","seat:driver:2");
        expect(voice,"открой окно","?Какое окно открыть?");
        expect(voice,"закрой водительское","?Какое окно открыть?");
        expect(voice,"отмена","cancel");
        compounds(voice);
        System.out.println("VoiceNlu smoke passed");
    }

    private static void comfort(VoiceNlu voice)throws Exception{
        String unavailable="!Вентиляция кресла есть только у водителя";
        expect(voice,"верни подачу наружного воздуха","recirc:off");
        expect(voice,"включи забор наружного воздуха","recirc:off");
        expect(voice,"выключи забор воздуха с улицы","recirc:on");
        expect(voice,"пассажир рядом всю дорогу с подогревом ехал","");
        expect(voice,"включи обдув для двоих","");
        expect(voice,"включи обдув нам обоим","");
        expect(voice,"выключи вентиляцию кресла жены",unavailable);
        expect(voice,"включи вентиляцию сиденья на третью ступень","ventilation:3");
        expect(voice,"руль подогрей и включи мне слабый подогрев кресла","wheel:on seat:driver:1");
        expect(voice,"хватит греть руль передним креслам оставь минимальный подогрев","wheel:off seat:driver:1 seat:passenger:1");
        for(String[] levels:new String[][]{{"минимальный","средний","максимальный"},{"первый","второй","третий"}})
            for(int i=0;i<levels.length;i++)for(int j=0;j<levels.length;j++)
                expect(voice,"обогрев сидений мне "+levels[i]+" а пассажиру "+levels[j],
                        "seat:driver:"+(i+1)+" seat:passenger:"+(j+1));
        for(String text:new String[]{"включи вентиляцию кресла пассажира","запусти вентиляцию сидушки справа",
                "выключи вентиляцию сиденья за мной?","включи вентиляцию обоих передних сидений",
                "охлади кресло за мной","включи вентиляцию сиденья водителя и пассажира",
                "обдувай сидушки соседки","включи обдув сидушки пассажирки",
                "включи вентиляцию пассажирского сиденья"})
            expect(voice,text,unavailable);
        expect(voice,"включи вентиляцию моего кресла а пассажиру подогрев","seat:passenger:on ventilation:on");
        expect(voice,"выключи нагрев обоих передних сидений мне вентиляцию кресла на два","seat:driver:off seat:passenger:off ventilation:2");
        expect(voice,"пассажиру нагрев отключи мне вентиляцию сиденья на один и скинь два градуса","seat:passenger:off ventilation:1 delta:-2");
        expect(voice,"включи вентиляцию кресла водителя открой окно пассажира","ventilation:on window:passenger:100");
        expect(voice,"включи вентиляцию","?Включить вентиляцию кресла водителя?");
        expect(voice,"да пассажиру",unavailable);
        expect(voice,"подогрей моё сиденье слегка","seat:driver:1");
        expect(voice,"включи вентиляцию кресла водителя на слабую","ventilation:1");
        expect(voice,"мне чуть-чуть жарко включи вентиляцию сиденья","ventilation:on");
        expect(voice,"мне чуть прохладно включи обогрев сиденья","seat:driver:on");
        expect(voice,"я чуть замерз включи подогрев водительского сиденья","seat:driver:on");
        expect(voice,"уменьши подогрев водительского сиденья","");
        expect(voice,"убавь мой подогрев сиденья до двойки","seat:driver:2");
        expect(voice,"прибавь вентиляцию кресла водителя","");
        expect(voice,"включи подогрев кресла пассажира послабее","?Поставить подогрев кресла пассажира на 1?");
        expect(voice,"да","seat:passenger:1");
        expect(voice,"включи вентиляцию на вторую ступень","?Включить вентиляцию кресла водителя на 2?");
        if(!voice.select(0).equals("ventilation:2") || !voice.select(0).equals("cancel"))throw new AssertionError();
        for(String cancel:new String[]{"нет","забудь","давай без изменений","оставь как есть","отставить","отложи"}){
            expect(voice,"включи вентиляцию","?Включить вентиляцию кресла водителя?");
            expect(voice,cancel,"cancel");
        }
        for(String text:new String[]{"вентиляция кресла на максимуме шумновата","у меня вентиляция кресла на двойке",
                "включи вентиляцию на","включи вентиляцию в салоне","ты сказал включи вентиляцию"})
            expect(voice,text,"");
        expect(voice,"открой заднее окно","?Левое или правое?");
        if(voice.choices().length!=2 || !voice.select(1).equals("window:rear_right:100"))throw new AssertionError();
        expect(voice,"открой окно на четверть","?Какое окно открыть?");
        expect(voice,"что","?Какое окно открыть?");
        if(voice.choices().length!=4 || !voice.select(2).equals("window:rear_left:25"))throw new AssertionError();
        expect(voice,"включи подогрев сиденья на вторую ступень","?У какого кресла включить подогрев?");
        if(!voice.select(1).equals("seat:passenger:2"))throw new AssertionError();
        expect(voice,"включи обогрев стекла","?Включить обогрев какого стекла?");
        if(!voice.select(2).equals("windshield:on rear_glass:on"))throw new AssertionError();
        expect(voice,"включи вентиляцию","?Включить вентиляцию кресла водителя?");
        if(!voice.select(1).equals("cancel"))throw new AssertionError();
        expect(voice,"включи вентиляцию на двойку","?Включить вентиляцию кресла водителя на 2?");
        expect(voice,"да включи","ventilation:2");
    }

    // Existing frozen QA, never fed into model export. For timeout cases this
    // exercises the reset contract, not the microphone scheduler.
    private static void replay(VoiceNlu voice,File qa,String group)throws Exception {
        int n=0,ok=0,wrong=0,questions=0;
        try(BufferedReader reader=Files.newBufferedReader(new File(qa,group+".tsv").toPath())){
            String line=reader.readLine();
            if(line==null || !line.startsWith("id\tgroup\tbasket\ttext"))throw new IOException("Unexpected QA file");
            while((line=reader.readLine())!=null){
                String[] row=line.split("\t",-1);
                voice.reset();
                String first=voice.accept(row[3]), result=first;
                boolean ask=first.startsWith("?");
                if(ask)questions++;
                if(ask && group.equals("dialog")){
                    if(row[2].equals("timeout")){
                        voice.reset();result="";
                    }else result=voice.accept(row[6]);
                }
                boolean call=!result.isEmpty() && !result.equals("cancel") && !result.startsWith("?") && !result.startsWith("!");
                if(!call)result="-";
                boolean match=new HashSet<>(Arrays.asList(result.split(" "))).equals(new HashSet<>(Arrays.asList(row[7].split(" "))));
                if(group.equals("dialog") && !ask)match=false;
                if(match)ok++;
                else if(call)wrong++;
                if(!match || group.equals("negative") && ask)System.out.println(row[0]+"\t"+row[7]+"\t"+first+"\t"+result);
                n++;
            }
        }
        System.out.println(group+" "+ok+"/"+n+" wrong_calls="+wrong+" questions="+questions);
    }

    public static void main(String[] args) throws Exception {
        try(VoiceNlu voice=new VoiceNlu(new File(args[0]))){
            if(args.length==1)smoke(voice);
            else for(String group:new String[]{"direct","dialog","negative"})replay(voice,new File(args[1]),group);
        }
    }
}
