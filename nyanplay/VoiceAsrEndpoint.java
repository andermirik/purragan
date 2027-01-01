package dev.univ.nyanplay;

/** One Silero stream, mono PCM16. Times are measured in captured samples. */
final class VoiceAsrEndpoint {
    static final int RATE=16000, FRAME=512, LIMIT=RATE*30/FRAME*FRAME;
    static final int WAIT=8*RATE, PRE_ROLL=10*FRAME;
    private final boolean command;
    private static final int ONSET=4, TAIL=8*FRAME;
    private static final double SPEECH=.55, QUIET=.35;
    private int voiced,silence,first=-1,missing;
    private boolean gap;
    int start,end;
    float confidence;

    VoiceAsrEndpoint(boolean command){this.command=command;}

    boolean started(){return first>=0;}
    boolean pending(){return started() || voiced>0;}

    // A sustained stretch of speech found only on the other channel can be
    // a missing word. Do not recover by joining two partial commands.
    void compare(float score,float other){
        missing=score<QUIET && other>=SPEECH?missing+1:0;
        if(missing>=ONSET)gap=true;
    }
    boolean covers(VoiceAsrEndpoint other){
        return end>0 && !gap && (!other.started() ||
                (start<=other.first && end>=other.end-TAIL));
    }

    // True ends capture. An empty range means silence, never a partial command.
    boolean finished(float score,int samples){
        if(first<0){
            voiced=score>=SPEECH?voiced+1:0;
            confidence=voiced==0?0:confidence+score;
            if(voiced<ONSET)return samples>=WAIT && voiced==0;
            first=samples-ONSET*FRAME;
            start=Math.max(0,first-PRE_ROLL);
            return false;
        }
        if(score<QUIET)silence++;
        else{silence=0;voiced++;}
        if(silence<30)return false;
        int last=samples-silence*FRAME;
        // A button sound or the outgoing audio can trigger Silero. Keep the
        // mic open without discarding early words, including negation.
        if(command){
            // A short command and a music transient can have identical
            // scores. Keep both the original and any later words in one clip.
            boolean burst=voiced*FRAME<RATE/2;
            if(samples<(burst?WAIT:3*RATE))return false;
        }
        end=last+TAIL;
        return true;
    }
}
