package dev.univ.nyanplay;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

// Plain data from the same frozen checkpoint as the two ONNX graphs.
final class VoiceNluData {
    final List<String> targets=new ArrayList<>();
    final List<String[]> values=new ArrayList<>();
    final Map<String,String[]> labels=new HashMap<>();
    private final Map<String,Integer> vocab=new HashMap<>();
    private final Map<String,Double> thresholds=new HashMap<>();
    private final Map<String,Set<String>> terms=new HashMap<>();
    private final Map<String,Map<String,String>> tables=new HashMap<>();
    private final Set<String> actions=new HashSet<>();
    private final String[] features;
    private final double[] weights;

    VoiceNluData(File dir) throws IOException {
        try(BufferedReader reader=Files.newBufferedReader(new File(dir,"nlu.tsv").toPath(),StandardCharsets.UTF_8)){
            String header=reader.readLine();
            if(header==null || !header.startsWith("v28\t"))throw new IOException("Unknown NLU table");
            features=new String[Integer.parseInt(header.substring(4))];
            weights=new double[features.length];
            int i=0;
            String line;
            while((line=reader.readLine())!=null) {
                int first=line.indexOf('\t'), second=line.indexOf('\t',first+1);
                if(second<0)throw new IOException("Invalid NLU record");
                String key=line.substring(first+1,second), value=line.substring(second+1);
                switch(line.substring(0,first)){
                    case "word": vocab.put(key,Integer.valueOf(value));break;
                    case "weight":
                        if(i>=features.length || (i>0 && features[i-1].compareTo(key)>=0))
                            throw new IOException("Invalid endpoint table");
                        features[i]=key;
                        weights[i++]=Double.parseDouble(value);
                        break;
                    case "threshold": thresholds.put(key,Double.valueOf(value));break;
                    case "domain":
                        targets.add(key);
                        String[] domain=value.split("\t",-1);
                        values.add(domain);
                        for(String v:domain)actions.add(code(key,v));
                        break;
                    case "labels": labels.put(key,value.split("\t",-1));break;
                    case "set": terms.put(key,new HashSet<>(Arrays.asList(value.split("\t",-1))));break;
                    default:
                        String name=line.substring(0,first);
                        tables.computeIfAbsent(name,k->new HashMap<>()).put(key,value);
                }
            }
            if(i!=features.length || targets.isEmpty() || !vocab.containsKey("[CLS]") ||
                    !vocab.containsKey("[SEP]") || !vocab.containsKey("[UNK]") ||
                    !labels.containsKey("signs") || !thresholds.containsKey("fragment"))
                throw new IOException("Incomplete NLU table");
        }
    }

    static String code(String key,String value){return value.isEmpty()?key:key+":"+value;}
    static int maxLevel(String zone){return "rear_left".equals(zone)||"rear_right".equals(zone)?2:3;}
    int targetIndex(String code){
        int split=code.lastIndexOf(':');
        return targets.indexOf(split<0?code:code.substring(0,split));
    }
    boolean allowed(String action){return actions.contains(action);}
    boolean in(String name,String word){return terms.get(name).contains(word);}
    String get(String table,String word){return tables.get(table).getOrDefault(word,"");}
    double cut(String name){return thresholds.get(name);}
    double weight(String key){
        int i=Arrays.binarySearch(features,key);
        return i<0?0:weights[i];
    }

    // BertPreTokenizer splits punctuation even inside decimal amounts and percentages.
    private static boolean punctuation(char c) {
        if(c<128)return !Character.isLetterOrDigit(c);
        int type=Character.getType(c);
        return type==Character.CONNECTOR_PUNCTUATION || type==Character.DASH_PUNCTUATION ||
                type==Character.START_PUNCTUATION || type==Character.END_PUNCTUATION ||
                type==Character.INITIAL_QUOTE_PUNCTUATION || type==Character.FINAL_QUOTE_PUNCTUATION ||
                type==Character.OTHER_PUNCTUATION;
    }

    private int wordPiece(String part,long[] ids,int count){
        int index=0, start=count;
        boolean unknown=part.length()>(int)cut("chars");
        while(index<part.length() && !unknown){
            int end=part.length();
            Integer id=null;
            while(end>index){
                id=vocab.get((index==0?"":"##")+part.substring(index,end));
                if(id!=null)break;
                end--;
            }
            if(id==null)unknown=true;
            else{
                if(count>=ids.length-1)return -1;
                ids[count++]=id;
                index=end;
            }
        }
        if(!unknown)return count;
        if(start>=ids.length-1)return -1;
        ids[start]=vocab.get("[UNK]");
        return start+1;
    }

    long[] encode(String[] words,int[] starts){
        long[] ids=new long[(int)cut("limit")];
        ids[0]=vocab.get("[CLS]");
        int count=1;
        for(int wordIndex=0;wordIndex<words.length;wordIndex++){
            String word=words[wordIndex];
            starts[wordIndex]=count;
            for(int i=0;i<word.length();){
                int end=i+1;
                if(!punctuation(word.charAt(i)))
                    while(end<word.length() && !punctuation(word.charAt(end)))end++;
                count=wordPiece(word.substring(i,end),ids,count);
                if(count<0)return null; // Never truncate the tail of a compound command.
                i=end;
            }
        }
        ids[count++]=vocab.get("[SEP]");
        return Arrays.copyOf(ids,count);
    }
}
