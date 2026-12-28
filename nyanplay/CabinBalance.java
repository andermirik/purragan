package dev.univ.nyanplay;

/** C281 external amplifier. Coordinates increase toward the right and rear. */
final class CabinBalance {
    static final int PROPERTY=692076557;
    private static final int MODE=0, Y=1, X=2, CUSTOM=1;
    static final CabinBalance CENTER=manual(128,128);
    // Presets are owned by the MCU. Use the OEM marker positions for display only.
    static final CabinBalance DRIVER=new CabinBalance(2,64,63);
    static final CabinBalance ALL=new CabinBalance(3,128,128);
    final int mode,x,y;

    private CabinBalance(int mode,int x,int y){
        this.mode=mode;
        this.x=x;
        this.y=y;
    }

    static CabinBalance manual(int x,int y){
        if(x<1 || x>255 || y<1 || y>255)throw new IllegalArgumentException("Invalid sound field");
        return new CabinBalance(CUSTOM,x,y);
    }

    boolean same(CabinBalance other){
        return other!=null && mode==other.mode && x==other.x && y==other.y;
    }

    static boolean supported(int part,byte[] config){
        return part==0 && config!=null && config.length>8 && (config[8]&0xc0)!=0;
    }

    interface Port {
        int read(int area)throws Exception;
        void write(int area,int value)throws Exception;
        void waitForCallback()throws Exception;
    }

    static CabinBalance read(Port port)throws Exception{
        int mode=port.read(MODE);
        if(mode==DRIVER.mode)return DRIVER;
        if(mode==ALL.mode)return ALL;
        if(mode!=CUSTOM)throw new IllegalStateException("Unknown sound field");
        CabinBalance value=manual(port.read(X),port.read(Y));
        if(port.read(MODE)!=CUSTOM)throw new IllegalStateException("Sound field changed");
        return value;
    }

    private static void set(Port port,int area,int value)throws Exception{
        port.write(area,value);
        for(int i=0;i<10;i++){
            if(i!=0)port.waitForCallback();
            if(port.read(area)==value)return;
        }
        throw new IllegalStateException("Sound field unconfirmed");
    }

    static CabinBalance apply(Port port,CabinBalance expected,CabinBalance target)throws Exception{
        CabinBalance live=read(port);
        if(!live.same(expected))throw new IllegalStateException("Sound field changed");
        if(live.same(target))return live;
        if(live.mode!=target.mode){
            set(port,MODE,target.mode);
            if(target.mode!=CUSTOM)return target;
            // Only manual mode reports user coordinates. Never copy a preset over them.
            live=read(port);
        }
        if(live.x!=target.x)set(port,X,target.x);
        if(live.y!=target.y){
            if(port.read(MODE)!=CUSTOM)throw new IllegalStateException("Sound field changed");
            set(port,Y,target.y);
        }
        CabinBalance result=read(port);
        if(!result.same(target))throw new IllegalStateException("Sound field not applied");
        return result;
    }
}
