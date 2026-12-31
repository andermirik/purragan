package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.StringTokenizer;

// The BERT and direction heads see the same lower-cased, punctuation-normalised utterance.
final class VoiceNluWords {
    private final VoiceNluData d;
    final String text;
    final String[] words;
    final List<String> list;
    final boolean quoted, question;

    VoiceNluWords(VoiceNluData data,String raw){
        d=data;
        StringBuilder plain=new StringBuilder();
        raw=raw.toLowerCase(Locale.ROOT).replace('ё','е');
        boolean quote=false;
        for(int i=0;i<raw.length();i++){
            char c=raw.charAt(i);
            quote|="«»\"“”„".indexOf(c)>=0;
            boolean decimal=(c==',' || c=='.') && i>0 && i+1<raw.length() &&
                    Character.isDigit(raw.charAt(i-1)) && Character.isDigit(raw.charAt(i+1));
            if(decimal){
                // Use the spelling in the installed domains: 21,0 → 21 and 21,50 → 21.5.
                int end=i+1;
                while(end<raw.length() && Character.isDigit(raw.charAt(end)))end++;
                int keep=end;
                if(end+1>=raw.length() || ".,".indexOf(raw.charAt(end))<0 || !Character.isDigit(raw.charAt(end+1)))
                    while(keep>i+1 && raw.charAt(keep-1)=='0')keep--;
                if(keep>i+1)plain.append('.').append(raw,i+1,keep);
                i=end-1;
                continue;
            }
            if(Character.isWhitespace(c) || Character.isSpaceChar(c) ||
                    ".,?!:;…«»\"“”„—–()".indexOf(c)>=0){
                if(plain.length()>0 && plain.charAt(plain.length()-1)!=' ')plain.append(' ');
            } else plain.append(c);
        }
        quoted=quote;
        question=raw.indexOf('?')>=0;
        String normalized=plain.toString().trim();
        words=normalized.isEmpty()?new String[0]:normalized.split(" ");
        // ASR drops the soft sign. Repair only a named seat with an explicit
        // selection verb and slot. Never guess a missing noun or number.
        if(normalized.contains(" профил ")){
            for(int i=2;i+1<words.length;i++){
                if(words[i].equals("профил") && profileVerb(words[i-2]) &&
                        !d.get("profile",words[i-1]).isEmpty() && d.get("tag",words[i+1]).equals("seat"))
                    words[i]="профиль";
            }
            normalized=String.join(" ",words);
        }
        text=normalized;
        list=Arrays.asList(words);
    }

    static boolean one(String word,String choices){
        StringTokenizer it=new StringTokenizer(choices);
        while(it.hasMoreTokens())if(word.equals(it.nextToken()))return true;
        return false;
    }
    boolean has(String choices){
        StringTokenizer it=new StringTokenizer(choices);
        while(it.hasMoreTokens())if(list.contains(it.nextToken()))return true;
        return false;
    }
    boolean term(String name){
        for(String word:words)if(d.in(name,word))return true;
        return false;
    }
    boolean tag(String choices){
        for(String w:words)if(one(d.get("tag",w),choices))return true;
        return false;
    }
    boolean starts(String... prefixes){
        for(String w:words)for(String prefix:prefixes)if(w.startsWith(prefix))return true;
        return false;
    }
    boolean phrase(String sequence){return (" "+text+" ").contains(" "+sequence+" ");}
    boolean cancel(){
        return term("abort") || has("нет отставить отложи") || phrase("не надо") || phrase("не нужно") ||
                phrase("не трогай") || phrase("без изменений") || phrase("как есть") ||
                text.endsWith("давай потом") || (text.endsWith("хватит") && !term("stop") && !has("топлива бензина километров"));
    }
    boolean unfinished(){
        if(text.endsWith("на обдув") && phrase("с обдува"))return true;
        // "а окна сзади давай" has no direction. A seat or wheel switch
        // earlier in the request cannot authorize opening those windows.
        if(text.endsWith(" давай") && has("и а потом затем")){
            if(term("window") && !term("open") && !term("close") && !starts("приоткр"))return true;
            if(phrase("с другой стороны"))return true;
        }
        if(words.length>2 && words[words.length-2].equals("а") &&
                !d.get("axis",words[words.length-1]).isEmpty())return true;
        for(int i=words.length-1;i>=0;i--){
            String w=words[i];
            if(d.in("polite",w))continue;
            if(one(w,"с со у для к за из в на между без до кроме или и а чтобы номер номером"))return true;
            // A second predicate needs its own object. Keep postfix commands
            // such as "подогрев руля и кресла включи" intact.
            if(operation(w) || d.get("tag",w).equals("heat")){
                int j=i-1;
                while(j>0 && (d.in("polite",words[j]) || one(words[j],"еще сразу же теперь также")))j--;
                if(j>0 && join(words[j]))return true;
            }
            return i>0 && (words[i-1].equals("до") && (d.in("unit",w) || d.get("tag",w).equals("unit")) ||
                    one(words[i-1],"в на") && one(w,"режиме уровне делении"));
        }
        return false;
    }
    boolean writeRequest(){
        if(starts("заводск") && starts("профил","памят","настройк","кресл","сиден"))return true;
        if(starts("профил","памят","ячейк") && has("текущего текущее текущие нынешнее нынешнего") &&
                has("сделай сделаем создай установи"))return true;
        if(has("добавь добавляй назначь перенеси внеси отметь") && starts("памят","профил","ячейк"))return true;
        if(starts("перезапиш","удал","переимен","запомн","сохранить","сброс","привяз","перепрограмм") ||
                has("создай создадим заведи заведем добавим запишем сохраним"))return true;
        for(String word:words)if(d.in("write",word) &&
                (!word.equals("назови") || starts("профил","памят","кресл","сиден")))return true;
        return false;
    }
    boolean conversation(){
        if(phrase("я знаю") || phrase("хватит с меня") && tag("seat seats") && !tag("passenger rear front left right"))return true;
        if(has("если когда позже завтра") || text.startsWith("потом ") || text.endsWith(" потом") ||
                phrase("в следующий раз"))return true;
        if(has("через") && starts("секунд","минут","час") || phrase("сегодня вечером"))return true;
        if(has("нельзя запрещено запрети запретить опасно вредно незачем") ||
                has("ли разве") && has("безопасно можно стоит нужно разрешено"))return true;
        if(starts("побрызга","брызн","помой","омыть","очисти") && starts("стекл","лобов","ветров"))return true;
        if(term("window") && has("треть трети третьих"))return true;
        if(starts("омыв","наклейк","дворник","брелок","брелк"))return true;
        if(phrase("надо будет") || phrase("нужно будет") || phrase("будем потом"))return true;
        if((phrase("у тебя") || phrase("у вас")) &&
                has("есть бывает подогревом обогревом греются греется работают работает стоит установлен"))return true;
        if(!term("request") && !tag("warm")){
            if(tag("heat") && phrase("у меня") && has("единица двойка тройка"))return true;
            if(term("window") && !term("close") && !term("open") &&
                    starts("дует","продул","сквозняк","ветра","ветром"))return true;
            if(starts("прогрел") && !starts("двигател","мотор","антифриз") ||
                    starts("прилип","включаешь") ||
                    has("дует") && !has("пусть пускай сбавь прибавь убавь") && !term("close") && !term("open"))return true;
            if((phrase("и так") || has("сейчас")) && has("единице двойке тройке минимуме максимуме"))return true;
            if(starts("охлажден","вентиляци","подогрев","обогрев") &&
                    starts("хорош","отличн","плох","приятн","настроен"))return true;
            if(has("вчера позавчера") || starts("заело","застря","посмотрел","проверил"))return true;
            if(has("без") && has("тяжело трудно душно холодно жарко плохо неудобно"))return true;
            if(has("руль баранка") && has("горячий горячая") ||
                    has("жарко горячо") && has("от") && tag("heat"))return true;
            if(tag("heat") && has("на") && !tag("on off set want") &&
                    (has("минимуме максимуме единице единичке двойке тройке уровне") ||
                            has("ступени") && (phrase("у меня") || has("первой второй третьей"))))return true;
            if(has("подогревом обогревом вентиляцией") && starts("ехал","ездил","пользовал","катал","работал"))return true;
            if(term("state") || has("поднял подняла опустил опустила открыл открыла закрыл закрыла") || phrase("у него") || phrase("у нее") || phrase("у них"))return true;
            if(has("вроде") && has("прогрелся нагрелся остыл"))return true;
            if(has("на") && has("климате") && has("сейчас уже"))return true;
        }
        if(has("как"))for(int i=list.indexOf("как")+1;i<words.length;i++)if(d.in("infinitive",words[i]))return true;
        return false;
    }

    // Both projection and surround view expose only an open action.
    boolean closingDisplay(){
        if(!term("carplay") && !phrase("кар плей") && !phrase("кар плэй") &&
                !phrase("car play") && !starts("камер","обзор"))return false;
        boolean stop=false,display=false,open=false;
        for(int i=0;i<words.length;i++){
            String word=words[i];
            if(join(word)){stop=false;display=false;open=false;continue;}
            if(switchMode(word).equals("on") || d.in("start",word)){
                stop=false;
                open=!display;
                display=false;
            }else if(switchMode(word).equals("off") || d.in("stop",word) || one(word,"останови запрети")){
                stop=true;
                open=false;
            }
            if(d.in("carplay",word) || word.startsWith("камер") || word.startsWith("обзор") ||
                    i>0 && (words[i-1].equals("кар") && one(word,"плей плэй") ||
                            words[i-1].equals("car") && word.equals("play")))display=!open;
            if(stop && display)return true;
        }
        return false;
    }

    String display(){
        List<String> parts=new ArrayList<>();
        for(String w:words){
            if(d.in("polite",w) || one(w,"можно можешь"))continue;
            if(d.in("carplay",w))w="carplay";
            if(!parts.isEmpty()){
                String last=parts.get(parts.size()-1);
                if(last.equals("кар") && one(w,"плей плэй") || last.equals("car") && w.equals("play")){
                    parts.set(parts.size()-1,"carplay");continue;
                }
                if(last.equals("триста") && w.equals("шестьдесят")){
                    parts.set(parts.size()-1,"360");continue;
                }
            }
            parts.add(w);
        }
        if(parts.isEmpty())return "";
        if(d.in("start",parts.get(0)))parts.remove(0);
        else if(d.in("start",parts.get(parts.size()-1)))parts.remove(parts.size()-1);
        String target=String.join(" ",parts).replace("360°","360");
        if(target.startsWith("на экран "))target=target.substring("на экран ".length());
        if(target.endsWith(" на экран"))target=target.substring(0,target.length()-" на экран".length());
        if(target.startsWith("на ") || target.startsWith("в ") && term("start"))target=target.substring(target.indexOf(' ')+1);
        if(one(target,"carplay") || target.equals("эпл carplay") || target.equals("apple carplay"))return "carplay";
        if(target.endsWith(" градусов"))target=target.substring(0,target.length()-" градусов".length());
        return d.in("camera",target) && (!one(target,"камера камеру") || term("start"))?"camera":"";
    }

    // Outside intake and recirculation use opposite switch positions. Keep
    // unknown words in the original request, including the other clauses.
    private String intake(int start,int end,String shared){
        if(!shared.isEmpty() && end==start+1 && words[start].equals("рециркуляцию"))return shared;
        boolean on=false,off=false,air=false;
        boolean outside=false;
        for(int i=start;i<end;i++){
            String word=words[i];
            if(d.in("polite",word) || word.equals("на") && i>start && one(words[i-1],"переключи переключись"))continue;
            if(one(word,"воздух воздуха приток подачу забор"))air=true;
            else if(one(word,"наружного наружный свежего свежий снаружи"))outside=true;
            else if(word.equals("с") && i+1<end && words[i+1].equals("улицы")){outside=true;i++;}
            else if(switchMode(word).equals("on") || one(word,"открой подай пусти бери возобнови забирай переключи переключись"))on=true;
            else if(switchMode(word).equals("off") || one(word,"закрой перекрой прекрати"))off=true;
            else return "";
        }
        if(!shared.isEmpty()){
            if(on || off)return "";
            on=shared.equals("включи");
            off=!on;
        }
        return air && outside && on!=off?(on?"выключи":"включи"):"";
    }

    // A fan speed or a previous switch can hide the outside-air clause
    // from switches(). Never invert an explicit request for fresh air.
    boolean wrongIntake(boolean recirculate){
        if(!starts("наружн","свеж") && !phrase("с улицы") && !has("снаружи"))return false;
        int start=0;
        for(int i=0;i<words.length;i++){
            if(join(words[i])){start=i+1;continue;}
            if(operation(words[i]) || one(words[i],"открой подай пусти бери возобнови забирай закрой перекрой прекрати")){
                if(i>0 && words[i-1].startsWith("рециркуляци"))return false;
                start=i;
            }
            if((words[i].equals("улицы") || words[i].equals("снаружи") || words[i].startsWith("воздух")) &&
                    intake(start,i+1,"").equals(recirculate?"выключи":"включи"))return true;
        }
        return false;
    }

    private String switchMode(String word){
        return word.equals("отрубай")?"off":d.get("tag",word);
    }

    private List<String> coreWords(){
        List<String> core=new ArrayList<>();
        for(String word:words)if(!d.in("polite",word) || word.equals("мне"))core.add(word);
        return core;
    }

    private boolean imperative(String word){
        return one(word,"включи включай вруби врубай выключи выключай отключи отключай отруби отрубай выруби вырубай");
    }

    // sharedSwitch repeats an imperative for each named control. A different
    // control after a postfix verb ("рециркуляцию отключи, климат на 22")
    // is not governed by that verb.
    boolean switchedOff(String target,boolean single){
        for(int i=0;i<words.length;i++){
            if(!imperative(words[i]) || !switchMode(words[i]).equals("off"))continue;
            if(single)return true;
            if(i>0 && !join(words[i-1]) && !d.in("polite",words[i-1]))continue;
            int j=i+1;
            while(j<words.length && d.in("polite",words[j]))j++;
            if(j==words.length)continue;
            String noun=words[j];
            switch(target){
                case "fan":if(one(noun,"вентилятор обдув"))return true;break;
                case "climate":if(noun.equals("климат"))return true;break;
                case "ventilation":if(d.get("object",noun).equals("ventilation"))return true;break;
                case "seat":
                    if(d.get("tag",noun).equals("heat") && ++j<words.length)noun=words[j];
                    if(one(d.get("tag",noun),"seat seats driver passenger front_pair rear_pair"))return true;
                    break;
            }
        }
        return false;
    }

    // Both targets are explicit but the seat is missing. Do not lose the
    // steering wheel when asking for a seat, or infer one from a plural.
    String wheelSeat(){
        if(!has("руль руля") || !has("и") || !tag("seat seats"))return "";
        List<String> core=coreWords();
        int at=imperative(core.get(0))?0:core.size()-1;
        if(!imperative(core.get(at)))return "";
        String mode=switchMode(core.remove(at));
        if(!one(mode,"on off"))return "";
        int join=core.indexOf("и");
        if(join<1 || join>2 || core.size()-join<2 || core.size()-join>3)return "";
        if(join==2 && !d.get("tag",core.get(0)).equals("heat") ||
                core.size()-join==3 && !d.get("tag",core.get(join+1)).equals("heat"))return "";
        String a=core.get(join-1),b=core.get(core.size()-1);
        return one(a,"руля руль") && one(d.get("tag",b),"seat seats") ||
                one(b,"руля руль") && one(d.get("tag",a),"seat seats")?mode:"";
    }

    // Keep requests for the wheel distinct from e.g. "дай руль" or "убери руль".
    // Only expand a complete command, never an object in a longer utterance.
    VoiceNluWords comfort(){
        // Distinguish cooling a seat from heating it in an adjacent clause.
        // A passenger or a rear occupant was already rejected by otherVentilation.
        if(has("охлади остуди")){
            for(int i=0;i<words.length;i++){
                if(!one(words[i],"охлади остуди"))continue;
                int j=i+1;
                while(j<words.length && one(d.get("tag",words[j]),"driver me"))j++;
                if(j==words.length || !d.get("tag",words[j]).equals("seat"))continue;
                List<String> parts=new ArrayList<>(list);
                parts.set(i,"включи вентиляцию");
                return new VoiceNluWords(d,String.join(" ",parts));
            }
        }
        if(has("охлаждение")){
            int at=list.indexOf("охлаждение");
            boolean command=false;
            for(int i=at-1;i>=0 && !join(words[i]);i--){
                command|=imperative(words[i]);
                if(d.get("tag",words[i]).equals("heat") || !d.get("object",words[i]).isEmpty())return this;
            }
            for(int i=at+1;i<words.length && !join(words[i]);i++)command|=imperative(words[i]);
            if(!command)return this;
            for(int i=at+1;i<words.length && !join(words[i]) && !operation(words[i]);i++){
                if(d.in("climate",words[i]) || words[i].equals("салона"))return this;
                if(!d.get("tag",words[i]).equals("seat"))continue;
                List<String> parts=new ArrayList<>(list);
                parts.set(at,"вентиляцию");
                return new VoiceNluWords(d,String.join(" ",parts));
            }
        }
        if(words.length==4 && phrase("поставь температуру на") && d.allowed("climate:"+words[3]))
            return new VoiceNluWords(d,"поставь климат на "+words[3]);
        if(has("и") || !has("руль стекол сидений кресел подогревы авто авторежим") && !starts("лобов"))return this;
        List<String> core=coreWords();
        if(has("руль"))core.remove("мне");
        if(core.size()<2)return this;
        if(core.get(0).equals("поставь") && core.size()==4 && phrase("климат в авто"))
            return new VoiceNluWords(d,"переключи климат в авто");
        int at=one(switchMode(core.get(0)),"on off")?0:core.size()-1;
        String verb=core.get(at);
        boolean command=imperative(verb),on=switchMode(verb).equals("on");
        if(command)core.remove(at);
        else if(one(switchMode(verb),"on off"))return core.size()==2 && core.contains("руль")?null:this;
        else if(!d.get("tag",core.get(0)).equals("heat"))return this;
        // A numeric or ordinal level already means "on". The noun phrase
        // retains the whole row instead of suggesting a single rear seat.
        if((on || !command) && (core.size()==5 || core.size()==6 && d.in("unit",core.get(5))) &&
                d.get("tag",core.get(0)).equals("heat") && d.get("tag",core.get(1)).equals("rear_pair") &&
                d.get("tag",core.get(2)).equals("seats") && core.get(3).equals("на")){
            String level=d.get("tag",core.get(4));
            if(level.equals("max") || !level.isEmpty() && Character.isDigit(level.charAt(0)))
                return new VoiceNluWords(d,"подогрев задних сидений на "+(level.equals("1")?"минимум":level.equals("max")?"максимум":level));
        }
        if(!command)return this;
        String action=on?"включи ":"выключи ";
        String object=String.join(" ",core);
        // A bare windscreen does not select heating over demisting.
        if(core.get(0).startsWith("лобов") &&
                (core.size()==1 || core.size()==2 && core.get(1).startsWith("стекл")))return null;
        if(object.equals("руль"))return new VoiceNluWords(d,action+"обогрев руля");
        if(object.equals("режим авто") || object.equals("авто режим") || object.equals("авторежим"))
            return new VoiceNluWords(d,action+"автоматический режим");
        if(object.equals("все подогревы"))return new VoiceNluWords(d,action+"все обогревы");
        if(!d.get("tag",core.get(0)).equals("heat"))return this;
        if(core.size()==2){
            if(one(core.get(1),"сидений кресел"))return new VoiceNluWords(d,action+"подогрев сиденья");
            if(core.get(1).equals("стекол"))return new VoiceNluWords(d,action+"обогрев стекла");
        }
        if(core.size()==3 && core.get(1).equals("обоих") && core.get(2).equals("стекол"))
            return new VoiceNluWords(d,action+"обогрев лобового и заднего стекла");
        return this;
    }

    // A plural without a row names both seats on the side. Preserve the
    // position of the level, so it applies to the pair and not just the rear.
    VoiceNluWords seatSide(){
        if(!tag("seats") || !tag("heat") || tag("front front_pair rear rear_pair driver passenger me") ||
                has("сзади спереди ряду ряда одного только кроме без") || !tag("on off"))return this;
        for(int i=1;i<words.length;i++){
            String a=words[i-1],b=words[i],side;
            if(d.get("tag",a).equals("seats") && one(b,"слева справа"))side=b;
            else if(one(a,"левых правых") && d.get("tag",b).equals("seats"))
                side=a.equals("правых")?"справа":"слева";
            else continue;
            String pair=side.equals("справа")?"кресла пассажира и за пассажиром":"кресла водителя и за водителем";
            List<String> parts=new ArrayList<>(list);
            if(i+1<words.length && words[i+1].equals("на")){
                if(i+2<words.length && words[i+2].equals("максимум") && !tag("off"))
                    parts.subList(i+1,i+3).clear();
                else pair="обоих сидений "+side;
            }
            parts.set(i-1,pair);parts.remove(i);
            if(i>1 && one(words[i-2],"обоих всех"))parts.remove(i-2);
            return new VoiceNluWords(d,String.join(" ",parts));
        }
        return this;
    }

    // "Включи приток с улицы и кондиционер" has one shared verb. Give
    // each object its own verb before inverting just the outside-air switch.
    private VoiceNluWords sharedSwitch(boolean outside){
        if(!has("и"))return this;
        int first=0,last=words.length-1;
        while(first<last && d.in("polite",words[first]) && !words[first].equals("мне"))first++;
        while(last>first && d.in("polite",words[last]) && !words[last].equals("мне"))last--;
        int verb=one(switchMode(words[first]),"on off")?first:last;
        String mode=switchMode(words[verb]);
        if(!one(mode,"on off") || !outside && !imperative(words[verb]))return this;
        if(verb==first)first++;else last--;
        String action=mode.equals("on")?"включи":"выключи";
        String air="";
        List<String> others=new ArrayList<>();
        for(int start=first,i=first;i<=last+1;i++){
            if(i<=last && !words[i].equals("и")){
                if(i==start && (one(words[i],"еще заодно") ||
                        d.in("polite",words[i]) && !words[i].equals("мне"))){start++;continue;}
                if(join(words[i]) || one(switchMode(words[i]),"on off warm") ||
                        d.in("open",words[i]) || d.in("close",words[i]))return this;
                continue;
            }
            if(start<i){
                String part=outside?intake(start,i,action):"";
                if(part.isEmpty()){
                    // A shared switch only distributes over objects, never
                    // over a new predicate ("и давай обдуем лобовое").
                    String head=words[start];
                    if(!outside){
                        String target=String.join(" ",list.subList(start,i));
                        boolean wheel=others.size()==1 && others.get(0).endsWith(" руля");
                        if(target.equals("руль"))target="обогрев руля";
                        else if(wheel && one(d.get("tag",words[i-1]),"seat seats") &&
                                (i-start==1 || i-start==2 && d.get("tag",head).equals("heat")))return null;
                        else if(wheel &&
                                one(d.get("tag",head),"all rear_pair front_pair driver passenger") &&
                                i>start+1 && one(d.get("tag",words[start+1]),"seat seats")){
                            if(i>start+2 && !words[start+2].equals("на"))return this;
                            target="подогрев "+(d.get("tag",head).equals("rear_pair")?"обоих ":"")+target;
                        }else if(!one(d.get("object",head),"ac ventilation") && !d.get("tag",head).equals("heat") &&
                                !one(head,"обдув климат"))return this;
                        others.add(target);
                    }else{
                        if(d.get("object",head).isEmpty() && !d.in("fan",head) && !d.in("climate",head) &&
                                !one(d.get("tag",head),"heat seat seats me driver passenger"))return this;
                        others.add(String.join(" ",list.subList(start,i)));
                    }
                }
                else if(air.isEmpty())air=part;
                else return null;
            }
            start=i+1;
        }
        if(!outside)return others.size()<2?this:new VoiceNluWords(d,action+" "+String.join(" и "+action+" ",others));
        if(air.isEmpty() || others.isEmpty())return this;
        return new VoiceNluWords(d,air+" рециркуляцию и "+action+" "+String.join(" и ",others));
    }

    VoiceNluWords switches(){
        boolean outside=starts("наружн","свеж","рециркул") || phrase("с улицы") || has("снаружи");
        VoiceNluWords shared=sharedSwitch(outside);
        if(shared!=this || !outside)return shared;
        VoiceNluWords result=this;
        for(int start=0,i=0;i<=words.length;i++){
            if(i<words.length && !join(words[i]))continue;
            String command=intake(start,i,"");
            if(!command.isEmpty()){
                if(result!=this || starts("рециркул"))return null;
                List<String> parts=new ArrayList<>(list.subList(0,start));
                parts.add(command);
                parts.add("рециркуляцию");
                parts.addAll(list.subList(i,words.length));
                result=new VoiceNluWords(d,String.join(" ",parts));
            }
            start=i+1;
        }
        return result;
    }

    boolean climateSwitch(int i){
        return words[i].startsWith("климат") && one(words[i-1],"включи включай запусти запускай вруби");
    }

    // The joint model still has to resolve the whole request in one inference.
    VoiceNluWords cabin(){
        if(phrase("за ним") || phrase("за ней")){
            String owner="";
            for(int i=0;i+1<words.length;i++){
                String tag=d.get("tag",words[i]);
                if(one(tag,"driver passenger")){
                    if(!owner.isEmpty() && !owner.equals(tag))return null;
                    owner=tag;
                }
                if(words[i].equals("за") && one(words[i+1],"ним ней")){
                    if(owner.isEmpty())return null;
                    List<String> parts=new ArrayList<>(list);
                    parts.set(i+1,owner.equals("passenger")?"пассажиром":"водителем");
                    return new VoiceNluWords(d,String.join(" ",parts));
                }
            }
        }
        if(has("климат")){
            for(int i=1;i+2<words.length;i++){
                if(!words[i].equals("климат") || !words[i+1].equals("на") || !climateSwitch(i))continue;
                String n=temperature(i+2);
                if(n.isEmpty())continue;
                if(!d.allowed("climate:"+n))return null;
                List<String> parts=new ArrayList<>(list.subList(0,i-1));
                parts.addAll(Arrays.asList("включи","климат","и","поставь"));
                parts.addAll(list.subList(i+2,words.length));
                return new VoiceNluWords(d,String.join(" ",parts));
            }
        }
        return this;
    }

    String temperature(int start){
        if(start>=words.length)return "";
        String word=words[start],next=start+1<words.length?words[start+1]:"";
        String value=d.get("amount",word+" "+next);
        if(!value.isEmpty())start++;
        else value=Character.isDigit(word.charAt(0))?word:d.get("amount",word);
        if(start+2<words.length && words[start+1].equals("с") && words[start+2].equals("половиной"))
            value+=".5";
        return value;
    }

    static final class Wing {
        static final Wing NONE=new Wing("","",false);
        final String command,phrase;
        final boolean single;
        Wing(String command,String phrase,boolean single){
            this.command=command;this.phrase=phrase;this.single=single;
        }
    }

    // v28 also interprets "подними" as closing a window. Normalise only
    // the wing clause and leave every other clause for the joint model.
    Wing spoiler(){
        int at=-1;
        for(int i=0;i<words.length;i++){
            if(!d.get("object",words[i]).equals("spoiler") && !words[i].equals("антикрыло") &&
                    !(i>0 && words[i].equals("крыло") && words[i-1].equals("заднее")))continue;
            if(at>=0)return null;
            at=i;
        }
        if(at<0)return Wing.NONE;
        int first=at,last=at;
        while(first>0 && !join(words[first-1]))first--;
        while(last+1<words.length && !join(words[last+1]))last++;
        String direction="";
        for(int i=first;i<=last;i++){
            String word=words[i];
            if(i==at || d.in("polite",word) || one(word,"задний заднее выдвижной полностью обратно можешь можно"))continue;
            if(word.equals("до") && i<last && one(words[i+1],"конца упора")){i++;continue;}
            String sign;
            if(one(word,"подними поднимите поднимай поднять вверх наверх выдвинь выдвини выдвигай выдвинуть выпусти выпускай достань наружу разложи") ||
                    word.startsWith("откр") && d.in("start",word) || one(word,"включи включай включить"))sign="up";
            else if(one(word,"опусти опустите опускай опустить вниз спрячь убери уберите убирай убрать задвинь сложи") ||
                    word.startsWith("закр") && d.in("stop",word) || one(word,"выключи выключай выключить отключи скрой"))sign="down";
            else return null;
            if(!direction.isEmpty() && !direction.equals(sign))return null;
            direction=sign;
        }
        if(direction.isEmpty())return null;
        List<String> result=new ArrayList<>(list.subList(0,first));
        result.add(direction.equals("up")?"выпусти":"спрячь");
        result.add("спойлер");
        result.addAll(list.subList(last+1,words.length));
        return new Wing("spoiler:"+direction,String.join(" ",result),result.size()==2);
    }

    private static final String CHECK="проверь посмотри узнай";

    // Keep a check or a zero setting local to its object. A different clause
    // may ask for range, or close a window to zero, while heating a seat.
    boolean invalidComfortRequest(){
        if(!has(CHECK+" подай") && !phrase("на 0") && !phrase("на ноль"))return false;
        boolean check=false,zero=false,seat=false;
        for(int i=0;i<words.length;i++){
            String word=words[i];
            if(join(word) || d.in("window",word))check=zero=seat=false;
            if(check && operation(word))check=false;
            check|=one(word,CHECK);
            zero|=i>0 && words[i-1].equals("на") && one(word,"0 ноль");
            seat|=one(d.get("tag",word),"heat warm seat seats") || d.get("object",word).equals("ventilation");
            if(seat && (check || zero) || check && d.get("object",word).equals("wheel"))return true;
        }
        return has("подай") && has("руль") && !tag("heat warm");
    }

    private static boolean otherSeat(String word,String tag){
        return word.startsWith("пассажирк") || word.startsWith("соседк") ||
                one(word,"жене жены мужу мужа ребенку ребенка детям детей девушке девушки другу друга маме мамы папе папы") ||
                one(tag,"passenger passengers rear rear_pair rear_left rear_right right right_pair front_pair both all four");
    }

    private static boolean profileNoun(String word){
        return word.startsWith("профил") || word.startsWith("памят") || word.startsWith("положени") ||
                word.startsWith("позици") || word.startsWith("настройк") || word.startsWith("ячейк");
    }

    private boolean profileVerb(String word){
        return one(d.get("tag",word),"on set want") || one(word,"выбери выбирай выберем вызови вызвать вызовем "+
                "загрузи загружай загрузить загрузим примени восстанови восстановить вернем вернуть выстави выставим выставить "+
                "переключить переключись переключим смени сменим поменяй поменять поменяем поставим настрой настроим "+
                "отрегулируй переставь перейди");
    }

    private boolean otherControl(String word){
        return join(word) || one(d.get("tag",word),"heat warm") || !d.get("object",word).isEmpty() ||
                d.in("window",word) || d.in("climate",word) || d.in("fan",word) || d.in("camera",word) ||
                d.in("carplay",word) || d.in("open",word) || d.in("close",word) ||
                one(word,"хода двигателя мотора");
    }

    // Only the driver's seat has memory. Check the whole phrase owning the
    // slot: a music profile is not a seat, nor is the fan's speed its number.
    // null rejects an ambiguous request, "" leaves a slot to be clarified.
    String profileSlot(boolean answer,boolean mixed){
        String result=null;
        for(int i=0;i<words.length;i++){
            boolean profile=answer,seat=answer,memory=false,other=false,invalid=false;
            String index="";
            for(;i<words.length;i++){
                String word=words[i],tag=d.get("tag",word);
                if(mixed && (otherControl(word) || profile && operation(word))){
                    // A device immediately qualifying «профиль» is its owner,
                    // not the start of an independent action.
                    if(profile && !seat && i>0 && profileNoun(words[i-1]) && !join(word) &&
                            !operation(word) && !d.in("action",word))return null;
                    break;
                }
                seat|=word.startsWith("водител") || tag.equals("seat") || word.startsWith("посадк");
                memory|=word.startsWith("профил") || word.startsWith("памят");
                String slot=d.get("profile",word);
                if(!slot.isEmpty()){
                    if(!index.isEmpty())invalid=true;
                    index=slot;
                }else if(profileNoun(word) && !word.equals("настройках"))profile=true;
                else if(one(tag,"seat me") || tag.equals("driver") && !word.equals("меня") ||
                        d.in("polite",word) || word.startsWith("сохранен") ||
                        one(word,"в во на для из по под номер номером посадки нужен мои"))continue;
                else if(answer){
                    if(!d.in("profileWords",word) && !one(word,"загрузи примени конечно самое") ||
                            one(word,"что у меня них"))return null;
                }else if(i>0 && join(word) || otherSeat(word,tag) || word.startsWith("покаж") || word.startsWith("напомн") ||
                        word.startsWith("вывед") || word.startsWith("деактивир") || word.startsWith("продемонстрир") ||
                        word.startsWith("отобраз") || word.startsWith("показа") ||
                        d.in("stop",word) || d.in("open",word) || d.in("close",word) ||
                        one(word,CHECK+" какой какая какое выбран выбрана выбрано активен активна включен включена включено после через "+
                                "выбрал выбрала выбрали включил включила включили вызвал вызвала вызвали загрузил загрузила загрузили "+
                                "настройках вождения имя имени название половиной четвертый четвертого") ||
                        word.equals("за") && i+1<words.length && !words[i+1].equals("рулем") ||
                        Character.isDigit(word.charAt(0)) || !d.get("amount",word).isEmpty() ||
                        !d.get("ordinal",word).isEmpty())invalid=true;
                // A short "включи второй профиль" is valid. Without a seat
                // reference, an unknown qualifier can be a different device.
                else if(!profileVerb(word) && !one(word,"можешь можно надо к у как бы который обратно посадку")){
                    if(i>0 && (profileNoun(words[i-1]) || d.get("tag",words[i-1]).equals("seat") ||
                            words[i-1].equals("для")) && !one(word,"я мне меня его ее поехали записано"))invalid=true;
                    other=true;
                }
            }
            if(profile){
                if(invalid || !seat && (!memory || other) || result!=null)return null;
                result=index;
            }
        }
        return result;
    }

    // Keep an occupant local to their own action. A list such as "водителю и
    // пассажиру" shares one action, unlike "водителю, а пассажиру подогрев".
    boolean otherVentilation(boolean answering){
        if(!answering && !starts("вентиляци","обдув","охлади","остуди","охлажден"))return false;
        boolean previousVent=false,previousOther=false;
        for(int start=0;start<words.length;){
            int i=start;
            boolean vent=false,air=false,seat=false,other=false,verb=false,heat=false,placesOnly=true;
            for(;i<words.length && !join(words[i]);i++){
                String word=words[i],tag=d.get("tag",word);
                boolean action=operation(word) || d.in("open",word) || d.in("close",word);
                if(action && verb || heat && tag.equals("me") && i+1<words.length &&
                        d.get("object",words[i+1]).equals("ventilation"))break;
                verb|=action;
                heat|=one(tag,"heat warm");
                vent|=d.get("object",word).equals("ventilation");
                air|=one(word,"обдув обдува обдуве обдувай охлади остуди охлаждение охлаждения");
                if(i+1<words.length){
                    String pair=d.get("pair",word+" "+words[i+1]);
                    if(!pair.isEmpty()){tag=pair;i++;}
                }
                seat|=one(tag,"seat seats");
                boolean foreign=otherSeat(word,tag);
                other|=foreign;
                placesOnly&=foreign || one(tag,"driver me front left seat seats");
            }
            vent|=air && seat;
            if(other && (answering || vent || previousVent && placesOnly) || vent && previousOther)return true;
            previousVent=vent;
            previousOther=placesOnly && other;
            start=i<words.length && join(words[i])?i+1:i;
        }
        return false;
    }

    // A seat level and its unit are one slot. Keep other numeric arguments intact.
    VoiceNluWords seatLevel(){
        if(phrase("на самом слабом режиме") && tag("seat seats") &&
                (has("вентиляцию") || tag("heat warm")) && !term("fan") && !term("climate"))
            return new VoiceNluWords(d,text.replace("на самом слабом режиме","на 1"));
        if(!has("вентиляцию") && !tag("heat"))return this;
        for(int i=3;i<words.length;i++){
            if(!one(d.get("tag",words[i-2]),"seat seats") || !words[i-1].equals("на"))continue;
            // "на втором ряду" identifies a seat, not a heating level.
            if(!words[i-3].equals("вентиляцию") && (i+1==words.length || !d.in("unit",words[i+1])))continue;
            String level=d.get("ordinal",words[i]);
            if(!one(level,"1 2 3"))continue;
            List<String> result=new ArrayList<>(list.subList(0,i));
            result.add(level);
            int after=i+1;
            if(after<words.length && d.in("unit",words[after]))after++;
            result.addAll(list.subList(after,words.length));
            return new VoiceNluWords(d,String.join(" ",result));
        }
        return this;
    }

    String ventilationQuestion(){
        if(!has("вентиляцию"))return "";
        List<String> core=coreWords();
        if(!core.remove("вентиляцию") || core.isEmpty())return "";
        String verb=d.get("tag",core.get(0));
        if(core.size()==1 && one(verb,"on off"))return verb;
        if(!one(verb,"on set") || core.size()<3 || core.size()>4 || !core.get(1).equals("на"))return "";
        String level=d.get("tag",core.get(2));
        if(core.size()==4){
            String pair=d.get("pair",core.get(2)+" "+core.get(3));
            if(!pair.isEmpty())level=pair;
            else if(!d.get("tag",core.get(3)).equals("unit"))return "";
        }
        return level.equals("max")?"3":one(level,"1 2 3")?level:"";
    }

    String lightSetting(){
        if(has("послабее слабее"))return "confirm";
        for(int i=0;i<words.length;i++){
            if(one(words[i],"слегка чуть чуть-чуть немного") &&
                    (i+1==words.length || operation(words[i+1]) || d.get("tag",words[i+1]).equals("heat") ||
                            d.get("object",words[i+1]).equals("ventilation")))return "1";
            if(one(words[i],"слабо слабый слабую слабом минимальную минимальный минимальном"))return "1";
        }
        return "";
    }

    String trend(){
        List<String> core=new ArrayList<>();
        for(String word:words)if(!one(word,"чуть чуть-чуть немного сделай температуру климат мне пожалуйста"))core.add(word);
        return d.get("trend",String.join(" ",core));
    }

    private String form(String word){
        String form=d.get("form",word);
        return form.isEmpty()?"0":form;
    }
    private static String suffix(String word,int n){return word.substring(Math.max(0,word.length()-n));}
    private static String bool(boolean value){return value?"True":"False";}
    private double sum(String... features){
        double score=0;
        for(String feature:features)score+=d.weight(feature);
        return score;
    }
    private boolean operation(String word){
        return d.in("start",word) || d.in("stop",word) || one(d.get("tag",word),"on off warm set");
    }
    boolean join(String word){return one(word,"и а но потом затем заодно плюс или");}
    private String role(String word){
        if(join(word))return "join";
        if(d.in("action",word))return "verb";
        String tag=d.get("tag",word);
        return tag.isEmpty()?"other":tag;
    }

    // v22 → v23 → v23/final → v28. The exporter folds the two linear weight
    // vectors together so there is no second text model or per-command file I/O.
    boolean fragment(){return fragmentScore()>=d.cut("fragment");}

    double fragmentScore(){
        int n=words.length;
        if(n==0)return Double.POSITIVE_INFINITY;
        String last=words[n-1],prev=n>1?words[n-2]:"<";
        String end=suffix(last,2);
        double s=sum("bias","last:"+last,"pair:"+prev+" "+last,"prev:"+prev,"suffix:"+suffix(last,3),
                "tail:"+end,"char:"+suffix(last,1),"size:"+Math.min(last.length(),8),"form:"+form(last));
        if(Character.isDigit(last.charAt(last.length()-1)) || last.endsWith("%"))s+=sum("number");
        if(n==1)s+=sum("alone");
        boolean join=false,contrast=false;
        for(int i=Math.max(0,n-3);i<n-1;i++){
            join|=one(words[i],"а но и или затем потом");
            contrast|=words[i].equals("а");
        }
        if(join)s+=sum("join");
        if(contrast)s+=sum("contrast:"+last);
        if(has("вместо"))s+=sum("instead","replace:"+last);
        if(n>1){
            s+=sum("context:"+last,"near:"+form(prev)+" "+last,"morph:"+prev+" "+suffix(last,3),
                    "flex:"+suffix(prev,2)+" "+last);
            if(one(prev,"на до номер"))s+=sum("amount");
            if(n>2){
                String before=words[n-3];
                s+=sum("prev_pair:"+before+" "+prev,"frame:"+before+" "+last,
                        "endings:"+suffix(before,2)+" "+suffix(prev,2)+" "+end);
            }
        }
        if(last.length()>3)s+=sum("stem:"+last.substring(0,4));
        for(int i=n-2;i>0 && i>n-7;i--){
            String c=words[i];
            if(!one(c,"а но и или затем потом"))continue;
            int k=n-i-1;
            boolean axis=false,op=false;
            for(int j=i+1;j<n;j++){
                axis|=!d.get("axis",words[j]).isEmpty();
                op|=operation(words[j]);
            }
            boolean ends=operation(last);
            s+=sum("clause:"+c+":"+k+":"+last,"argument:"+k+":"+bool(axis)+":"+bool(op)+":"+bool(ends),
                    "joint:"+c+":"+last,"first:"+c+":"+words[i+1]+":"+bool(op),
                    "lastForm:"+c+":"+k+":"+end+":"+bool(ends));
            if(k>1)s+=sum("clauseEnd:"+c+":"+suffix(prev,2)+":"+end,"clauseStart:"+c+":"+prev+":"+bool(ends));
            if(ends)s+=sum("jointVerb:"+k+":"+bool(axis));
            if(axis)s+=sum("jointAxis:"+bool(op)+":"+words[i+1]);
            break;
        }
        if(n>1)s+=sum("terminal:"+Math.min(4,n)+":"+last,"ending2:"+prev+" "+suffix(last,4),
                "prefix2:"+prev+" "+last.substring(0,Math.min(last.length(),3)));
        List<String> tags=new ArrayList<>();
        int j=-1;
        boolean lead=false;
        for(int i=0;i<n;i++){
            String role=role(words[i]);
            tags.add(role);
            if(i<n-1)lead|=d.in("action",words[i]);
            if(i>0 && i<n-1 && role.equals("join"))j=i;
        }
        s+=sum("predicate:"+bool(lead)+":"+role(last),"predicateEnd:"+bool(lead)+":"+last,
                "edge:"+String.join("/",tags.subList(Math.max(0,n-3),n)),
                "pairTag:"+(n>1?"['"+role(prev)+"']":"[]")+":"+last,
                "nearVerb:"+bool(lead)+":"+form(last)+":"+end);
        if(j>=0){
            List<String> shape=new ArrayList<>();
            int core=0;
            String content="";
            boolean verb=false;
            for(int i=j+1;i<n;i++){
                String word=words[i];
                if(d.in("polite",word) || one(word,"еще вот теперь"))continue;
                shape.add(tags.get(i));
                if(one(word,"нам пока"))continue;
                content=word;core++;
                verb|=tags.get(i).equals("verb");
            }
            if(core>0)s+=sum("attached:"+last+":"+bool(verb),"coreRole:"+Math.min(3,core)+":"+role(content),
                    "coreLast:"+Math.min(3,core)+":"+content);
            String key=String.join("/",shape.subList(Math.max(0,shape.size()-3),shape.size()));
            s+=sum("tailShape:"+words[j]+":"+key,"tailShape:"+shape.size()+":"+key,
                    "lastRole:"+Math.min(4,n-j-1)+":"+last,"term:"+words[j]+":"+words[j+1]+":"+last,
                    "trailing:"+words[j]+":"+role(last)+":"+suffix(last,3));
        }
        return s;
    }
}
