package dev.univ.nyanplay;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

// The frozen v32 and v33 checks may veto a direct first turn, never create a command.
final class VoiceNluVerifier {
    private static final double CONSENSUS=.95, COMPLETION=.999, BINDING=10;
    private static final double OPPOSITE=.99, FLOOR=.975;
    private static final Set<String> OUTPUTS=new HashSet<>(Arrays.asList("present","values"));

    // Axis order in the effect head is four windows followed by four seats.
    private static int axes(String target){
        if(target.startsWith("window:"))return VoiceNluQuestion.region(target.substring(7));
        if(target.startsWith("seat:"))return VoiceNluQuestion.region(target.substring(5))<<4;
        return 0;
    }

    static boolean block(VoiceNluModel model,VoiceNluModel.Prediction original,List<String> codes,
                         boolean revised,BooleanSupplier samePrior,double speechOther,double previousOther)
            throws OrtException {
        if(Math.min(speechOther,previousOther)>=CONSENSUS)return true;
        double[] p=model.gate(model.compact,original);
        if(p[VoiceNluModel.OTHER]>=COMPLETION || p[VoiceNluModel.CANCEL]>=COMPLETION ||
                p[VoiceNluModel.WRITE]>=COMPLETION || p[VoiceNluModel.FRAGMENT]>=COMPLETION)return true;

        int selected=0,positive=0;
        int[] limits=new int[8];
        for(String code:codes){
            int last=code.lastIndexOf(':');
            if(last<0)continue;
            String target=code.substring(0,last);
            int mask=axes(target);
            if(mask==0)continue;
            selected|=mask;
            String state=code.substring(last+1);
            if(!state.equals("0") && !state.equals("off"))positive|=mask;
            if(target.startsWith("seat:"))limits[Integer.numberOfTrailingZeros(mask)]=VoiceNluData.maxLevel(target.substring(5));
        }
        if(selected==0)return false;

        VoiceNluModel.Prediction extra=model.project(model.binding,original);
        VoiceNluData data=model.data;
        if(extra!=null && extra.validity>=data.cut("validity")){
            double minimum=Math.max(BINDING,data.cut("accept"));
            for(int i=0;i<extra.evidence.length;i++){
                if(extra.evidence[i]>=minimum && extra.local[i].probability>=data.cut("slot") &&
                        (axes(data.targets.get(i))&~selected)!=0)return true;
            }
        }

        int off=selected&~positive;
        boolean mixed=revised && (((positive&15)!=0 && (off&15)!=0) || ((positive&240)!=0 && (off&240)!=0));
        int n=original.hidden.length;
        if(n<3)return true;
        FloatBuffer states=FloatBuffer.allocate(n*624);
        for(int i=0;i<n;i++)states.put(original.embedding[i]).put(original.hidden[i]);
        states.flip();
        float[] mask=new float[n];
        Arrays.fill(mask,1,n-1,1f);
        try(OnnxTensor features=OnnxTensor.createTensor(model.env,states,new long[]{1,n,624});
            OnnxTensor attention=OnnxTensor.createTensor(model.env,FloatBuffer.wrap(mask),new long[]{1,n})){
            Map<String,OnnxTensor> inputs=new HashMap<>();
            inputs.put("states",features);
            inputs.put("mask",attention);
            try(OrtSession.Result result=model.effects.run(inputs,OUTPUTS)){
                float[] present=((float[][])result.get("present").get().getValue())[0];
                float[][] values=((float[][][])result.get("values").get().getValue())[0];
                double support=1;
                for(int i=0;i<8;i++){
                    if(!Float.isFinite(present[i]))return true;
                    double peak=Double.NEGATIVE_INFINITY;
                    for(float v:values[i]){
                        if(!Float.isFinite(v))return true;
                        peak=Math.max(peak,v);
                    }
                    if((selected&(1<<i))==0)continue;
                    double probability=1/(1+Math.exp(-Math.max(-60,Math.min(60,present[i]))));
                    // Softmax includes all classes, but unsupported heat levels have no vote.
                    double no=Math.exp(values[i][0]-peak),yes=0,total=no;
                    for(int j=1;j<values[i].length;j++){
                        double value=Math.exp(values[i][j]-peak);
                        total+=value;
                        if(i<4 || j<=limits[i])yes+=value;
                    }
                    boolean on=(positive&(1<<i))!=0;
                    if(probability*(on?no:yes)/total>=OPPOSITE)return true;
                    support=Math.min(support,probability*(on?yes:no)/total);
                }
                return mixed && support<FLOOR && !samePrior.getAsBoolean();
            }
        }
    }
}
