package dev.univ.nyanplay;

/** One Silero stream, mono PCM16. Times are measured in captured samples. */
final class VoiceAsrEndpoint {
    static final int RATE=16000, FRAME=512, LIMIT=RATE*30/FRAME*FRAME;
    private static final int WAIT=8*RATE;
    private final boolean command;
    private int voiced,silence,first=-1;
    int start,end;

    VoiceAsrEndpoint(boolean command){this.command=command;}

    // True ends capture. An empty range means silence, never a partial command.
    boolean finished(float score,int samples){
        if(first<0){
            voiced=score>=.55?voiced+1:0;
            if(voiced<4)return samples>=WAIT && voiced==0;
            first=samples-4*FRAME;
            start=Math.max(0,first-10*FRAME);
            return false;
        }
        if(score<.35)silence++;
        else{silence=0;voiced++;}
        if(silence<30)return false;
        int last=samples-silence*FRAME;
        // A button sound or the outgoing audio can trigger Silero. Keep the
        // mic open without discarding early words, including negation.
        if(command){
            boolean burst=voiced<=10;
            if(samples<(burst?WAIT:3*RATE))return false;
        }
        end=last+8*FRAME;
        return true;
    }
}
