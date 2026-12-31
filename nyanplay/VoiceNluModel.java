package dev.univ.nyanplay;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;

// The v33 encoder exposes two more states of the same frozen network.
// Only its small heads are separate sessions. No second encoder or saved turn.
final class VoiceNluModel implements AutoCloseable {
    static final int DIRECT=0,CANCEL=3,WRITE=4,FRAGMENT=5,OTHER=6;
    final VoiceNluData data;
    final VoiceNluRanker rank;
    final OrtEnvironment env=OrtEnvironment.getEnvironment();
    final OrtSession context,speech,previous,compact,binding,effects;
    private final List<OrtSession> sessions=new ArrayList<>(8);
    private final OrtSession graph, signs;

    VoiceNluModel(File base,File dir,File shared,VoiceNluData data) throws OrtException,IOException {
        this.data=data;
        rank=new VoiceNluRanker(new File(dir,"rank.bin"));
        try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            options.setIntraOpNumThreads(4);
            options.setInterOpNumThreads(1);
            options.setCPUArenaAllocator(false);
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.NO_OPT);
            graph=open(shared,options);
            // These heads run serially on one short utterance. Do not retain
            // a separate pool of CPU workers for each of the seven sessions.
            options.setIntraOpNumThreads(1);
            context=open(dir,"context",options);
            binding=open(dir,"binding",options);
            signs=open(base,"direction",options);
            speech=open(dir,"speech",options);
            previous=open(dir,"previous",options);
            compact=open(dir,"compact",options);
            effects=open(dir,"effects",options);
        } catch(OrtException | RuntimeException | Error failure){
            try{close();}catch(OrtException cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }

    private OrtSession open(File dir,String name,OrtSession.SessionOptions options)throws OrtException{
        return open(new File(dir,name+".onnx"),options);
    }

    private OrtSession open(File file,OrtSession.SessionOptions options)throws OrtException{
        OrtSession session=env.createSession(file.getAbsolutePath(),options);
        sessions.add(session);
        return session;
    }

    @Override public void close() throws OrtException {
        OrtException error=null;
        for(OrtSession session:sessions){
            try{session.close();}
            catch(OrtException e){if(error==null)error=e;else error.addSuppressed(e);}
        }
        sessions.clear();
        if(error!=null)throw error;
    }

    static int best(float[] logits){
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

    // The six outputs shared by the contextual head and the address verifier.
    // They never supply a speech act, a dialogue route, or a direction.
    static final class Scores {
        final float[] presence,count;
        final float[][] slots,aligned,spans;
        final float valid;

        Scores(OrtSession.Result result,String prefix)throws OrtException{
            presence=vector(result,prefix+"presence");
            count=vector(result,prefix+"count");
            slots=matrix(result,prefix+"slots");
            aligned=matrix(result,prefix+"alignment");
            spans=matrix(result,prefix+"local_slots");
            valid=vector(result,prefix+"validity")[0];
            if(!Float.isFinite(valid))throw new IllegalStateException("Invalid NLU confidence");
            for(float[] row:slots)best(row);
        }

        Scores(Scores base,Scores other){
            presence=blend(base.presence,other.presence);
            count=blend(base.count,other.count);
            slots=blend(base.slots,other.slots);
            aligned=blend(base.aligned,other.aligned);
            spans=blend(base.spans,other.spans);
            valid=blend(base.valid,other.valid);
        }
        private static float blend(float x,float y){return .75f*x+.25f*y;}
        private static float[] blend(float[] x,float[] y){
            float[] result=new float[x.length];
            for(int i=0;i<x.length;i++)result[i]=blend(x[i],y[i]);
            return result;
        }
        private static float[][] blend(float[][] x,float[][] y){
            float[][] result=new float[x.length][];
            for(int i=0;i<x.length;i++)result[i]=blend(x[i],y[i]);
            return result;
        }
    }

    // decode11.scores and candidate. Choose one joint cardinality and all corresponding
    // slots in schema order. The last count class means six OR MORE actions.
    final class Prediction {
        final Label intent, route, value, answer, operation, window, percent;
        final List<String> actions=new ArrayList<>();
        private final float[] explicit;
        private final int[] anchor;
        final double[] evidence;
        final float[] peaks;
        final Label[] local;
        final double support, validity;
        final Scores scores;
        final float[][] hidden,embedding;
        final float[] intents,routes,windows;
        final int[] starts;

        Prediction(OrtSession.Result result,int[] starts,boolean opening,Prediction base,Scores scores) throws OrtException {
            this.starts=starts;
            this.scores=scores;
            if(base==null){
                intents=vector(result,"intent");
                routes=vector(result,"route");
                windows=vector(result,"window_route");
                intent=new Label(data.labels.get("intent"),intents,data.cut("temperature"));
                route=new Label(data.labels.get("route"),routes,1);
                window=new Label(data.labels.get("window_route"),windows,1);
                value=label(result,"value");
                answer=label(result,"answer");
                operation=label(result,"operation");
                percent=label(result,"window_percent");
                explicit=vector(result,"explicit");
                hidden=opening?((float[][][])result.get(14).getValue())[0]:null;
                embedding=opening?((float[][][])result.get(15).getValue())[0]:null;
            }else{
                intents=base.intents;routes=base.routes;windows=base.windows;
                intent=base.intent;route=base.route;window=base.window;
                value=base.value;answer=base.answer;operation=base.operation;
                percent=base.percent;explicit=base.explicit;
                hidden=base.hidden;embedding=base.embedding;
            }
            float[] presence=scores.presence,count=scores.count;
            float[][] slots=scores.slots,aligned=scores.aligned,spans=scores.spans;
            validity=1/(1+Math.exp(-scores.valid));
            int n=presence.length;
            evidence=new double[n];
            peaks=new float[n];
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
                peaks[i]=aligned[i][peakToken];
                evidence[i]=peaks[i]+Math.max(-5,Math.min(3,presence[i]));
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

        Prediction blend(Prediction other)throws OrtException{
            return new Prediction(null,starts,true,this,new Scores(scores,other.scores));
        }

        List<String> packet(){
            List<String> result=new ArrayList<>();
            for(int i=0;i<evidence.length;i++)if(evidence[i]>=data.cut("evidence"))
                result.add(VoiceNluData.code(data.targets.get(i),local[i].key));
            return result;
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

    Prediction infer(String[] words,boolean opening) throws OrtException {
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
            try(OrtSession.Result result=graph.run(inputs)){
                return new Prediction(result,starts,opening,null,new Scores(result,""));
            }
        }
    }

    double[] gate(OrtSession session,Prediction p)throws OrtException{
        float[] mask=new float[p.hidden.length];
        Arrays.fill(mask,1);
        try(OnnxTensor hidden=OnnxTensor.createTensor(env,new float[][][]{p.hidden});
            OnnxTensor embeddings=OnnxTensor.createTensor(env,new float[][][]{p.embedding});
            OnnxTensor attention=OnnxTensor.createTensor(env,new float[][]{mask})){
            Map<String,OnnxTensor> inputs=new HashMap<>();
            inputs.put("context",hidden);
            inputs.put("embeddings",embeddings);
            inputs.put("mask",attention);
            try(OrtSession.Result result=session.run(inputs)){
                float[] scores=vector(result,"classes");
                if(scores.length!=OTHER+1)throw new IllegalStateException("Invalid NLU classes");
                double norm=logTotal(scores,1);
                double[] probabilities=new double[scores.length];
                for(int i=0;i<scores.length;i++)probabilities[i]=Math.exp(scores[i]-norm);
                return probabilities;
            }
        }
    }

    Prediction project(OrtSession session,Prediction p)throws OrtException{
        long[] mask=new long[p.hidden.length];
        Arrays.fill(mask,1L);
        try(OnnxTensor hidden=OnnxTensor.createTensor(env,new float[][][]{p.hidden});
            OnnxTensor embeddings=OnnxTensor.createTensor(env,new float[][][]{p.embedding});
            OnnxTensor attention=OnnxTensor.createTensor(env,new long[][]{mask});
            OnnxTensor presence=OnnxTensor.createTensor(env,new float[][]{p.scores.presence});
            OnnxTensor slots=OnnxTensor.createTensor(env,new float[][][]{p.scores.slots});
            OnnxTensor count=OnnxTensor.createTensor(env,new float[][]{p.scores.count})){
            Map<String,OnnxTensor> inputs=new HashMap<>();
            inputs.put("context",hidden);
            inputs.put("embeddings",embeddings);
            inputs.put("attention_mask",attention);
            inputs.put("presence",presence);
            inputs.put("slots",slots);
            inputs.put("count",count);
            try(OrtSession.Result result=session.run(inputs)){
                return new Prediction(null,p.starts,true,p,new Scores(result,"contextual_"));
            }
        }
    }

    boolean consistent(VoiceNluWords w,List<String> actions) throws OrtException {
        return consistent(w,actions,directions(w.words));
    }

    boolean consistent(VoiceNluWords w,List<String> actions,double[][] probabilities) throws OrtException {
        if(!consistent(probabilities,actions))return false;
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
            return consistent(directions(Arrays.copyOfRange(w.words,i,n)),Collections.singletonList(airflow?fan:temp));
        }
        return true;
    }

    int direction(String code){
        int p=code.lastIndexOf(':');
        if(p<0 || code.endsWith(":tilt"))return -1;
        return Arrays.asList(data.labels.get("signs")).indexOf(code.substring(0,p));
    }

    static boolean negative(String code){
        String value=code.substring(code.lastIndexOf(':')+1);
        return value.equals("off") || value.equals("down") || value.equals("close") || value.equals("0") || value.startsWith("-");
    }

    private boolean consistent(double[][] probabilities,List<String> actions){
        for(String code:actions){
            int i=direction(code);
            if(i>=0 && probabilities[i][negative(code)?1:2]>=data.cut("direction"))return false;
        }
        return true;
    }

    // Direction uses the original word plus its UTF-8 character trigrams.
    double[][] directions(String[] words) throws OrtException {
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
            double[][] probabilities=new double[logits.length][3];
            for(int i=0;i<logits.length;i++){
                double norm=logTotal(logits[i],1);
                for(int j=0;j<3;j++)probabilities[i][j]=Math.exp(logits[i][j]-norm);
            }
            return probabilities;
        }
    }
}
