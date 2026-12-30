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

    private static void smoke(VoiceNlu voice) throws Exception {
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
        expect(voice,"открой окно и закрой шторку","");
        expect(voice,"что ты сказал","");
        expect(voice,"Как включить обогрев руля?","");
        expect(voice,"открой багажник на ходу","");
        expect(voice,"отпрой багажник","?Открыть багажник?");
        expect(voice,"да","trunk:open");
        expect(voice,"потеплее","delta:1");
        expect(voice,"сделай на шесть градусов менее жарко","delta:-6");
        expect(voice,"температура двигателя","status:engine");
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
        expect(voice,"включи обогрев руля и сохрани профиль один","");
        expect(voice,"добавь настройки кресла в память","");
        expect(voice,"запиши новый профиль","");
        expect(voice,"включи климат в режиме","");
        expect(voice,"подними стекло до уровня","");
        expect(voice,"включи вентиляцию водительского сиденья","ventilation:on");
        expect(voice,"включи вентиляцию пассажирского сиденья","");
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
                boolean call=!result.isEmpty() && !result.equals("cancel") && !result.startsWith("?");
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
