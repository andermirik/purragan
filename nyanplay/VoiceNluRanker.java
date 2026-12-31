package dev.univ.nyanplay;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;

import dev.univ.nyanplay.VoiceNluModel.Prediction;
import dev.univ.nyanplay.VoiceNluModel.Scores;

// v29/rich joint head. Its inputs are the 50 evidence29.features followed
// by the encoder's [CLS] vector. Only complete candidate packets get a score.
final class VoiceNluRanker {
    private static final int FEATURES=50,WIDTH=FEATURES+312,HIDDEN=96;
    private final float[] mean,std,weights,bias,output;
    private final float intercept;

    VoiceNluRanker(File file)throws IOException{
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            mean=read(in,WIDTH);
            std=read(in,WIDTH);
            for(float x:std)if(x<=0)throw new IOException("Invalid rank scale");
            weights=read(in,WIDTH*HIDDEN);
            bias=read(in,HIDDEN);
            output=read(in,HIDDEN);
            intercept=read(in,1)[0];
            if(in.read()!=-1)throw new IOException("Invalid rank size");
        }
    }

    private static float[] read(DataInputStream in,int size)throws IOException{
        float[] result=new float[size];
        for(int i=0;i<size;i++){
            result[i]=in.readFloat();
            if(!Float.isFinite(result[i]))throw new IOException("Invalid rank weight");
        }
        return result;
    }

    private static float margin(float[] logits,int index){
        float other=Float.NEGATIVE_INFINITY;
        for(int j=0;j<logits.length;j++)if(j!=index)other=Math.max(other,logits[j]);
        return logits[index]-other;
    }

    private static float level(Scores scores,int mode,int i,int j){
        if(mode==0)return scores.slots[i][j];
        if(mode==1)return scores.spans[i][j];
        return scores.slots[i][j]+scores.spans[i][j];
    }

    private static int difference(List<String> first,List<String> second){
        int n=0;
        for(String code:first)if(!second.contains(code))n++;
        return n;
    }

    double score(VoiceNluModel model,Prediction p,List<String> calls,double[][] signs,double fragment){
        VoiceNluData d=model.data;
        Scores scores=p.scores;
        int n=calls.size(),k=Math.min(n,scores.count.length-1);
        boolean[] selected=new boolean[scores.presence.length];
        int[] ids=new int[n],values=new int[n];
        for(int j=0;j<n;j++){
            String code=calls.get(j);
            int i=ids[j]=d.targetIndex(code);
            selected[i]=true;
            int split=code.lastIndexOf(':');
            values[j]=split<0?0:Arrays.asList(d.values.get(i)).indexOf(code.substring(split+1));
        }
        List<String> local=p.packet();
        float[] x=new float[WIDTH];
        int a=0;
        x[a++]=n;x[a++]=p.starts.length;x[a++]=(float)p.starts.length/n;
        x[a++]=difference(p.actions,calls);x[a++]=difference(calls,p.actions);
        x[a++]=difference(local,calls);x[a++]=difference(calls,local);
        x[a++]=(float)p.support;x[a++]=(float)p.intent.probability;x[a++]=(float)p.route.probability;
        x[a++]=margin(p.intents,0); // execute, direct and previous are first in their respective domains
        x[a++]=margin(p.routes,0);
        x[a++]=margin(scores.count,k);x[a++]=scores.count[k]-scores.count[0];
        x[a++]=VoiceNluModel.best(scores.count)-n;
        x[a++]=margin(p.windows,0);x[a++]=scores.valid;x[a++]=(float)fragment;
        for(int mode=0;mode<3;mode++){
            float min=Float.POSITIVE_INFINITY,max=Float.NEGATIVE_INFINITY,total=0,other=-40;
            for(int i=0;i<selected.length;i++){
                float value=mode==0?scores.presence[i]:mode==1?p.peaks[i]:(float)p.evidence[i];
                if(!selected[i]){other=Math.max(other,value);continue;}
                min=Math.min(min,value);max=Math.max(max,value);total+=value;
            }
            x[a++]=min;x[a++]=total/n;x[a++]=max;x[a++]=other;x[a++]=min-other;
        }
        for(int mode=0;mode<3;mode++){
            float min=Float.POSITIVE_INFINITY,total=0;
            int negatives=0;
            for(int t=0;t<n;t++){
                int i=ids[t],j=values[t];
                float other=-10000;
                for(int q=0;q<scores.slots[i].length;q++)
                    if(q!=j)other=Math.max(other,level(scores,mode,i,q));
                float gap=Math.max(-20,Math.min(20,level(scores,mode,i,j)-other));
                min=Math.min(min,gap);total+=gap;
                if(gap<0)negatives++;
            }
            x[a++]=min;x[a++]=total/n;x[a++]=negatives;
        }
        int tokens=p.hidden.length-2,unclaimed=0,shared=0;
        float weakest=0,total=0;
        for(int j=1;j<=tokens;j++){
            float best=Float.NEGATIVE_INFINITY;
            int owners=0;
            for(int i:ids){
                float v=scores.aligned[i][j];
                best=Math.max(best,v);
                if(v>0)owners++;
            }
            weakest=Math.min(weakest,best);total+=best;
            if(owners==0)unclaimed++;
            if(owners>1)shared++;
        }
        x[a++]=weakest;x[a++]=tokens==0?0:total/tokens;x[a++]=unclaimed;x[a++]=shared;
        double least=1,most=0,known=0,clash=0;
        for(String code:calls){
            int i=model.direction(code);
            if(i<0)continue;
            int direction=VoiceNluModel.negative(code)?2:1;
            double match=signs[i][direction],opposite=signs[i][3-direction];
            least=Math.min(least,match);most=Math.max(most,opposite);
            known+=match;clash+=opposite;
        }
        x[a++]=(float)least;x[a++]=(float)most;x[a++]=(float)known;x[a++]=(float)clash;
        if(a!=FEATURES)throw new IllegalStateException("Invalid feature count");
        System.arraycopy(p.hidden[0],0,x,a,WIDTH-a);
        float[] state=new float[HIDDEN];
        for(int i=0;i<WIDTH;i++){
            float v=Math.max(-8,Math.min(8,(x[i]-mean[i])/std[i]));
            for(int j=0;j<HIDDEN;j++)state[j]+=v*weights[i*HIDDEN+j];
        }
        float y=0;
        for(int j=0;j<HIDDEN;j++)y+=Math.max(0,state[j]+bias[j])*output[j];
        return 1/(1+Math.exp(-Math.max(-40,Math.min(40,y+intercept))));
    }
}
