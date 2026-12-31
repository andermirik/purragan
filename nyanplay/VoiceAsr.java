package dev.univ.nyanplay;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/** One serial capture worker owns both sessions. No microphone or file recording here. */
final class VoiceAsr implements AutoCloseable {
    private static final int BLANK=33, CONTEXT=64, FRAME=512;
    private final OrtEnvironment env=OrtEnvironment.getEnvironment();
    private final OrtSession detector,decoder;
    private final String[] tokens=new String[BLANK+1];
    private final VoiceAsrBank bank=new VoiceAsrBank();
    private static final class History {
        final float[][] input=new float[1][CONTEXT+FRAME];
        float[][][] state=new float[2][1][128];
        void reset(){
            Arrays.fill(input[0],0);
            for(float[][] layer:state)Arrays.fill(layer[0],0);
        }
    }
    private final History left=new History(),right=new History();
    private boolean closed;

    VoiceAsr(File dir)throws IOException,OrtException {
        try(BufferedReader reader=Files.newBufferedReader(new File(dir,"tokens.txt").toPath())){
            for(int i=0;i<tokens.length;i++){
                String line=reader.readLine();
                if(line==null || !line.endsWith(" "+i) || line.lastIndexOf(' ')<=0)
                    throw new IOException("Invalid GigaAM vocabulary");
                tokens[i]=line.substring(0,line.lastIndexOf(' '));
            }
            if(!" ".equals(tokens[0]) || !"<blk>".equals(tokens[BLANK]) || reader.readLine()!=null)
                throw new IOException("Unexpected GigaAM vocabulary");
        }
        detector=open(new File(dir,"silero_vad.onnx"),1);
        try{decoder=open(new File(dir,"model.onnx"),4);}
        catch(OrtException | RuntimeException | Error failure){
            try{detector.close();}catch(OrtException cleanup){failure.addSuppressed(cleanup);}
            throw failure;
        }
    }

    private OrtSession open(File file,int threads)throws OrtException {
        try(OrtSession.SessionOptions options=new OrtSession.SessionOptions()){
            options.setIntraOpNumThreads(threads);
            options.setInterOpNumThreads(1);
            options.setCPUArenaAllocator(false);
            // Use the path so ORT maps the adjacent weights.bin without a Java copy.
            return env.createSession(file.getAbsolutePath(),options);
        }
    }

    /** Forget the previous utterance, including Silero's 64-sample lookback. */
    void reset(){
        bank.reset();
        left.reset();
        right.reset();
    }

    // Identical channels share the first pass. Fork before the first differing frame.
    void split(){
        System.arraycopy(left.input[0],0,right.input[0],0,CONTEXT);
        for(int i=0;i<left.state.length;i++)
            System.arraycopy(left.state[i][0],0,right.state[i][0],0,left.state[i][0].length);
    }

    float vad(short[] frame)throws OrtException {return vad(frame,false);}
    float vad(short[] frame,boolean second)throws OrtException {
        History history=second?right:left;
        float[][] input=history.input;
        if(frame.length!=FRAME)throw new IllegalArgumentException("Expected 512 mono PCM samples");
        for(int i=0;i<FRAME;i++)input[0][CONTEXT+i]=frame[i]/32768f;
        try(OnnxTensor audio=OnnxTensor.createTensor(env,input);
            OnnxTensor memory=OnnxTensor.createTensor(env,history.state);
            OnnxTensor rate=OnnxTensor.createTensor(env,LongBuffer.wrap(new long[]{16000}),new long[0])){
            Map<String,OnnxTensor> feeds=new HashMap<>();
            feeds.put("input",audio);
            feeds.put("state",memory);
            feeds.put("sr",rate);
            try(OrtSession.Result result=detector.run(feeds)){
                float p=((float[][])result.get(0).getValue())[0][0];
                if(!(p>=0 && p<=1))throw new IllegalStateException("Invalid Silero probability");
                history.state=(float[][][])result.get(1).getValue();
                System.arraycopy(input[0],FRAME,input[0],0,CONTEXT);
                return p;
            }
        }
    }

    String recognize(short[] pcm)throws OrtException {
        float[] features=bank.features(pcm);
        int frames=features.length/VoiceAsrBank.BINS;
        if(frames==0)return "";
        try(OnnxTensor x=OnnxTensor.createTensor(env,FloatBuffer.wrap(features),
                    new long[]{1,VoiceAsrBank.BINS,frames});
            OnnxTensor length=OnnxTensor.createTensor(env,new long[]{frames})){
            Map<String,OnnxTensor> feeds=new HashMap<>();
            feeds.put("features",x);
            feeds.put("feature_lengths",length);
            try(OrtSession.Result result=decoder.run(feeds)){
                float[][] logits=((float[][][])result.get(0).getValue())[0];
                StringBuilder text=new StringBuilder();
                int previous=BLANK;
                for(float[] scores:logits){
                    if(scores.length!=tokens.length)throw new IllegalStateException("Unexpected GigaAM output");
                    int best=0;
                    for(int i=0;i<scores.length;i++){
                        if(!Float.isFinite(scores[i]))throw new IllegalStateException("Invalid GigaAM score");
                        if(scores[i]>scores[best])best=i;
                    }
                    if(best!=BLANK && previous!=best)text.append(tokens[best]);
                    previous=best;
                }
                return text.toString().trim();
            }
        }
    }

    @Override public void close(){
        if(closed)return;
        closed=true;
        reset();
        try{
            try{decoder.close();}finally{detector.close();}
        }catch(OrtException failure){throw new IllegalStateException("ASR release failed",failure);}
    }
}
