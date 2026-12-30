package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static dev.univ.nyanplay.VoiceNluWords.one;

// A pending turn keeps only the missing slot, confirmed operation and eligible positions.
final class VoiceNluQuestion {
    private static final String[] ZONES={"driver","passenger","rear_left","rear_right"};
    static final int FRONT=3, REAR=12, LEFT=5, RIGHT=10, ALL=15;
    final String kind, value;
    private final int scope;

    VoiceNluQuestion(String kind,String value,int scope){
        this.kind=kind;
        this.value=value;
        this.scope=scope;
    }

    static int region(String tag){
        switch(tag){
            case "driver": case "me":return 1;
            case "passenger":return 2;
            case "rear_left":return 4;
            case "rear_right":return 8;
            case "front":case "front_pair":return FRONT;
            case "rear":case "rear_pair":return REAR;
            case "left":case "left_pair":return LEFT;
            case "right":case "right_pair":return RIGHT;
            case "all":case "four":return ALL;
            default:return 0;
        }
    }

    String prompt(){
        String verb=value.equals("off")?"выключить":"включить";
        switch(kind){
            case "window":
                if(scope==LEFT || scope==RIGHT)return "Переднее или заднее?";
                if(scope==FRONT || scope==REAR)return "Левое или правое?";
                return value.equals("0")?"Какое окно закрыть?":"Какое окно открыть?";
            case "seat": case "rear": case "front":
                String row=kind.equals("front")?"переднего ":kind.equals("rear")?"заднего ":"";
                return "У какого "+row+"кресла "+verb+" подогрев?";
            case "glass":return value.equals("on")?"Включить обогрев какого стекла?":"Выключить обогрев какого стекла?";
            case "profile":return "Какой профиль кресла вызвать?";
            case "temp":return "Теплее или прохладнее?";
            case "confirm":
                switch(value){
                    case "camera":return "Включить круговой обзор?";
                    case "carplay":return "Открыть кар плей?";
                    case "trunk:open":return "Открыть багажник?";
                    case "trunk:close":return "Закрыть багажник?";
                    case "ventilation:on":return "Включить вентиляцию кресла водителя?";
                    case "ventilation:off":return "Выключить вентиляцию кресла водителя?";
                }
        }
        throw new IllegalStateException("Unsupported voice question");
    }

    private boolean matches(String tag){
        boolean off=kind.equals("window")?value.equals("0"):value.equals("off");
        return off?one(tag,"off cool"):one(tag,"on warm");
    }

    List<String> resolve(VoiceNluWords w,VoiceNluData d,String inferred){
        if(w.question || w.has("или") || w.conversation())return null;
        switch(kind){
            case "confirm":
                List<String> words=new ArrayList<>();
                for(String part:w.words)if(!d.in("polite",part))words.add(part);
                if(!words.isEmpty() && one(words.get(0),"да ага подтверждаю верно конечно")){
                    words.remove(0);
                    if(words.isEmpty())return Arrays.asList(value);
                }
                String action=String.join(" ",words);
                if(value.equals("trunk:open") && (action.equals("открой") || action.equals("открой багажник")) ||
                        value.equals("trunk:close") && (action.equals("закрой") || action.equals("закрой багажник")) ||
                        one(value,"camera carplay") && one(action,"включи открой покажи запусти") ||
                        value.equals("ventilation:on") && action.equals("включи") ||
                        value.equals("ventilation:off") && action.equals("выключи"))return Arrays.asList(value);
                return null;
            case "profile":
                String index=null;
                for(String part:w.words){
                    String slot=d.get("profile",part);
                    if(!slot.isEmpty()){
                        if(index!=null)return null;
                        index=slot;
                    }else if(!d.in("profileWords",part) && !one(part,"профиль положение позицию"))return null;
                }
                return index==null?null:Arrays.asList("recall:"+index);
            case "temp":
                boolean warmer=w.term("warmer") || w.has("вверх больше повысь увеличь подними");
                boolean cooler=w.term("cooler") || w.has("вниз меньше понизь сбавь снизь уменьши");
                if(warmer && cooler)return null;
                if(!warmer && !cooler){
                    if(!one(inferred,"warmer cooler"))return null;
                    warmer=inferred.equals("warmer");
                }
                for(String word:w.words){
                    if(!d.get("object",word).isEmpty() || d.in("fan",word))return null;
                    String n=d.get("amount",word);
                    if(!n.isEmpty() && !n.equals(value))return null;
                }
                return Arrays.asList("delta:"+(warmer?"":"-")+value);
            case "glass":
                if(w.text.equals("и то и другое"))return Arrays.asList("windshield:"+value,"rear_glass:"+value);
                boolean front=false, rear=false;
                for(String word:w.words){
                    String tag=d.get("tag",word);
                    if(one(tag,"on off warm cool")){
                        if(!matches(tag))return null;
                    } else if(one(tag,"front front_pair") || word.startsWith("лобов") || word.startsWith("ветров"))front=true;
                    else if(one(tag,"rear rear_pair"))rear=true;
                    else if(tag.equals("both"))front=rear=true;
                    else if(!one(tag,"skip and heat") && !one(word,"стекла стекло стекол стекле да которое и"))return null;
                }
                if(front && rear)return Arrays.asList("windshield:"+value,"rear_glass:"+value);
                return front || rear?Arrays.asList((front?"windshield:":"rear_glass:")+value):null;
            default:return places(w,d,inferred);
        }
    }

    private List<String> places(VoiceNluWords w,VoiceNluData d,String inferred){
        boolean window=kind.equals("window");
        if(w.text.equals("ну все") || w.has("кроме без не"))return null;
        if(w.text.equals("и то и другое") && scope!=ALL)return packet(window,scope,value,d);
        if(!window && w.starts("окн","окош","стекл","двер"))return null;
        if(window && w.starts("кресл","сиден","сидуш") && !w.has("за позади"))return null;
        if(w.phrase("у меня за спиной") || w.phrase("позади меня") || w.phrase("за передним пассажиром")){
            w=new VoiceNluWords(d,w.text.replace("у меня за спиной","за мной")
                    .replace("позади меня","за мной").replace("за передним пассажиром","за пассажиром"));
        }
        // "сзади и левое и правое" describes a row, not all four windows.
        boolean leftRight=w.has("левое слева") && w.has("правое справа");
        boolean frontRear=w.has("переднее спереди") && w.has("заднее сзади");
        if(w.has("и") && (leftRight || frontRear) && !w.has("кроме не")){
            int both=0;
            if(leftRight && !frontRear){
                if(scope==FRONT || scope==REAR)both=scope;
                if(w.has("спереди переднее"))both=FRONT;
                if(w.has("сзади заднее"))both=REAR;
            }else if(frontRear && !leftRight && (scope==LEFT || scope==RIGHT))both=scope;
            if(both==0 || (both&scope)!=both)return null;
            for(String part:w.words)if(!one(part,"и спереди сзади левое слева правое справа переднее заднее оба сразу да") &&
                    !d.in("polite",part))return null;
            return packet(window,both,value,d);
        }
        if(w.phrase("с моей стороны") || w.phrase("с водительской стороны") || w.phrase("с пассажирской стороны")){
            w=new VoiceNluWords(d,w.text.replace("с моей стороны","слева")
                    .replace("с водительской стороны","слева").replace("с пассажирской стороны","справа"));
        }
        int selected=0,current=0;
        boolean plural=false;
        String level=value;
        for(int i=0;i<w.words.length;i++){
            String word=w.words[i],tag=d.get("tag",word);
            int step=1;
            if(i+1<w.words.length){
                String pair=d.get("pair",word+" "+w.words[i+1]);
                if(!pair.isEmpty()){tag=pair;step=2;}
            }
            if(step==1){
                String axis=d.get("axis",word);
                if(!axis.isEmpty() && !one(tag,"front rear left right"))tag=axis;
                if(word.equals("левоя"))tag="left";
                if(word.equals("правоя"))tag="right";
                if(one(word,"мной мною моей моем"))tag="driver";
                if(word.equals("мне") && w.words.length>1 && w.tag("passenger rear rear_pair front_pair") &&
                        !w.has("и плюс"))tag="skip";
                if(one(word,"двух два две") && (i==0 || !w.words[i-1].equals("на")))tag="both";
            }
            i+=step-1;
            if(one(tag,"on off warm cool") || window && (d.in("open",word)||d.in("close",word))){
                if(window)tag=d.in("open",word)?"on":d.in("close",word)?"off":"";
                if(!matches(tag))return null;
                continue;
            }
            if(!window && one(tag,"1 2 3 max")){
                if(!value.equals("on") && !tag.equals(value))return null;
                if(!level.equals(value) && !tag.equals(level))return null;
                level=tag;continue;
            }
            if(tag.equals("both") || one(tag,"front_pair rear_pair left_pair right_pair") ||
                    d.in("plural",word) || word.equals("весь"))plural=true;
            if(one(tag,"all four")){current=scope;plural=true;continue;}
            if(tag.equals("and") || one(word,"а еще")){
                selected|=current;current=0;continue;
            }
            int area=region(tag);
            if(area!=0){
                if(one(tag,"driver passenger") && scope==REAR && w.has("стороны стороне"))
                    area=tag.equals("driver")?LEFT:RIGHT;
                // In a spoken list punctuation may be missing. Consume the pair as a
                // single position before combining it with the preceding selection.
                if(Integer.bitCount(area)==2 && i+1<w.words.length){
                    int next=region(d.get("axis",w.words[i+1]));
                    if(Integer.bitCount(next)==2 && Integer.bitCount(area&next)==1){
                        area&=next;i++;
                    }
                }
                if(current==0)current=area;
                else if((current&area)!=0)current&=area;
                else if(Integer.bitCount(current)==1){
                    selected|=current;current=area;
                }else return null;
                continue;
            }
            if(one(tag,"skip seat seats both unit heat") ||
                    one(word,"стороны стороне с со то того что которое которое-то который которая же да давай еще конечно оба весь ряд целиком пусть лучше вон") ||
                    window && (d.in("window",word) || one(word,"дверях креслом сиденьем")))continue;
            if(!one(inferred,"driver passenger rear_left rear_right left right") || w.words.length!=1)return null;
        }
        selected|=current;

        if(selected==0 && plural && scope!=ALL)selected=scope;
        if(selected==0)selected=region(inferred);
        if(selected==0 || (selected&scope)==0)return null;
        if((selected&~scope)!=0 && (plural || Integer.bitCount(selected)!=2))return null;
        selected&=scope;
        if(Integer.bitCount(selected)>1 && !plural && !w.has("и плюс") && !multiplePlaces(w,d))return null;
        return packet(window,selected,level,d);
    }

    private static boolean multiplePlaces(VoiceNluWords words,VoiceNluData d){
        int count=0;
        for(String word:words.words)if(region(d.get("tag",word))>0)count++;
        return count>=2;
    }

    static List<String> packet(boolean window,int selected,String level,VoiceNluData d){
        if(window && (selected==ALL || selected==FRONT || selected==REAR))
            return Arrays.asList("window:"+(selected==ALL?"all":selected==FRONT?"front":"rear")+":"+level);
        List<String> result=new ArrayList<>();
        for(int i=0;i<ZONES.length;i++){
            if((selected&(1<<i))==0)continue;
            String target=(window?"window:":"seat:")+ZONES[i];
            String amount=level.equals("max")?(d.allowed(target+":3")?"3":"2"):level;
            String code=target+":"+amount;
            if(!d.allowed(code))return null;
            result.add(code);
        }
        return result.isEmpty()?null:result;
    }
}
