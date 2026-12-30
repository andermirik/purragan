package dev.univ.nyanplay;

/** Changan factory TestFragment's MIC setting, separate from REF and the HFP gain. */
final class MicGain {
    static final int NONE=-1,MAX=20;
    static final int PROPERTY=0x21404008,AREA=0x01000000;
    static int valid(int n){return n>=0 && n<=MAX?n:NONE;}

    interface Port {
        int read()throws Exception;
        void write(int target)throws Exception;
        boolean current();
    }

    static int observation(int id,int area,int status,long time,Integer value){
        return id==PROPERTY && (area==AREA || area==0) && status==0 && time>=0 && value!=null?
                valid(value):NONE;
    }

    enum Result { CANCELLED, RETRY_READ, MATCHED, SENT }

    static Result apply(Port device,int target,boolean waitForInitial,java.util.function.IntConsumer remember)throws Exception {
        if(valid(target)==NONE || !device.current())return Result.CANCELLED;
        int previous=valid(device.read());
        if(!device.current())return Result.CANCELLED;
        if(previous==NONE && waitForInitial)return Result.RETRY_READ;
        remember.accept(previous);
        if(previous==target)return Result.MATCHED;
        if(!device.current())return Result.CANCELLED;
        device.write(target);
        return Result.SENT;
    }
}
