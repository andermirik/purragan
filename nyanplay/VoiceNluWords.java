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
            if(Character.isWhitespace(c) || Character.isSpaceChar(c) ||
                    (!decimal && ".,?!:;…«»\"“”„—–()".indexOf(c)>=0)){
                if(plain.length()>0 && plain.charAt(plain.length()-1)!=' ')plain.append(' ');
            } else plain.append(c);
        }
        quoted=quote;
        question=raw.indexOf('?')>=0;
        text=plain.toString().trim();
        words=text.isEmpty()?new String[0]:text.split(" ");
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
        return term("abort") || has("нет") || phrase("не надо") || phrase("не нужно") ||
                phrase("не трогай") || phrase("без изменений") || phrase("как есть") ||
                text.endsWith("давай потом") || (text.endsWith("хватит") && !term("stop") && !has("топлива бензина километров"));
    }
    boolean unfinished(){
        for(int i=words.length-1;i>=0;i--){
            String w=words[i];
            if(d.in("polite",w))continue;
            if(one(w,"с со у для к за из в на между без до кроме или и а чтобы номер номером"))return true;
            return i>0 && (words[i-1].equals("до") && (d.in("unit",w) || d.get("tag",w).equals("unit")) ||
                    one(words[i-1],"в на") && one(w,"режиме уровне делении"));
        }
        return false;
    }
    boolean writeRequest(){
        if(has("добавь добавляй назначь перенеси внеси отметь") && starts("памят","профил","ячейк"))return true;
        if(starts("перезапиш","удал","переимен","запомн","сохранить","сброс","привяз","перепрограмм") ||
                has("создай создадим заведи заведем добавим запишем сохраним"))return true;
        for(String word:words)if(d.in("write",word) &&
                (!word.equals("назови") || starts("профил","памят","кресл","сиден")))return true;
        return false;
    }
    boolean conversation(){
        if(has("если когда позже завтра") || text.startsWith("потом ") || text.endsWith(" потом"))return true;
        if(starts("омыв","наклейк","дворник","брелок","брелк"))return true;
        if(phrase("надо будет") || phrase("нужно будет") || phrase("будем потом"))return true;
        if((phrase("у тебя") || phrase("у вас")) &&
                has("есть бывает подогревом обогревом греются греется работают работает стоит установлен"))return true;
        if(!term("request") && !tag("warm")){
            if(term("state") || has("поднял подняла опустил опустила открыл открыла закрыл закрыла") || phrase("у него") || phrase("у нее") || phrase("у них"))return true;
            if(has("вроде") && has("прогрелся нагрелся остыл"))return true;
            if(has("на") && has("климате") && has("сейчас уже"))return true;
        }
        if(has("как"))for(int i=list.indexOf("как")+1;i<words.length;i++)if(d.in("infinitive",words[i]))return true;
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
    private String role(String word){
        if(one(word,"и а но потом затем заодно плюс или"))return "join";
        if(d.in("action",word))return "verb";
        String tag=d.get("tag",word);
        return tag.isEmpty()?"other":tag;
    }

    // v22 → v23 → v23/final → v28. The exporter folds the two linear weight
    // vectors together so there is no second text model or per-command file I/O.
    boolean fragment(){
        int n=words.length;
        if(n==0)return true;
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
        return s>=d.cut("fragment");
    }
}
