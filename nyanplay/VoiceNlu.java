package dev.univ.nyanplay;

import ai.onnxruntime.OrtException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static dev.univ.nyanplay.VoiceNluQuestion.*;
import static dev.univ.nyanplay.VoiceNluWords.one;

// A single microphone session owns the pending slot. A new key press, timeout or
// audio failure must reset it before the microphone is reused by a different turn.
final class VoiceNlu implements AutoCloseable {
    private final VoiceNluData d;
    private final VoiceNluModel model;
    private VoiceNluQuestion pending;
    private boolean repeated,closed;

    VoiceNlu(File dir) throws IOException,OrtException {
        d=new VoiceNluData(dir);
        model=new VoiceNluModel(dir,d);
    }

    void reset(){pending=null;repeated=false;}

    @Override public void close(){
        if(closed)return;
        closed=true;
        reset();
        try{model.close();}
        catch(OrtException failure){throw new IllegalStateException("Closing voice decoder",failure);}
    }

    String accept(String text) throws OrtException {
        if(closed)throw new IllegalStateException("Voice decoder closed");
        VoiceNluQuestion previous=pending;
        boolean retry=previous!=null && !repeated;
        reset();
        VoiceNluWords words=new VoiceNluWords(d,text==null?"":text);
        if(words.quoted || words.writeRequest())return "";
        if(words.cancel() || words.has("не") && !(words.text.endsWith(" не видно") && words.list.indexOf("не")==words.words.length-2))return "cancel";
        if(previous!=null){
            List<String> codes=null;
            if(!words.text.isEmpty() && !words.unfinished()){
                VoiceNluModel.Prediction p=model.infer(words.words);
                if(p!=null){
                    if(p.cancelled() || p.answer.key.equals("cancel"))return "cancel";
                    codes=previous.resolve(words,d,p.answer(previous.kind));
                }
            }
            if(codes!=null && valid(codes))return String.join(" ",codes);
            if(!retry)return "";
            repeated=true;
            pending=previous;
            return "?"+previous.prompt();
        }
        if(words.text.isEmpty() || words.conversation() || words.unfinished() || words.fragment())return "";
        return request(words);
    }

    private String request(VoiceNluWords w) throws OrtException {
        String display=w.display(),trend=w.trend();
        String normalized=w.text;
        if(!display.isEmpty())normalized=display.equals("camera")?"включи круговой обзор":"включи кар плей";
        else if(!trend.isEmpty())normalized="сделай на один градус "+(trend.equals("warmer")?"теплее":"прохладнее");
        VoiceNluModel.Prediction p=model.infer(normalized.split(" "));
        if(p==null)return "";
        if(p.cancelled())return "cancel";
        if(p.intent.key.equals("write") && p.intent.probability>=d.cut("act_threshold") || w.has("или"))return "";
        if(w.question && !w.term("start") && !w.term("stop") && !w.term("open") && !w.term("close") &&
                !w.has("можно можешь") && !p.actions.contains("status:engine") && !p.actions.contains("status:range"))return "";

        String boot=trunkSuggestion(w);
        if(boot!=null)return w.question?"":ask("confirm",boot,ALL);
        if(w.has("багажник") && (w.question || w.has("открою закрою открыл закрыл едет ходу")))return "";
        if(w.has("вентиляцию") && !w.tag("seat seats driver passenger front rear") &&
                !w.has("и затем а") && w.term("request")){
            List<String> core=new ArrayList<>();
            for(String word:w.words)if(!d.in("polite",word))core.add(word);
            if(core.size()==2 && one(d.get("tag",core.get(0)),"on off"))
                return ask("confirm","ventilation:"+d.get("tag",core.get(0)),ALL);
        }
        String scoped=scopedWindow(w,p);
        if(scoped!=null)return scoped;
        if(p.window.probability<d.cut("direct") || p.window.key.equals("reject"))return "";
        String kind="",value="";
        List<String> codes=p.actions;
        boolean portion=!p.window.key.equals("previous");
        if(portion){
            if(p.percent.probability<d.cut("operation") || codes.size()>1 ||
                    one(p.intent.key,"mention unsupported recall") && p.intent.probability>=d.cut("act_threshold") ||
                    p.direct() && !codes.get(0).startsWith("window:"))return "";
            value=p.percent.key;
            if(p.window.key.equals("ask"))kind="window";
            else codes=Collections.singletonList("window:"+p.window.key+":"+value);
        }else if(p.asks()){
            kind=p.route.key;
            value=p.value.key;
        }else if(!p.direct()){
            if(!display.isEmpty() && p.actions.equals(Collections.singletonList(display)) && w.term("start")
                    && p.route.key.equals("direct") && p.intent.key.equals("execute")
                    && p.route.probability>=.5 && p.intent.probability>=.5)return ask("confirm",display,ALL);
            return "";
        }

        int scope=kind.equals("front")?FRONT:kind.equals("rear")?REAR:ALL;
        boolean window=kind.equals("window") || codes.size()==1 && codes.get(0).startsWith("window:");
        if(window && w.term("window") && !w.has("и потом затем")){
            int axis=0;
            for(String word:w.words){
                int region=region(d.get("axis",word));
                if(region!=0)axis|=region;
            }
            if(Integer.bitCount(axis)==2 && !w.tag("driver passenger")){
                if(kind.isEmpty())value=codes.get(0).split(":")[2];
                if(w.term("plural") && !w.has("одно")){
                    kind="";
                    codes=packet(true,axis,value,d);
                }else{scope=axis;kind="window";}
            }
        }
        if(!kind.isEmpty()){
            if(w.has("и затем потом плюс") || !compatibleQuestion(w,kind,value))return "";
            String direction=one(kind,"seat front rear")?"seat":kind;
            if(!model.consistent(w,Collections.singletonList(direction+":"+value)))return "";
            if(kind.equals("seat") && !w.term("fan") && !w.term("climate") && w.has("мне") && !w.tag("rear front passenger left right") &&
                    !w.has("одно один одного какое")){
                List<String> driver=packet(false,region("driver"),value,d);
                if(driver!=null && valid(driver))return String.join(" ",driver);
            }
            return ask(kind,value,scope);
        }
        if(codes==null || !valid(codes) || !p.complete(w,codes) || !covers(w,codes))return "";
        if(!display.isEmpty() && !codes.equals(Collections.singletonList(display)))return "";
        if(!model.consistent(w,codes))return "";
        return String.join(" ",codes);
    }

    // A row or side in the singular never authorises choosing one window.
    // Narrow the question even when the network picked an arbitrary point
    // inside that row. Require the complete, scoped window vocabulary.
    private String scopedWindow(VoiceNluWords w,VoiceNluModel.Prediction p) throws OrtException {
        if(!w.term("window") || w.term("plural") && !w.has("одно") || w.term("open")==w.term("close") ||
                w.tag("driver passenger") || w.has("и а потом затем или") || p.intent.key.equals("write"))return null;
        int area=0;
        for(String word:w.words){
            int axis=region(d.get("axis",word));
            if(axis!=0)area|=axis;
            else if(!d.in("window",word) && !d.in("polite",word) && !d.in("open",word) && !d.in("close",word) &&
                    !one(word,"можно можешь одно только на до самого конца целиком упора полностью половину наполовину четверть середины процентов процент процента %") &&
                    d.get("amount",word).isEmpty() && !Character.isDigit(word.charAt(0)))return null;
        }
        if(Integer.bitCount(area)!=2)return null;
        String value=w.term("open")?"100":"0";
        List<String> amounts=percentages(w);
        if(!amounts.isEmpty()){
            if(w.term("close") || amounts.size()!=1)return "";
            value=amounts.get(0);
        }
        if(!compatibleQuestion(w,"window",value) || !model.consistent(w,Collections.singletonList("window:"+value)))return "";
        return ask("window",value,area);
    }

    private List<String> percentages(VoiceNluWords w){
        List<String> values=new ArrayList<>();
        for(int i=0;i<w.words.length;i++){
            String word=w.words[i], next=i+1<w.words.length?w.words[i+1]:"";
            if(one(word,"четверть четвертинку"))values.add("25");
            else if(one(word,"половину наполовину середины половины"))values.add("50");
            else if(word.equals("три") && next.startsWith("четверт")){values.add("75");i++;}
            else if(word.endsWith("%") && word.length()>1)values.add(word.substring(0,word.length()-1));
            else{
                String pair=d.get("amount",word+" "+next);
                boolean mixed=!pair.isEmpty() && !pair.equals("0.25");
                boolean afterOn=i>0 && w.words[i-1].equals("на");
                String n=mixed?pair:d.get("amount",word);
                if(n.isEmpty() && !Character.isDigit(word.charAt(0)))continue;
                if(mixed){i++;next=i+1<w.words.length?w.words[i+1]:"";}
                if(!next.startsWith("процент") && !next.equals("%") &&
                        !(afterOn && (w.has("процентов") || w.term("window") && !w.term("climate") &&
                                !w.term("fan") && !w.tag("heat warm") && !next.equals("четверть"))))continue;
                values.add(n.isEmpty()?word:n);
            }
        }
        return values;
    }

    private boolean compatibleQuestion(VoiceNluWords w,String kind,String value){
        for(String word:w.words){
            String object=d.get("object",word);
            if(!object.isEmpty() && !object.equals(kind))return false;
        }
        switch(kind){
            case "window":
                List<String> numbers=percentages(w);
                if(!numbers.isEmpty() && !numbers.equals(Collections.singletonList(value)))return false;
                return w.term("window") && !w.has("фары фар фарами фарах") &&
                    d.allowed("window:driver:"+value) && !w.tag("heat warm");
            case "profile":return value.equals("-") && w.starts("профил","памят","положени","позици","настройк") &&
                    !w.has("четвертый четвертого четыре 4");
            case "temp":return d.allowed("delta:"+value) && !value.startsWith("-") && w.term("climate");
            case "glass":return one(value,"on off") && w.starts("стекл");
            case "rear":case "front":case "seat":
                return (one(value,"on off max 1 2") || kind.equals("front") && value.equals("3")) &&
                        w.tag("seat seats") && w.tag("heat warm");
            default:return false;
        }
    }

    private String ask(String kind,String value,int scope){
        pending=new VoiceNluQuestion(kind,value,scope);
        return "?"+pending.prompt();
    }

    private static boolean typo(String word,String expected){
        if(word.length()>expected.length())return typo(expected,word);
        if(expected.length()-word.length()>1 || expected.equals(word))return false;
        int i=0;
        while(i<word.length() && word.charAt(i)==expected.charAt(i))i++;
        if(word.length()<expected.length())return word.substring(i).equals(expected.substring(i+1));
        return word.substring(i+1).equals(expected.substring(i+1)) || i+1<word.length() &&
                word.charAt(i)==expected.charAt(i+1) && word.charAt(i+1)==expected.charAt(i) &&
                word.substring(i+2).equals(expected.substring(i+2));
    }

    private String trunkSuggestion(VoiceNluWords w){
        if(w.has("открою закрою открыл закрыл"))return null;
        List<String> parts=new ArrayList<>();
        for(String word:w.words)if(!d.in("polite",word))parts.add(word);
        if(parts.size()!=2)return null;
        for(int i=0;i<2;i++){
            String verb=parts.get(i),noun=parts.get(1-i);
            if(noun.equals("багажник")){
                boolean open=typo(verb,"открой"),close=typo(verb,"закрой");
                if(open!=close)return open?"trunk:open":"trunk:close";
            } else if(typo(noun,"багажник") && one(verb,"открой закрой"))
                return verb.equals("открой")?"trunk:open":"trunk:close";
        }
        return null;
    }

    // Same-target conflicts, overlapping window groups and mutually exclusive
    // display/HVAC operations are rejected before exposing even one tool call.
    private boolean valid(List<String> codes){
        if(codes.isEmpty())return false;
        Set<String> seen=new HashSet<>();
        int windows=0;
        for(String code:codes){
            if(!d.allowed(code))return false;
            int last=code.lastIndexOf(':');
            String key=last<0?code:code.substring(0,last);
            if(key.startsWith("window:")){
                int zone=region(key.substring(7));
                if(zone==0 || (windows&zone)!=0)return false;
                windows|=zone;
            }
            if(key.equals("trunk") && codes.size()>1)return false;
            if(key.equals("delta"))key="climate";
            if(key.equals("fan_delta"))key="fan";
            if(!seen.add(key))return false;
        }
        boolean fan=seen.contains("fan") || seen.contains("direction");
        if(seen.contains("camera") && seen.contains("carplay"))return false;
        if(codes.contains("auto:on") && (fan || codes.contains("defog:on")))return false;
        return !codes.contains("hvac:off") || !(fan || seen.contains("climate") || codes.contains("auto:on") ||
                codes.contains("ac:on") || codes.contains("defog:on"));
    }

    private static boolean containsWindow(List<String> codes,String value){
        for(String code:codes)if(code.startsWith("window:") && code.endsWith(":"+value))return true;
        return false;
    }
    private static boolean containsTarget(List<String> codes,String target){
        for(String code:codes)if(code.startsWith(target+":"))return true;
        return false;
    }

    private boolean seatCoverage(VoiceNluWords w,List<String> codes){
        int actual=0;
        String level="";
        boolean same=true;
        for(String code:codes)if(code.startsWith("seat:")){
            String[] parts=code.split(":");
            actual|=region(parts[1]);
            if(!level.isEmpty() && !level.equals(parts[2]))same=false;
            level=parts[2];
        }
        if(!w.has("одно один кроме без")){
            if(w.tag("rear_pair") && !w.tag("left right") && (actual&REAR)!=REAR)return false;
            if(w.tag("front_pair") && !w.tag("left right") && (actual&FRONT)!=FRONT)return false;
            if(w.tag("both") && Integer.bitCount(actual)<2 && (!w.term("window") ||
                    w.phrase("оба кресла") || w.phrase("оба сиденья")))return false;
            boolean row=w.phrase("заднем ряду") || w.phrase("втором ряду");
            if(row && (!w.tag("left right") || w.has("и") && w.tag("front")) && (actual&REAR)!=REAR)return false;
            if(row && !w.tag("left right") && !same && actual==REAR)return false;
        }
        if(same && codes.size()==1)
            for(int i=1;i<w.words.length;i++)if(d.in("unit",w.words[i]) || d.get("tag",w.words[i]).equals("unit")){
                String amount=d.get("ordinal",w.words[i-1]);
                if(!amount.isEmpty() && !amount.equals(level))return false;
            }
        return true;
    }

    private boolean heatCoverage(VoiceNluWords w,List<String> codes){
        boolean offOnly=(w.tag("off") || w.phrase("закончи греть")) && !w.tag("on set") && !w.has("но а");
        if(offOnly && (!w.tag("warm") || w.phrase("закончи греть"))){
            for(String code:codes)if(code.endsWith(":on") && one(code.split(":")[0],"wheel seat windshield rear_glass ventilation"))return false;
        }
        if(!w.tag("heat warm") || !w.starts("лобов","ветров") || !w.starts("задн") ||
                w.has("окно окна кресло сиденье обдув") || w.starts("обдув"))return true;
        if(!containsTarget(codes,"windshield") || !containsTarget(codes,"rear_glass"))return false;
        if(w.tag("off") && !w.tag("warm") && !w.has("включи включай вруби") &&
                (codes.contains("windshield:on") || codes.contains("rear_glass:on")))return false;
        return true;
    }

    private boolean covers(VoiceNluWords w,List<String> codes){
        Set<String> names=new HashSet<>();
        for(String code:codes)names.add(code.split(":")[0]);
        if(codes.size()==1 && ((w.term("open") && w.term("close")) || (w.term("start") && w.term("stop"))))return false;
        if(names.contains("ventilation") && w.has("на") && w.has("максимуме минимуме единице единичке двойке тройке уровне делении режиме") &&
                !w.tag("on off set want"))return false;
        if(names.contains("ventilation") && w.tag("passenger passengers rear rear_pair right") && !names.contains("seat"))return false;
        if(names.contains("shade") && !w.term("shade"))return false;
        if(names.contains("window")){
            List<String> numbers=percentages(w);
            for(String code:codes)if(code.startsWith("window:"))numbers.remove(code.substring(code.lastIndexOf(':')+1));
            if(!numbers.isEmpty())return false;
            int windows=0;
            for(String code:codes)if(code.startsWith("window:"))windows++;
            if(windows==1 && w.term("open") && w.term("close") && !names.contains("shade"))return false;
            if(windows>1 && w.term("close") && !containsWindow(codes,"0") && !names.contains("shade"))return false;
            if(windows>1){
                for(int i=0;i+1<w.words.length;i++){
                    String owner=d.get("tag",w.words[i]);
                    if(!one(owner,"me driver passenger"))continue;
                    String target=owner.equals("passenger")?"window:passenger":"window:driver";
                    if(w.words[i+1].equals("и") && !containsTarget(codes,target))return false;
                    if(i+2>=w.words.length || !w.words[i+1].equals("до"))continue;
                    String word=w.words[i+2];
                    if(one(word,"упора конца") && w.term("open") && !w.term("close") &&
                            !codes.contains(target+":100"))return false;
                    if(one(word,"середины половины") && !codes.contains(target+":50"))return false;
                }
            }
        }
        if(names.contains("seat") && !names.contains("window") && w.has("подними опусти сдвинь отодвинь придвинь") &&
                !w.has("градус температуру шторку спойлер"))return false;
        if(names.contains("seat") && !seatCoverage(w,codes))return false;
        if(!heatCoverage(w,codes))return false;
        if(w.starts("обдувай","обдуй") && w.starts("стекл","лобов") &&
                !names.contains("direction") && !names.contains("defog"))return false;
        if(!names.contains("fan") && !names.contains("fan_delta") &&
                (w.phrase("сбавь обдув") || w.phrase("прибавь обдув") || w.phrase("усиль обдув") ||
                        w.has("скорость") && w.tag("1 2 3") && w.tag("set")))return false;
        if(codes.contains("recirc:off") && w.phrase("на рециркуляцию") && w.has("переключи переключись"))return false;
        if(w.has("стекло стекла стекол") && w.tag("warm heat") &&
                Collections.disjoint(names,Arrays.asList("windshield","rear_glass","defog","window","direction")))return false;
        if(codes.contains("hvac:on") && names.contains("climate") && !w.term("start") &&
                !w.tag("on") && !w.has("запускай включать"))return false;
        if(w.has("рулем руле баранкой") && w.tag("heat warm") && !names.contains("wheel") && !w.phrase("за рулем"))return false;
        if(w.term("window") && w.has("подними опусти поднимай опускай вверх вниз") && !names.contains("window") &&
                !w.has("спойлер шторку температуру"))return false;
        if(w.has("вентилятор обдув") && !names.contains("fan") && !names.contains("fan_delta") &&
                !names.contains("ventilation") && w.has("скорость уровень деления деление ступень ступени сбавь прибавь на") &&
                w.tag("1 2 3"))return false;
        if(names.contains("window") && w.has("фары фар фарами фарах"))return false;
        if(w.has("люк") && !names.contains("roof") && !names.contains("shade"))return false;
        if(names.contains("carplay") && !w.term("carplay") && !w.phrase("кар плей") &&
                !w.phrase("кар плэй") && !w.phrase("car play") && !w.has("карплея"))return false;
        if(names.contains("camera") && (!w.starts("камер","обзор") || w.term("cameraOther")))return false;
        if(names.contains("recall")){
            if(!w.starts("профил","памят","положени","позици","настройк","ячейк") ||
                    w.has("имя имени название четвертый четвертого четыре 4"))return false;
            String index="";
            for(String word:w.words){
                String v=d.get("profile",word);
                if(!v.isEmpty()){
                    if(!index.isEmpty())return false;
                    index=v;
                }
            }
            if(!codes.contains("recall:"+index))return false;
        }
        if(w.tag("seat seats") && !names.contains("seat") && !names.contains("ventilation") && !names.contains("recall"))return false;
        if(w.tag("heat") && Collections.disjoint(names,Arrays.asList("seat","wheel","rear_glass","windshield")))return false;
        for(String word:w.words){
            String required=d.get("object",word);
            if(!required.isEmpty() && !names.contains(required))return false;
        }
        if(w.term("fan") && Collections.disjoint(names,Arrays.asList("fan","fan_delta","defog","direction","ventilation")))return false;
        if(w.term("climate") && Collections.disjoint(names,Arrays.asList("delta","climate","ac","hvac","auto","fan",
                "fan_delta","defog","recirc","direction","status","camera")))return false;
        return true;
    }
}
