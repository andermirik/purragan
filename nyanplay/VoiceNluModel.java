package dev.univ.nyanplay;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

// The frozen span graph has the v23 filename for its external data reference.
// Its fourteen outputs and its direction companion are the ones used by v28.
final class VoiceNluModel implements AutoCloseable {
    private final VoiceNluData data;
    private final OrtEnvironment env=OrtEnvironment.getEnvironment();
    private final OrtSession graph, signs;

    VoiceNluModel(File dir,VoiceNluData data) throws OrtException {
        this.data=data;
        try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            options.setIntraOpNumThreads(4);
            options.setInterOpNumThreads(1);
            options.setCPUArenaAllocator(false);
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
            graph=env.createSession(new File(dir,"v23.onnx").getAbsolutePath(),options);
            try {
                options.setIntraOpNumThreads(1);
                signs=env.createSession(new File(dir,"direction.onnx").getAbsolutePath(),options);
            } catch(OrtException | RuntimeException | Error failure){
                try{graph.close();}catch(OrtException cleanup){failure.addSuppressed(cleanup);}
                throw failure;
            }
        }
    }

    @Override public void close() throws OrtException {
        try{graph.close();}finally{signs.close();}
    }

    private static int best(float[] logits){
        int max=0;
        for(int i=0;i<logits.length;i++){
            if(!Float.isFinite(logits[i]))throw new IllegalStateException("Non-finite voice logits");
            if(logits[i]>logits[max])max=i;
        }
        return max;
    }

    private static double logTotal(float[] logits,double temperature){
        double max=logits[best(logits)], sum=0;
        for(float x:logits)sum+=Math.exp((x-max)/temperature);
        return max/temperature+Math.log(sum);
    }

    static final class Label {
        final String key;
        final double probability;
        Label(String[] keys,float[] logits,double temperature){
            int index=best(logits);
            key=keys[index];
            probability=Math.exp(logits[index]/temperature-logTotal(logits,temperature));
        }
    }

    private static float[] vector(OrtSession.Result result,String name) throws OrtException {
        return ((float[][])result.get(name).get().getValue())[0];
    }
    private static float[][] matrix(OrtSession.Result result,String name) throws OrtException {
        return ((float[][][])result.get(name).get().getValue())[0];
    }
    private Label label(OrtSession.Result result,String name) throws OrtException {
        return new Label(data.labels.get(name),vector(result,name),name.equals("intent")?data.cut("temperature"):1);
    }

    // decode11.scores and candidate. Choose one joint cardinality and all corresponding
    // slots in schema order. The last count class means six OR MORE actions.
    final class Prediction {
        final Label intent, route, value, answer, operation, window, percent;
        final List<String> actions=new ArrayList<>();
        private final float[] explicit;
        private final int[] anchor;
        private final double[] evidence;
        private final Label[] local;
        private final double support, validity;

        Prediction(OrtSession.Result result,int[] starts) throws OrtException {
            intent=label(result,"intent");
            route=label(result,"route");
            value=label(result,"value");
            answer=label(result,"answer");
            operation=label(result,"operation");
            window=label(result,"window_route");
            percent=label(result,"window_percent");
            explicit=vector(result,"explicit");
            float[] presence=vector(result,"presence"), count=vector(result,"count");
            float[][] slots=matrix(result,"slots"), aligned=matrix(result,"alignment"), spans=matrix(result,"local_slots");
            float valid=vector(result,"validity")[0];
            if(!Float.isFinite(valid))throw new IllegalStateException("Invalid NLU confidence");
            validity=1/(1+Math.exp(-valid));
            int n=presence.length;
            evidence=new double[n];
            local=new Label[n];
            anchor=new int[n];
            Integer[] order=new Integer[n];
            double[] score=new double[n];
            double countNorm=logTotal(count,1);
            double offset=data.cut("offset")-Math.log(3);
            for(int i=0;i<n;i++){
                if(!Float.isFinite(presence[i]))throw new IllegalStateException("Invalid target confidence");
                order[i]=i;
                score[i]=presence[i]+offset;
                int peakToken=best(aligned[i]);
                int word=Arrays.binarySearch(starts,peakToken);
                anchor[i]=word>=0?word:-word-2;
                evidence[i]=aligned[i][peakToken]+Math.max(-5,Math.min(3,presence[i]));
                local[i]=new Label(data.values.get(i),spans[i],1);
            }
            Arrays.sort(order,(i,j)->Double.compare(score[j],score[i]));
            double cumulative=0, strength=data.cut("strength"), peak=count[0]*strength;
            int k=0;
            for(int i=1;i<=n;i++){
                cumulative+=score[order[i-1]];
                double joint=cumulative+strength*count[Math.min(i,count.length-1)];
                if(joint>peak){peak=joint;k=i;}
            }
            boolean[] chosen=new boolean[n];
            for(int i=0;i<k;i++)chosen[order[i]]=true;
            double joint=.5*(count[Math.min(k,count.length-1)]-countNorm);
            for(int i=0;i<n;i++){
                joint-=Math.log1p(Math.exp(chosen[i]?-score[i]:score[i]));
                if(chosen[i]){
                    int slot=best(slots[i]);
                    joint+=slots[i][slot]-logTotal(slots[i],1);
                    actions.add(VoiceNluData.code(data.targets.get(i),data.values.get(i)[slot]));
                }
            }
            support=k==0?0:Math.exp(joint);
        }

        boolean cancelled(){
            return route.key.equals("cancel") || (intent.key.equals("cancel") && intent.probability>=data.cut("act_threshold"));
        }
        boolean direct(){
            boolean recall=false,movement=false;
            for(String code:actions){
                if(code.startsWith("recall:"))recall=true;
                if(code.equals("trunk:open"))movement=true;
            }
            String prefix=recall || movement?"movement.":"";
            return route.key.equals("direct") && intent.key.equals(recall?"recall":"execute") &&
                    route.probability>=data.cut(prefix+"direct") && intent.probability>=data.cut(prefix+"intent") &&
                    support>=data.cut(prefix+(actions.size()>1?"multiple":"single"));
        }

        boolean asks(){
            String k=route.key, v=value.key;
            String op=k.equals("profile")?"recall":k.equals("temp")?"change":
                    k.equals("window")?(v.equals("100")?"open":"close"):v;
            return Arrays.asList(data.labels.get("explicit")).contains(k) &&
                    route.probability>=data.cut("ask") && value.probability>=data.cut("value") &&
                    operation.probability>=data.cut("operation") && operation.key.equals(op);
        }

        String answer(String kind){
            int i=Arrays.asList(data.labels.get("explicit")).indexOf(kind);
            if(i<0 || answer.probability<data.cut("answer") ||
                    !(1/(1+Math.exp(-explicit[i]))>=data.cut("explicit")))return "";
            return answer.key;
        }

        // v27.Policy.check: a strongly supported local slot may veto a partial or
        // contradictory packet, but cannot independently authorize an action.
        boolean complete(VoiceNluWords words,List<String> codes){
            int active=0;
            for(double x:evidence)if(x>=data.cut("evidence"))active++;
            boolean single=active<=1 && codes.size()<=1;
            if(!single && validity<data.cut("validity"))return false;
            if(words.tag("on") && words.tag("off") && !switchesAgree(words,codes))return false;
            for(int i=0;i<evidence.length;i++){
                String key=data.targets.get(i);
                boolean included=false;
                for(String code:codes)if(code.equals(key) || code.startsWith(key+":"))included=true;
                boolean certain=local[i].probability>=data.cut("slot");
                // Even a one-action prediction can be an incomplete packet.
                // Require both a local slot and an explicit second control before
                // treating weak alignment as evidence for an omitted command.
                if(!included && evidence[i]>0 && certain && omittedControl(words,key,codes))return false;
                if(single)continue;
                if(included && evidence[i]<0)return false;
                if(evidence[i]<data.cut("evidence"))continue;
                if(!included || (certain && !codes.contains(VoiceNluData.code(key,local[i].key))))return false;
            }
            return true;
        }

        // Mixed on/off packets can invert one member of a shared predicate.
        // Locate each object at the peak of its token alignment. Within a clause,
        // the first object or switch determines postfix vs prefix word order.
        private boolean switchesAgree(VoiceNluWords w,List<String> codes){
            String[] targets=new String[w.words.length];
            for(String code:codes){
                int split=code.lastIndexOf(':');
                if(split<0)continue;
                String value=code.substring(split+1);
                if(!value.equals("on") && !value.equals("off"))continue;
                int index=data.targets.indexOf(code.substring(0,split));
                if(index<0 || anchor[index]<0 || anchor[index]>=targets.length)return false;
                int pos=anchor[index];
                if(targets[pos]!=null && !value.equals(targets[pos]))return false;
                targets[pos]=value;
            }
            String prefix=null,postfix=null;
            for(int i=0;i<targets.length;i++){
                String word=w.words[i],tag=data.get("tag",word);
                if(VoiceNluWords.one(word,"а но затем потом")){
                    prefix=null;postfix=null;
                }
                if(VoiceNluWords.one(word,"хватит перестань закончи") && i+1<targets.length &&
                        data.get("tag",w.words[i+1]).equals("warm"))tag="off";
                if(tag.equals("on") || tag.equals("off")){
                    if(postfix!=null && !postfix.equals(tag))return false;
                    if(targets[i]!=null && !targets[i].equals(tag))return false;
                    prefix=postfix==null && targets[i]==null?tag:null;
                    postfix=null;
                    continue;
                }
                if(targets[i]==null)continue;
                if(prefix!=null && !targets[i].equals(prefix))return false;
                if(postfix!=null && !targets[i].equals(postfix))return false;
                if(prefix==null)postfix=targets[i];
            }
            return true;
        }
    }

    private static boolean omittedControl(VoiceNluWords w,String key,List<String> codes){
        if(key.startsWith("seat:")){
            for(String code:codes)if(code.startsWith("seat:"))return false; // checked by seatCoverage
            return w.tag("seat seats") && w.tag("heat warm");
        }
        if(key.equals("fan") || key.equals("fan_delta")){
            // A relative and an absolute level for one fan are alternatives.
            for(String code:codes)if(code.startsWith("fan:") || code.startsWith("fan_delta:"))return false;
            return w.term("fan");
        }
        if(key.equals("hvac"))return w.has("климат") && w.tag("on off") && !codes.contains("auto:on");
        return false;
    }

    Prediction infer(String[] words) throws OrtException {
        int[] starts=new int[words.length];
        long[] ids=data.encode(words,starts);
        if(ids==null)return null;
        long[] mask=new long[ids.length];
        Arrays.fill(mask,1);
        try(OnnxTensor tokens=OnnxTensor.createTensor(env,new long[][]{ids});
            OnnxTensor attention=OnnxTensor.createTensor(env,new long[][]{mask})){
            Map<String,OnnxTensor> inputs=new HashMap<>();
            inputs.put("input_ids",tokens);
            inputs.put("attention_mask",attention);
            try(OrtSession.Result result=graph.run(inputs)){return new Prediction(result,starts);}
        }
    }

    boolean consistent(VoiceNluWords w,List<String> actions) throws OrtException {
        if(!consistent(w.words,actions))return false;
        // A temperature comparative can be mistakenly assigned to a later fan
        // change by both heads. Check the last explicit control in isolation.
        String fan="",temp="";
        for(String code:actions){
            if(code.startsWith("fan_delta:"))fan=code;
            if(code.startsWith("delta:"))temp=code;
        }
        if(fan.isEmpty() || temp.isEmpty())return true;
        int n=w.words.length;
        for(int i=n-1;i>0;i--){
            String word=w.words[i];
            boolean airflow=data.in("fan",word);
            if(!airflow && !word.startsWith("температур") && !word.equals("климат"))continue;
            if(i==n-1)return true;
            return consistent(Arrays.copyOfRange(w.words,i,n),Collections.singletonList(airflow?fan:temp));
        }
        return true;
    }

    // Direction uses the original word plus its UTF-8 character trigrams.
    private boolean consistent(String[] words,List<String> actions) throws OrtException {
        String[] keys=data.labels.get("signs");
        int width=(int)data.cut("width"), buckets=(int)data.cut("buckets");
        long[][] encoded=new long[words.length][width];
        CRC32 crc=new CRC32();
        for(int i=0;i<words.length;i++){
            String token="^"+words[i]+"$";
            for(int j=0;j<width && j<=words[i].length();j++){
                crc.reset();
                crc.update((j==0?token:token.substring(j-1,j+2)).getBytes(StandardCharsets.UTF_8));
                encoded[i][j]=1+crc.getValue()%(buckets-1);
            }
        }
        try(OnnxTensor input=OnnxTensor.createTensor(env,new long[][][]{encoded});
            OrtSession.Result result=signs.run(Collections.singletonMap("words",input))){
            float[][] logits=matrix(result,"signs");
            for(String code:actions){
                int p=code.lastIndexOf(':');
                if(p<0)continue;
                String key=code.substring(0,p), v=code.substring(p+1);
                int i=Arrays.asList(keys).indexOf(key);
                if(i<0 || v.equals("tilt"))continue;
                boolean off=v.equals("off") || v.equals("down") || v.equals("close") || v.equals("0") || v.startsWith("-");
                if(Math.exp(logits[i][off?1:2]-logTotal(logits[i],1))>=data.cut("direction"))return false;
            }
            return true;
        }
    }
}
