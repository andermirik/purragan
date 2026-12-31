package dev.univ.nyanplay;

import ai.onnxruntime.OrtException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import dev.univ.nyanplay.VoiceNluModel.Prediction;
import static dev.univ.nyanplay.VoiceNluModel.*;

// Turn-local v29/v30 selection. A context or ranking head may revise a
// complete execution plan, never the request type or a pending answer.
final class VoiceNluDecoder {
    private static final double PERMISSION=.95,VETO=.99,THRESHOLD=.8,GAP=.1;
    private final VoiceNluModel model;
    private final VoiceNluData data;
    private final Predicate<List<String>> valid;
    private double[] speech;
    private double[][] signs;
    private VoiceNluWords input;
    Prediction original;
    private Prediction selected;
    private List<String> chosen;

    VoiceNluDecoder(VoiceNluModel model,Predicate<List<String>> valid){
        this.model=model;
        data=model.data;
        this.valid=valid;
    }

    private static boolean restricted(List<String> codes){
        for(String code:codes)if(code.startsWith("trunk:") || code.startsWith("recall:"))return true;
        return false;
    }

    private static boolean protectedPlan(Prediction p){
        return restricted(p.actions) || restricted(p.packet());
    }

    // There are 33 targets in the frozen schema. Slots of a given target
    // share one bit so changing a value cannot add a device.
    private long targets(List<String> codes){
        long result=0;
        for(String code:codes)result|=1L<<data.targetIndex(code);
        return result;
    }

    private long required(Prediction p){return targets(p.actions)|targets(p.packet());}
    private boolean whole(Prediction p,List<String> codes){
        if(!valid.test(codes) || restricted(codes))return false;
        long mask=targets(codes);
        return Long.bitCount(mask)==codes.size() && (required(p)&~mask)==0;
    }

    private double[] speech()throws OrtException{
        if(speech==null)speech=model.gate(model.speech,original);
        return speech;
    }

    private boolean approved(Prediction p){return p.direct() && valid.test(p.actions);}

    Prediction open(VoiceNluWords words,String normalized,boolean punctuated)throws OrtException{
        input=words.text.equals(normalized)?words:new VoiceNluWords(data,normalized);
        original=selected=model.infer(input.words,true);
        if(original==null || punctuated || !original.intent.key.equals("execute") ||
                !original.route.key.equals("direct") || !original.window.key.equals("previous") ||
                original.intent.probability<data.cut("intent") || original.window.probability<data.cut("direct") ||
                protectedPlan(original))return original;
        long active=required(original);
        if(active==0 || Long.bitCount(active)==1 && approved(original) || speech()[DIRECT]<PERMISSION)
            return original;
        Prediction context=model.project(model.context,original);
        if(protectedPlan(context))return original;
        if(Long.bitCount(active)>1 && active==required(context)){
            Prediction blended=original.blend(context);
            if(protectedPlan(blended))return original;
            if(required(blended)==active)selected=blended;
        }
        if(!approved(selected))rescore();
        return selected;
    }

    List<String> actions(){return chosen==null?selected.actions:chosen;}
    boolean direct(){return chosen!=null || selected.direct();}

    boolean consistent(VoiceNluWords words,List<String> codes)throws OrtException{
        if(words!=input || signs==null)return model.consistent(words,codes);
        return model.consistent(words,codes,signs);
    }

    // In addition to both complete predictions, consider joint evidence and
    // the count head. Emit all selected targets in the schema's stable order.
    private List<List<String>> proposals(Prediction p){
        List<List<String>> options=new ArrayList<>(5);
        add(options,p.actions);
        add(options,p.packet());
        Scores scores=p.scores;
        int n=scores.presence.length;
        Integer[] order=new Integer[n];
        double[] strength=new double[n];
        int[] values=new int[n];
        for(int i=0;i<n;i++){
            order[i]=i;
            float best=Float.NEGATIVE_INFINITY;
            for(int j=0;j<scores.slots[i].length;j++){
                float sum=scores.slots[i][j]+scores.spans[i][j];
                if(sum>best){best=sum;values[i]=j;}
            }
        }
        for(int mode=0;mode<2;mode++){
            for(int i=0;i<n;i++)
                strength[i]=mode==0?.5*(scores.presence[i]+p.evidence[i]):p.evidence[i];
            Arrays.sort(order,(i,j)->Double.compare(strength[j],strength[i]));
            int count=0;
            double sum=0,peak=scores.count[0];
            for(int i=0;i<n;i++){
                sum+=strength[order[i]];
                double joint=sum+scores.count[Math.min(i+1,scores.count.length-1)];
                if(joint>peak){peak=joint;count=i+1;}
            }
            propose(options,order,count,values);
            if(mode==0)propose(options,order,best(scores.count),values);
        }
        return options;
    }

    private void propose(List<List<String>> options,Integer[] order,int count,int[] values){
        if(count==0)return;
        long mask=0;
        for(int j=0;j<count;j++)mask|=1L<<order[j];
        List<String> calls=new ArrayList<>(count);
        for(int i=0;i<values.length;i++)if((mask&(1L<<i))!=0){
            String[] domain=data.values.get(i);
            if(values[i]>=domain.length)return;
            calls.add(VoiceNluData.code(data.targets.get(i),domain[values[i]]));
        }
        add(options,calls);
    }

    private void add(List<List<String>> options,List<String> calls){
        if(!options.contains(calls) && whole(selected,calls))options.add(calls);
    }

    private double rank(List<String> codes)throws OrtException{
        if(signs==null)signs=model.directions(input.words);
        return model.rank.score(model,selected,codes,signs,input.fragmentScore());
    }

    private void rescore()throws OrtException{
        double r=selected.route.probability,p=speech()[DIRECT];
        double yes=Math.sqrt(r*p),no=Math.sqrt((1-r)*(1-p));
        double confidence=Math.max(r,yes+no==0?0:yes/(yes+no));
        if(confidence<data.cut("direct"))return;
        double best=-1,second=-1;
        List<String> choice=null;
        for(List<String> option:proposals(selected)){
            double score=rank(option);
            if(!Double.isFinite(score))return;
            if(score>best){second=best;best=score;choice=option;}
            else if(score>second)second=score;
        }
        if(choice==null || best<THRESHOLD || best-second<GAP ||
                best<data.cut(choice.size()>1?"multiple":"single"))return;
        if(choice.equals(original.actions) || original.packet().containsAll(choice))chosen=choice;
    }

    boolean accept(List<String> codes,BooleanSupplier samePrior)throws OrtException{
        if(chosen!=null && !chosen.equals(codes))return false;
        boolean revised=selected!=original || chosen!=null;
        if(revised && chosen==null && !approved(original) &&
                (!whole(selected,codes) || !(rank(codes)>=THRESHOLD)))return false;
        double[] first=speech();
        if(first[WRITE]+first[CANCEL]+first[OTHER]+first[FRAGMENT]>=VETO)return false;
        double[] previous=model.gate(model.previous,original);
        if(previous[WRITE]+previous[CANCEL]+previous[OTHER]>=VETO)return false;
        return !VoiceNluVerifier.block(model,original,codes,revised,samePrior,first[OTHER],previous[OTHER]);
    }
}
