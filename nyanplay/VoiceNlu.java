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
    private static final String DRIVER_ONLY="!Вентиляция кресла есть только у водителя";
    private final VoiceNluData d;
    private final VoiceNluModel model;
    private VoiceNluQuestion pending;
    private boolean repeated,closed;

    VoiceNlu(File dir) throws IOException,OrtException {
        this(dir,dir,new File(dir,"shared.onnx"));
    }

    VoiceNlu(File base,File graphs,File shared) throws IOException,OrtException {
        d=new VoiceNluData(base);
        model=new VoiceNluModel(base,graphs,shared,d);
    }

    private boolean skipped;
    boolean skipped(){return skipped;}
    void reset(){pending=null;repeated=false;skipped=false;}

    String[] choices(){return pending==null?new String[0]:pending.choices();}
    String pendingTarget(){
        if(pending==null)return "";
        if(pending.kind.equals("profile"))return "recall";
        return pending.kind.equals("confirm")?pending.value:pending.kind;
    }

    // Called only by the session worker, after it has closed the current input turn.
    String select(int index){
        List<String> codes=pending==null?null:pending.select(index);
        reset();
        return codes!=null && valid(codes)?String.join(" ",codes):"cancel";
    }

    @Override public void close(){
        if(closed)return;
        closed=true;
        reset();
        try{model.close();}
        catch(OrtException failure){throw new IllegalStateException("Closing voice decoder",failure);}
    }

    String accept(String text) throws OrtException {
        boolean reply=pending!=null;
        String packet=decode(text);
        if(reply || text==null || packet.startsWith("?") || packet.equals("cancel"))return packet;
        boolean accepted=!packet.isEmpty() && !packet.startsWith("!");
        if(packet.contains("window:") && !respectsWindowExclusions(text,packet))return "";
        String[] parts=clauses(text);
        // Usually one inference suffices. A shorter packet can hide two
        // opposing requests for the same control collapsed into one slot.
        if(parts.length<2 || accepted && parts.length<=packet.split(" ").length)return packet;
        VoiceNluWords whole=new VoiceNluWords(d,text);
        if(whole.quoted || whole.question || whole.cancel() || whole.conversation() || whole.unfinished() ||
                whole.has("не или ни кроме без если только вместо чтобы после пока сначала когда через перед") || text.contains("…"))return packet;
        if(d.encode(whole.words,new int[whole.words.length])==null)return packet;
        return recover(parts,packet,accepted);
    }

    private boolean respectsWindowExclusions(String text,String packet){
        VoiceNluWords w=new VoiceNluWords(d,text);
        if(!w.has("кроме без"))return true;
        int selected=0;
        for(String code:packet.split(" "))if(code.startsWith("window:"))selected|=region(code.split(":")[1]);
        for(int i=0;i<w.words.length;i++){
            if(!one(w.words[i],"кроме без"))continue;
            int excluded=ALL;
            for(int j=i+1;j<w.words.length && !w.join(w.words[j]);j++){
                int area=region(d.get("tag",w.words[j]));
                if(area!=0)excluded&=area;
            }
            if(excluded==0 || (selected&excluded)!=0)return false;
        }
        return true;
    }

    private static String[] clauses(String raw){
        return raw.split("(?iu)(?:,(?![0-9])|;)\\s*(?:и\\s+)?|\\s+и(?:\\s+потом|\\s+затем)?\\s+|\\s+(?:потом|затем)\\s+",-1);
    }

    // Never invent a verb for an omitted object, or let an answer to a skipped
    // question become the next command. Each surviving clause must pass v33.
    private String recover(String[] parts,String rejected,boolean accepted)throws OrtException{
        List<String> codes=new ArrayList<>();
        Set<String> missing=new HashSet<>();
        boolean omitted=false;
        for(String part:parts){
            VoiceNluWords w=new VoiceNluWords(d,part);
            if(w.text.isEmpty() || w.conversation() || w.unfinished() || w.cancel())return rejected;
            int start=0;
            while(start<w.words.length && d.in("polite",w.words[start]))start++;
            if(start==w.words.length)return rejected;
            String verb=w.words[start];
            if(w.writeRequest()){
                if(!profileWrite(w,start))return rejected;
                // Recalling a slot after skipping a save could move to its old position.
                missing.add("recall");
                omitted=true;
                continue;
            }
            if(!d.in("start",verb) && !d.in("stop",verb) && !d.in("open",verb) && !d.in("close",verb) &&
                    !one(d.get("tag",verb),"on off warm set") &&
                    !one(verb,"подними опусти вызови загрузи выбери скажи покажи поставь сделай"))return rejected;
            String result;
            try{
                result=decode(part);
                if(result.startsWith("?")){
                    String target=pendingTarget();
                    if(!target.equals("window") && !target.equals("seat") && !target.equals("recall"))return rejected;
                    missing.add(target);
                    omitted=true;
                    continue;
                }
            }finally{reset();}
            if(result.equals(DRIVER_ONLY)){omitted=true;continue;}
            if(result.isEmpty() || result.startsWith("!") || result.equals("cancel"))return rejected;
            if(result.contains("window:") && !respectsWindowExclusions(part,result))return rejected;
            for(String code:result.split(" "))if(!code.startsWith("trunk:"))codes.add(code);
        }
        codes.removeIf(code->missing.contains(code.split(":")[0]));
        List<String> kept=VoiceNluPlan.independent(codes);
        if(accepted){
            // Rechecking a successful prediction can only remove actions.
            List<String> original=Arrays.asList(rejected.split(" "));
            kept.retainAll(original);
            if(!omitted && kept.size()==codes.size())return rejected;
            skipped=kept.size()<original.size() || omitted;
            return String.join(" ",kept);
        }
        if(kept.isEmpty())return rejected;
        // A low-confidence whole prediction alone is not permission to execute its fragments.
        boolean conflict=kept.size()!=codes.size();
        if(!omitted && !conflict && !containsTarget(codes,"roof") && !codes.stream().allMatch(c->c.startsWith("status:")))
            return rejected;
        skipped=omitted || conflict && new HashSet<>(codes).size()>kept.size();
        return String.join(" ",kept);
    }

    private boolean profileWrite(VoiceNluWords words,int start){
        if(!d.in("write",words.words[start]))return false;
        boolean profile=false;
        for(int i=start+1;i<words.words.length;i++){
            String word=words.words[i];
            if(one(word,"профиль профил память ячейку"))profile=true;
            else if(!d.in("polite",word) && d.get("profile",word).isEmpty() &&
                    !one(word,"в кресла сиденья водителя номер положение текущее новый"))return false;
        }
        return profile;
    }

    private String decode(String text) throws OrtException {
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
                if(previous.kind.equals("rear_heat") && !words.question &&
                        (words.text.equals("кресла") || words.text.equals("кресло") || words.text.equals("сиденья") ||
                                words.text.equals("сиденье")))return ask("rear",previous.value,REAR);
                if(previous.kind.equals("confirm") && previous.value.startsWith("ventilation:") &&
                        words.otherVentilation(true))return DRIVER_ONLY;
                VoiceNluModel.Prediction p=model.infer(words.words,false);
                if(p!=null){
                    if(p.cancelled() || p.answer.key.equals("cancel"))return "cancel";
                    codes=previous.resolve(words,d,p.answer(previous.kind.equals("wheel_seat")?"seat":previous.kind));
                }
            }
            if(codes!=null && valid(codes))return String.join(" ",codes);
            if(!retry)return "";
            repeated=true;
            pending=previous;
            return "?"+previous.prompt();
        }
        if(words.has("багажник") && !words.question && !text.contains("…")){
            words=withoutTrunk(words,text);
            if(words.text.isEmpty())return "cancel";
        }
        if(words.text.isEmpty() || words.conversation() || words.unfinished() || words.closingDisplay())return "";
        if(words.otherVentilation(false))return DRIVER_ONLY;
        if(!words.question){
            // The ASR can turn a statement ending in «уже включён» into an imperative.
            if(words.words.length==4 && words.phrase("руля уже включи") &&
                    d.get("tag",words.words[0]).equals("heat"))return ask("confirm","wheel:on",ALL);
            String joint=words.wheelSeat();
            if(!joint.isEmpty())return ask("wheel_seat",joint,ALL);
            // ASR may lose the plural ending of «сидений». One seat on a
            // named side still needs a row, a damaged noun is not a zone.
            if(words.words.length==4 && d.get("tag",words.words[1]).equals("heat") &&
                    one(words.words[3],"слева справа")){
                String mode=d.get("tag",words.words[0]);
                String noun=words.words[2];
                if(one(mode,"on off") && d.get("tag",noun).equals("seat"))
                    return ask("seat",mode,region(d.get("tag",words.words[3])));
                if(noun.startsWith("сиден") && !d.get("tag",noun).equals("seats"))return "";
            }
            words=words.comfort();
            if(words==null)return "";
        }
        // Ambiguous requests from the cabin review. Never select a device
        // implicitly or ask about just one part of a longer command.
        if(words.words.length==3 && !words.question){
            String mode=d.get("tag",words.words[0]);
            if(one(mode,"on off")){
                if(words.phrase("автоматический режим"))return ask("confirm","auto:"+mode,ALL);
                if(d.get("tag",words.words[1]).equals("heat") && one(words.words[2],"заднего сзади"))
                    return ask("rear_heat",mode,REAR);
            }
        }
        if(words.fragment())return "";
        VoiceNluDecoder turn=new VoiceNluDecoder(model,this::valid);
        String packet=request(words,turn,text.indexOf('?')>=0 || text.indexOf('…')>=0);
        if(packet.isEmpty() || packet.startsWith("?") || packet.equals("cancel"))return packet;
        List<String> codes=Arrays.asList(packet.split(" "));
        VoiceNluWords source=words;
        VoiceNluModel.Prediction prior=turn.original;
        return turn.accept(codes,()->prior.direct() && prior.actions.size()==codes.size() && prior.actions.containsAll(codes) &&
                prior.complete(source,codes) && covers(source,codes))?packet:"";
    }

    private String request(VoiceNluWords original,VoiceNluDecoder turn,boolean punctuated) throws OrtException {
        VoiceNluWords.Wing wing=original.spoiler();
        if(wing==null)return "";
        boolean spoiler=wing!=VoiceNluWords.Wing.NONE;
        VoiceNluWords w=spoiler?new VoiceNluWords(d,wing.phrase):original;
        VoiceNluWords seats=w.seatSide();
        int side=seats==w?0:w.has("справа правых")?RIGHT:LEFT;
        VoiceNluWords air=side==0?w.switches():seats;
        if(air==null)return "";
        if(air!=w && air.closingDisplay())return "";
        String intake=air==w || !air.has("рециркуляцию")?"":air.phrase("выключи рециркуляцию")?"recirc:off":"recirc:on";
        w=air.cabin();
        if(w==null)return "";
        boolean paired=air!=w && (air.phrase("и за ним") || air.phrase("и за ней"));
        boolean setpoint=air!=w && w.phrase("включи климат и поставь");
        if(w.invalidComfortRequest())return "";
        w=w.seatLevel();
        String display=w.display(),trend=w.trend();
        String normalized=w.text;
        if(!display.isEmpty())normalized=display.equals("camera")?"включи круговой обзор":"включи кар плей";
        else if(!trend.isEmpty())normalized="сделай на один градус "+(trend.equals("warmer")?"теплее":"прохладнее");
        VoiceNluModel.Prediction p=turn.open(w,normalized,punctuated);
        if(p==null)return "";
        if(p.cancelled())return "cancel";
        List<String> codes=turn.actions();
        if((paired || side!=0) && !pairedPlaces(w,codes,side))return "";
        if(setpoint && !setpointMatches(air,codes))return "";
        if(spoiler){
            if(!codes.contains(wing.command) || wing.single!=(codes.size()==1) ||
                    !turn.direct() || !p.window.key.equals("previous"))return "";
        }else if(containsTarget(codes,"spoiler"))return "";
        if(p.intent.key.equals("write") && p.intent.probability>=d.cut("act_threshold") || w.has("или"))return "";
        if(original.question && !original.term("start") && !original.term("stop") && !original.term("open") &&
                !original.term("close") && !original.has("можно можешь") &&
                !codes.contains("status:engine") && !codes.contains("status:range"))return "";

        String boot=trunkSuggestion(w);
        if(boot!=null)return w.question?"":ask("confirm",boot,ALL);
        if(w.has("багажник") && (w.question || w.has("открою закрою открыл закрыл едет ходу")))return "";
        String ventilation=w.ventilationQuestion();
        if(!ventilation.isEmpty())return ask("confirm","ventilation:"+ventilation,ALL);
        String scoped=spoiler?null:scopedWindow(w,p);
        if(scoped!=null)return scoped;
        if(p.window.probability<d.cut("direct") || p.window.key.equals("reject"))return "";
        String kind="",value="";
        boolean portion=!p.window.key.equals("previous");
        if(portion){
            if(p.percent.probability<d.cut("operation") || codes.size()>1 ||
                    one(p.intent.key,"mention unsupported recall") && p.intent.probability>=d.cut("act_threshold") ||
                    turn.direct() && !codes.get(0).startsWith("window:"))return "";
            value=p.percent.key;
            if(p.window.key.equals("ask"))kind="window";
            else codes=Collections.singletonList("window:"+p.window.key+":"+value);
        }else if(p.asks()){
            kind=p.route.key;
            value=p.value.key;
        }else if(!turn.direct()){
            if(!display.isEmpty() && codes.equals(Collections.singletonList(display)) && w.term("start")
                    && p.route.key.equals("direct") && p.intent.key.equals("execute")
                    && p.route.probability>=.5 && p.intent.probability>=.5)return ask("confirm",display,ALL);
            return "";
        }

        // Decimal temperatures must survive inference exactly, including the
        // magnitude in a follow-up question about warmer vs cooler.
        if(w.text.indexOf('.')>=0)for(String n:w.words){
            if(n.indexOf('.')<0)continue;
            if(kind.equals("temp") && value.equals(n))continue;
            if(!kind.isEmpty() || !codes.contains("climate:"+n) &&
                    !codes.contains("delta:"+n) && !codes.contains("delta:-"+n))return "";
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
        if((kind.isEmpty()?codes!=null && codes.size()==1 && codes.get(0).endsWith(":off"):value.equals("off")) &&
                w.has("запускай запусти") && w.tag("heat") && !w.tag("off"))return "";
        if(!kind.isEmpty()){
            if(w.has("и затем потом плюс") || !compatibleQuestion(w,kind,value))return "";
            String direction=one(kind,"seat front rear")?"seat":kind;
            if(direction.equals("seat") && !value.equals("off") && offOnly(w))return "";
            if(!model.consistent(w,Collections.singletonList(direction+":"+value)))return "";
            if(direction.equals("seat") && value.equals("on") && !w.lightSetting().isEmpty())value="1";
            if(kind.equals("seat") && !w.term("fan") && !w.term("climate") && w.has("мне") && !w.tag("rear front passenger left right") &&
                    !w.has("одно один одного какое")){
                List<String> driver=packet(false,region("driver"),value,d);
                if(driver!=null && valid(driver))return String.join(" ",driver);
            }
            return ask(kind,value,scope);
        }
        if(codes==null || !valid(codes) || !p.complete(w,codes) || !covers(w,codes))return "";
        if(!display.isEmpty() && !codes.equals(Collections.singletonList(display)))return "";
        if(!intake.isEmpty() && (!codes.contains(intake) || codes.size()==1 && air.has("и")))return "";
        if(!turn.consistent(w,codes))return "";
        if(containsTarget(codes,"seat") || containsTarget(codes,"ventilation")){
            if(!w.has("до") && w.has("уменьши снизь прибавь убавь повысь увеличь понизь") &&
                    !containsTarget(codes,"fan_delta") && !containsTarget(codes,"delta"))return "";
            String setting=w.lightSetting();
            if(!setting.isEmpty()){
                if(containsTarget(codes,"seat") && containsTarget(codes,"ventilation"))return "";
                // Only repair a missing low level. If the model already bound
                // it to a seat, preserve the other occupants' validated slots.
                if(setting.equals("1")){
                    for(String code:codes)
                        if(code.startsWith("seat:") && code.endsWith(":1"))return String.join(" ",codes);
                    if(w.tag("max"))return "";
                }
                List<String> low=new ArrayList<>();
                for(String code:codes){
                    if(code.startsWith("wheel:") && setting.equals("1")){low.add(code);continue;}
                    if(!code.startsWith("seat:") && !code.startsWith("ventilation:"))continue;
                    if(code.endsWith(":on"))low.add(code.substring(0,code.length()-2)+"1");
                    else if(code.endsWith(":1"))low.add(code);
                }
                if(!low.isEmpty()){
                    if(low.size()!=codes.size() || !valid(low))return "";
                    if(setting.equals("confirm"))return ask("confirm",String.join(" ",low),ALL);
                    codes=low;
                }
            }
        }
        return String.join(" ",codes);
    }

    private boolean pairedPlaces(VoiceNluWords w,List<String> codes,int side){
        int seats=0,windows=0;
        String level=null;
        for(String code:codes){
            if(code.startsWith("seat:")){
                String[] parts=code.split(":");
                seats|=region(parts[1]);
                if(side!=0 && level!=null && !level.equals(parts[2]))return false;
                level=parts[2];
            }
            if(code.startsWith("window:"))windows|=region(code.split(":")[1]);
        }
        if(side!=0)return seats==side;
        int expected=w.phrase("за пассажиром")?RIGHT:LEFT;
        return seats==expected || windows==expected;
    }

    private boolean setpointMatches(VoiceNluWords w,List<String> codes){
        int start=w.list.indexOf("климат")+2;
        String requested=w.temperature(start);
        if(!codes.contains("hvac:on") || !codes.contains("climate:"+requested))return false;
        // A second temperature must not silently replace the first one.
        // Levels of a named fan, seat or window are independent parameters.
        for(int i=start+1;i<w.words.length;i++){
            if(!w.join(w.words[i]))continue;
            boolean number=false,control=false;
            for(int j=i+1;j<w.words.length && !w.join(w.words[j]);j++){
                String word=w.words[j];
                control|=d.in("fan",word) || d.in("window",word) || !d.get("object",word).isEmpty() ||
                        one(d.get("tag",word),"heat seat seats");
                number|=!w.temperature(j).isEmpty();
            }
            if(number && !control)return false;
        }
        return true;
    }

    // A row or side in the singular never authorises choosing one window.
    // Narrow the question even when the network picked an arbitrary point
    // inside that row. Require the complete, scoped window vocabulary.
    private String scopedWindow(VoiceNluWords w,VoiceNluModel.Prediction p) throws OrtException {
        if(!w.term("window") || w.term("open")==w.term("close") ||
                w.tag("driver passenger") || w.has("и а потом затем или") || p.intent.key.equals("write"))return null;
        int area=0;
        boolean numeric=false;
        for(String word:w.words){
            numeric|=!word.equals("одно") && !d.get("amount",word).isEmpty() || word.startsWith("процент") ||
                    word.equals("%") || Character.isDigit(word.charAt(0));
            int axis=region(d.get("axis",word));
            if(axis!=0)area|=axis;
            else if(!d.in("window",word) && !d.in("polite",word) && !d.in("open",word) && !d.in("close",word) &&
                    !one(word,"можно можешь одно оба обе только на до самого конца целиком упора полностью половину наполовину четверть четверти середины процентов процент процента %") &&
                    d.get("amount",word).isEmpty() && !Character.isDigit(word.charAt(0)))return null;
        }
        if(Integer.bitCount(area)!=2)return null;
        boolean both=w.term("plural") && !w.has("одно");
        if(both && area!=LEFT && area!=RIGHT)return null;
        String value=w.term("open")?"100":"0";
        List<String> amounts=percentages(w);
        if(numeric && amounts.isEmpty())return "";
        if(!amounts.isEmpty()){
            if(w.term("close") || amounts.size()!=1 || amounts.get(0).equals("0"))return "";
            value=amounts.get(0);
        }
        if(!compatibleQuestion(w,"window",value) || !model.consistent(w,Collections.singletonList("window:"+value)))return "";
        if(both){
            List<String> pair=packet(true,area,value,d);
            return pair!=null && valid(pair)?String.join(" ",pair):"";
        }
        return ask("window",value,area);
    }

    private List<String> percentages(VoiceNluWords w){
        List<String> values=new ArrayList<>();
        // "Климат на 22 и окно на 50 процентов" contains one percentage.
        // A trailing unit may be shared by windows, never by a different control.
        boolean otherControl=false;
        for(int i=0;i<w.words.length;i++){
            String word=w.words[i], next=i+1<w.words.length?w.words[i+1]:"";
            if(w.join(word) || d.in("window",word))otherControl=false;
            else if(d.in("climate",word) || d.in("fan",word) || one(d.get("tag",word),"heat warm seat seats"))
                otherControl=true;
            if(one(word,"четверть четвертинку"))values.add("25");
            else if(one(word,"половину наполовину середины половины"))values.add("50");
            else if(one(word,"две три 2 3") && next.equals("четверти")){
                values.add(one(word,"две 2")?"50":"75");i++;
            }
            else if(word.endsWith("%") && word.length()>1)values.add(word.substring(0,word.length()-1));
            else{
                String pair=d.get("amount",word+" "+next);
                boolean mixed=!pair.isEmpty() && !pair.equals("0.25");
                boolean afterOn=i>0 && w.words[i-1].equals("на");
                String n=mixed?pair:d.get("amount",word);
                if(n.isEmpty() && !Character.isDigit(word.charAt(0)))continue;
                if(mixed){i++;next=i+1<w.words.length?w.words[i+1]:"";}
                if(!next.startsWith("процент") && !next.equals("%") &&
                        !(afterOn && (!otherControl && w.has("процентов") || w.term("window") && !w.term("climate") &&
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
            case "profile":return value.equals("-") && w.profileSlot(false,false)!=null;
            case "temp":return d.allowed("delta:"+value) && !value.startsWith("-") && w.term("climate");
            case "glass":return one(value,"on off") && w.starts("стекл");
            case "rear":case "front":case "seat":
                return (one(value,"on off max 1 2") || kind.equals("front") && value.equals("3")) &&
                        w.tag("seat seats") && w.tag("heat warm");
            default:return false;
        }
    }

    private String ask(String kind,String value,int scope){
        pending=new VoiceNluQuestion(kind,value,scope,d);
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

    // v33 rejects mixed trunk plans. Decode the remaining request as a whole,
    // preserving conflict checks, clarification and the original cancellation rules.
    private VoiceNluWords withoutTrunk(VoiceNluWords original,String raw){
        String[] parts=clauses(raw);
        if(parts.length<2)return original;
        List<String> rest=new ArrayList<>();
        boolean removed=false;
        for(String part:parts){
            VoiceNluWords clause=new VoiceNluWords(d,part);
            if(clause.text.isEmpty())continue;
            List<String> pair=withoutPoliteWords(clause);
            if(pair.size()==2 && pair.contains("багажник") &&
                    (pair.contains("открой") || pair.contains("закрой")))removed=true;
            else rest.add(clause.text);
        }
        return removed?new VoiceNluWords(d,String.join(" и ",rest)):original;
    }

    private List<String> withoutPoliteWords(VoiceNluWords w){
        List<String> parts=new ArrayList<>();
        for(String word:w.words)if(!d.in("polite",word))parts.add(word);
        return parts;
    }

    private String trunkSuggestion(VoiceNluWords w){
        if(w.has("открою закрою открыл закрыл"))return null;
        List<String> parts=withoutPoliteWords(w);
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
        for(String code:codes)if(!d.allowed(code))return false;
        return VoiceNluPlan.compatible(codes);
    }

    private static boolean containsTarget(List<String> codes,String target){
        for(String code:codes)if(code.startsWith(target+":"))return true;
        return false;
    }

    // When the whole packet addresses just one family, each named row or
    // side must be represented. "Сзади ... правое, а левое ..." keeps the row.
    private boolean coversAxes(VoiceNluWords w,int selected){
        if(w.has("кроме без"))return true;
        int rows=0,sides=0,previous=0;
        for(String word:w.words){
            int axis=region(d.get("axis",word));
            if(axis==0){previous=0;continue;}
            if((axis&selected)==0)return false;
            if(Integer.bitCount(axis&previous)==1 && (axis&previous&selected)==0)return false;
            previous=axis;
            if(axis==REAR || axis==FRONT)rows|=axis;
            else sides|=axis;
        }
        if(w.phrase("стороны водителя") && (selected&LEFT)==0 ||
                w.phrase("стороны пассажира") && (selected&RIGHT)==0)return false;
        return rows==0 || sides!=ALL || (selected&~rows)==0 || w.tag("driver passenger me") || w.has("за");
    }

    private int occupant(VoiceNluWords w,int end){
        String tag=d.get("tag",w.words[end]);
        if(end>0 && w.words[end-1].equals("за"))tag=d.get("pair","за "+w.words[end]);
        int mask=region(tag);
        return Integer.bitCount(mask)==1?mask:0;
    }

    // Both occupants share the heating request in "мне и пассажиру обогрев"
    // and the level in "водителю и за пассажиром на два".
    private boolean sharedSeatLevel(VoiceNluWords w,List<String> codes,int actual,boolean onlySeats){
        for(int i=1;i+2<w.words.length;i++){
            if(!w.words[i].equals("и"))continue;
            int end=i+(w.words[i+1].equals("за")?2:1);
            if(end+1>=w.words.length)continue;
            int left=occupant(w,i-1),right=occupant(w,end);
            if(left==0 || right==0)continue;
            int missing=left|right;
            if(one(d.get("tag",w.words[end+1]),"heat warm") && (actual&missing)!=missing)return false;
            if(!onlySeats || end+2>=w.words.length || !w.words[end+1].equals("на"))continue;
            String level=d.get("tag",w.words[end+2]);
            if(!one(level,"1 2 3"))continue;
            for(String code:codes){
                String[] parts=code.split(":");
                if(parts[2].equals(level))missing&=~region(parts[1]);
            }
            if(missing!=0)return false;
        }
        return true;
    }

    private boolean seatCoverage(VoiceNluWords w,List<String> codes,boolean onlySeats){
        int actual=0;
        String level="";
        boolean same=true;
        for(String code:codes)if(code.startsWith("seat:")){
            String[] parts=code.split(":");
            actual|=region(parts[1]);
            if(!level.isEmpty() && !level.equals(parts[2]))same=false;
            level=parts[2];
        }
        if(!sharedSeatLevel(w,codes,actual,onlySeats))return false;
        if(onlySeats){
            if(!coversAxes(w,actual))return false;
            if((w.has("оба обе обоих обоим") || w.phrase("два кресла") || w.phrase("два сиденья") ||
                    w.phrase("нам с пассажиром")) && Integer.bitCount(actual)<2)return false;
            if(w.tag("seats") && !w.tag("front_pair rear_pair front rear") && !w.has("кроме без")){
                if(w.has("слева левые левых") && (actual&LEFT)!=LEFT ||
                        w.has("справа правые правых") && (actual&RIGHT)!=RIGHT)return false;
            }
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

    private boolean offOnly(VoiceNluWords w){
        return (w.tag("off") && !w.tag("warm") || w.phrase("закончи греть")) && !w.tag("on set") && !w.has("но а");
    }

    private boolean heatCoverage(VoiceNluWords w,List<String> codes){
        if(offOnly(w)){
            for(String code:codes)if(code.endsWith(":on") && one(code.split(":")[0],"wheel seat windshield rear_glass ventilation"))return false;
        }
        if(w.tag("off")){
            boolean seatOff=false;
            for(String code:codes)if(code.startsWith("seat:") && code.endsWith(":off"))seatOff=true;
            for(String code:codes){
                if(code.endsWith(":off") || code.endsWith(":on"))continue;
                String key=code.split(":")[0];
                // "выключи у пассажира, а мне на 2" has independent levels.
                // "выключи подогрев водителя и пассажира на 2" shares one verb.
                if(key.equals("seat") && seatOff && (!w.has("и") || !offOnly(w)))continue;
                if(one(key,"seat ventilation climate fan") && w.switchedOff(key,codes.size()==1 && offOnly(w)))return false;
            }
        }
        if(!w.tag("heat warm") || !w.starts("лобов","ветров") || !w.starts("задн") ||
                w.has("окно окна кресло сиденье обдув") || w.starts("обдув"))return true;
        if(!containsTarget(codes,"windshield") || !containsTarget(codes,"rear_glass"))return false;
        if(w.tag("off") && !w.tag("warm") && !w.has("включи включай вруби") &&
                (codes.contains("windshield:on") || codes.contains("rear_glass:on")))return false;
        return true;
    }

    // A row or side cannot identify one pane. In a compound the owner of a
    // different action (e.g. "моё кресло") must not resolve this ambiguity.
    private boolean windowCoverage(VoiceNluWords w,List<String> codes,boolean onlyWindows){
        int selected=0,seats=0,full=0;
        for(String code:codes){
            if(code.startsWith("window:")){
                int mask=region(code.split(":")[1]);
                selected|=mask;
                if(code.endsWith(":0") || code.endsWith(":100"))full|=mask;
            }
            if(code.startsWith("seat:"))seats|=region(code.split(":")[1]);
        }
        if(onlyWindows){
            if(!coversAxes(w,selected))return false;
            int owner=0;
            for(int i=0;i<w.words.length;i++){
                if(w.join(w.words[i]))owner=0;
                int current=occupant(w,i);
                if(current!=0)owner=current;
                if(i>0){
                    int named=region(d.get("axis",w.words[i]))&region(d.get("axis",w.words[i-1]));
                    if(Integer.bitCount(named)==1)owner=named;
                }
                if(!w.words[i].equals("полностью"))continue;
                for(int j=i+1;owner==0 && j<w.words.length && !w.join(w.words[j]);j++){
                    owner=occupant(w,j);
                    if(owner==0 && !d.in("window",w.words[j]))break;
                }
                if(owner!=0 && (owner&full)==0)return false;
            }
        }
        // "Пассажиру подогрей сиденье и закрой ему окно" binds both to one seat.
        boolean samePassenger=selected==seats && Integer.bitCount(seats)==1 && seats!=region("driver");
        for(int start=0;start<w.words.length;){
            int axis=0,i=start;
            boolean pane=false,glass=false,motion=false,plural=false,single=false,owner=false,self=false,them=false;
            for(;i<w.words.length && !w.join(w.words[i]);i++){
                String word=w.words[i];
                axis|=region(d.get("axis",word));
                pane|=d.get("object",word).equals("window");
                glass|=d.in("window",word);
                motion|=d.in("open",word) || d.in("close",word);
                plural|=d.in("plural",word);
                single|=word.equals("одно");
                owner|=one(d.get("tag",word),"driver passenger") || samePassenger && one(word,"ему ей");
                self|=one(word,"мне моей");
                them|=word.equals("им");
                if(glass && owner && word.equals("мне") && seats!=0 && (seats&region("driver"))==0){
                    int next=i+1;
                    if(next<w.words.length && one(d.get("tag",w.words[next]),"set on off"))next++;
                    if(next<w.words.length && one(d.get("tag",w.words[next]),"heat warm"))return false;
                }
                if(i>start && w.words[i-1].equals("за")){
                    String pair=d.get("pair","за "+word);
                    if(one(pair,"rear_left rear_right") && (selected&region(pair))!=0)owner=true;
                }
            }
            start=i+1;
            if(them && plural && seats!=0 && selected!=seats)return false;
            // "Нагрев на заднее стекло" is a different control.
            if(owner || !(pane || glass && motion))continue;
            if(axis==0 && !self && (single || !plural))return false;
            if(Integer.bitCount(axis)==2 && (single || !plural || (selected&axis)!=axis))return false;
        }
        return true;
    }

    private boolean covers(VoiceNluWords w,List<String> codes){
        Set<String> names=new HashSet<>();
        for(String code:codes)names.add(code.split(":")[0]);
        if(codes.size()==1 && ((w.term("open") && w.term("close")) || (w.term("start") && w.term("stop"))))return false;
        if(names.contains("ventilation") && w.has("на") && w.has("максимуме минимуме единице единичке двойке тройке уровне делении режиме") &&
                !w.tag("on off set want"))return false;
        if((names.contains("fan") || names.contains("fan_delta")) && w.has("двоих обоим обоих") &&
                !names.contains("seat") && !names.contains("window"))return false;
        // The shade verb list includes generic open/close. Require the actual
        // roof shade as well: noisy "спойлер" was transcribed as "шторы".
        if(names.contains("shade") && (!w.term("shade") ||
                !(w.starts("шторк") || w.has("штора штору шторой зашторь"))))return false;
        if(w.has("крыло") && !names.contains("spoiler"))return false;
        if(w.has("зашторь") && !names.contains("shade") || w.has("авторежим") && !names.contains("auto"))return false;
        // The schema has one status slot. A climate setpoint is independent of it.
        if(w.starts("двигател","мотор","охлаждающ") && !codes.contains("status:engine"))return false;
        if(codes.contains("status:engine") && w.starts("климат") &&
                !w.starts("двигател","мотор","охлаждающ","антифриз"))return false;
        if(names.contains("wheel") && w.starts("приподним","передвин","придвин","опуст","подним") &&
                !w.tag("heat warm") && !w.starts("гре","согре"))return false;
        if(w.starts("запас","бензин","топлив","километр") && !codes.contains("status:range"))return false;
        if(names.contains("rear_glass") && w.has("заднего") &&
                !w.starts("стекл","лобов","ветров"))return false;
        if(names.contains("window")){
            if(codes.size()>1 && !windowCoverage(w,codes,names.size()==1))return false;
            List<String> numbers=percentages(w);
            for(String code:codes)if(code.startsWith("window:"))numbers.remove(code.substring(code.lastIndexOf(':')+1));
            if(!numbers.isEmpty())return false;
            int windows=0,closed=0;
            for(String code:codes)if(code.startsWith("window:")){
                windows++;
                if(code.endsWith(":0"))closed++;
            }
            if(!names.contains("shade") && !names.contains("spoiler") && w.term("close")){
                boolean opening=w.term("open") || w.starts("приоткр");
                if(opening && (closed==0 || closed==windows) || windows>1 && closed==0)return false;
            }
            if(names.size()==1 && (w.term("open") || w.starts("приоткр")) &&
                    !w.term("close") && closed!=0)return false;
            if(names.size()==1 && w.has("оба обе обоих") && windows==1 &&
                    Integer.bitCount(region(codes.get(0).split(":")[1]))<2)return false;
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
        if(names.contains("seat") && !seatCoverage(w,codes,names.size()==1))return false;
        if(!heatCoverage(w,codes))return false;
        if(codes.contains("windshield:on") && codes.contains("direction:feet_glass") && !w.tag("heat warm") &&
                !w.starts("электрообогрев"))return false;
        if(codes.contains("ac:off") && w.tag("on") && !w.tag("off") && w.phrase("без кондиционера"))return false;
        if((w.starts("обдувай","обдуй") && w.starts("стекл","лобов") ||
                w.has("направь перенаправь") && w.term("fan")) &&
                !names.contains("direction") && !names.contains("defog"))return false;
        if(names.contains("climate") && !names.contains("hvac") && !names.contains("auto"))
            for(int i=1;i<w.words.length;i++)
                if(w.climateSwitch(i))return false;
        // A garbled object and lost conjunction can otherwise turn a joint
        // start request into heating plus a setpoint without HVAC power.
        if(names.contains("wheel") && names.contains("climate") && w.starts("рул") &&
                !w.phrase("рулевого колеса")){
            boolean wheel=false;
            for(String word:w.words)wheel|=d.get("object",word).equals("wheel");
            if(!wheel)return false;
        }
        if(!names.contains("fan") && !names.contains("fan_delta") &&
                (w.phrase("сбавь обдув") || w.phrase("прибавь обдув") || w.phrase("усиль обдув") ||
                        w.has("скорость") && w.tag("1 2 3") && w.tag("set")))return false;
        if(names.contains("direction") && !names.contains("fan") && !names.contains("fan_delta") &&
                !names.contains("seat") && !names.contains("ventilation") &&
                w.has("единицу единице единичку единичке двойку двойке тройку тройке четверку четверке пятерку пятерке"))return false;
        if(names.contains("fan_delta") && w.term("fan")){
            int after=w.list.indexOf("до")+1;
            if(after>0 && after<w.words.length && one(d.get("tag",w.words[after]),"1 2 3"))return false;
        }
        if(codes.contains("recirc:off") && (w.phrase("на рециркуляцию") && w.has("переключи переключись") ||
                w.wrongIntake(false)) || codes.contains("recirc:on") && (w.wrongIntake(true) ||
                offOnly(w) && w.has("рециркуляцию")))return false;
        if(codes.contains("hvac:on") && w.has("полградуса") && !w.tag("on") && !w.term("start"))return false;
        if(w.phrase("на градус") && !names.contains("delta"))return false;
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
        if(names.contains("camera") && (!w.starts("камер","обзор") || w.term("cameraOther") ||
                w.has("колесо") || w.has("триста") && !w.has("шестьдесят")))return false;
        if(names.contains("recall")){
            String slot=w.profileSlot(false,codes.size()>1);
            if(slot==null || slot.isEmpty() || !codes.contains("recall:"+slot))return false;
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
