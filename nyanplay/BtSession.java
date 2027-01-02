package dev.univ.nyanplay;

/** Android 9 AudioFlinger PlaybackThread::Track::appendDump. No audio or device data. */
final class BtSession {
    static final String HEADER="NYAN_BT_EQ";
    // Restrict output at the source. Never pass a dump, device address or broadcast
    // extras through the diagnostic channel. Check the process on both sides.
    static final String COMMAND=
            "p=$(/system/bin/pidof com.android.bluetooth); "+
            "case \"$p\" in ''|*[!0-9]*) echo 'NYAN_BT_EQ {\"bt\":\"off\"}'; exit;; esac; "+
            "rows=$(/system/bin/dumpsys media.audio_flinger 2>/dev/null | /system/bin/sed -nE "+
            "-e 's/^ +T Name Active Client Session S +Flags +Format Chn mask +SRate +ST .*/H/p' "+
            "-e 's/^ +(F?) *[0-9]+ +yes +'\"$p\"' +([0-9]+) +A +0x[0-9A-Fa-f]+ +([0-9A-Fa-f]+) +([0-9A-Fa-f]+) +([0-9]+) +([0-9]+) .*/T\\1:\\2:\\3:\\4:\\5:\\6/p' "+
            "-e 's/^ +([0-9]+) effects for session (-?[0-9]+)$/E:\\2:\\1/p' "+
            "-e 's/^[[:space:]]+Effect ID ([0-9]+):$/I:\\1/p' "+
            "-e '/^[[:space:]]+Session Status State Engine:$/ { n; s/^[[:space:]]+(-?[0-9]+) +[0-9]+ +[0-9]+ +.*$/S:\\1/p; }' "+
            "-e 's/^[[:space:]]+- TYPE: ([0-9a-fA-F-]{36})$/Y:\\1/p' "+
            "-e 's/^[[:space:]]+([0-9]+) Clients:$/C:\\1/p' "+
            "-e 's/^[[:space:]]+Could not lock .*$/X/p' | /system/bin/tr '\\n' ' '); "+
            // Chains and playback tables may appear in either order. Only
            // forward descriptors for the Bluetooth music track, in one dump.
            "music=' '; for r in $rows; do case $r in T*:*:3) s=${r#*:}; music=\"$music${s%%:*} \";; esac; done; "+
            "keep=0; out=; for r in $rows; do case $r in "+
            "H|T*:*) out=\"$out$r \"; continue;; "+
            "E:*) s=${r#*:}; case $music in *\" ${s%%:*} \"*) keep=1;; *) keep=0;; esac;; esac; "+
            "if [ \"$keep\" = 1 ]; then out=\"$out$r \"; fi; done; rows=$out; "+
            "printf 'NYAN_BT_EQ {\"bt\":\"%s|%s|%s\"}\\n' \"$p\" \"$rows\" \"$(/system/bin/pidof com.android.bluetooth)\"";

    enum Status {
        READY(""), IDLE("Включите музыку по Bluetooth"),
        UNKNOWN("Не удалось распознать поток ГУ"),
        MULTIPLE("Несколько музыкальных потоков Bluetooth"),
        FAST("Поток FAST не поддерживает программный эквалайзер"),
        UNAVAILABLE("Нет доступа к аудиосессии ГУ"),
        CONFLICT("Не удалось подтвердить управление EQ");
        final String message;
        Status(String message){this.message=message;}
        boolean uncertain(){return this==UNKNOWN || this==MULTIPLE || this==UNAVAILABLE;}
        boolean restoreStock(boolean retrying){return !retrying && this!=IDLE && this!=READY;}
    }
    final Status status;
    final int pid,id,rate,processor;
    final boolean processorBusy;
    final boolean analyzerBusy,identified;
    final String chain;
    private BtSession(Status status,int pid,int id,int rate,int processor,boolean processorBusy,boolean busy,boolean identified,String chain){
        this.status=status;this.pid=pid;this.id=id;this.rate=rate;this.processor=processor;this.processorBusy=processorBusy;
        this.analyzerBusy=busy;this.identified=identified;this.chain=chain;
    }
    static BtSession error(Status status){return new BtSession(status,0,0,0,0,false,false,false,"");}

    // AudioFlinger EffectChain::dump, EffectModule::dump. A processor is identified
    // by its type and handle, never by the length or order of the chain.
    private static BtSession music(int pid,int id,int rate,boolean fast,String[] rows){
        int count=0,processor=0,found=0;
        boolean processorBusy=false;
        boolean selected=false,busy=false,complete=true;
        java.util.HashSet<Integer> ids=new java.util.HashSet<>();
        StringBuilder names=new StringBuilder();
        for(int i=0;i<rows.length;i++){
            String row=rows[i];
            if(row.startsWith("E:")){
                String[] fields=row.split(":",-1);
                if(fields.length!=3)return error(Status.UNKNOWN);
                selected=Integer.parseInt(fields[1])==id;
                if(selected)count=Math.addExact(count,Integer.parseInt(fields[2]));
            }else if(selected && row.startsWith("I:")){
                // A failed dump lock adds a line before the descriptor.
                // Preserve positive owner evidence even in a partial snapshot.
                if(i+1<rows.length && rows[i+1].equals("X")){complete=false;i++;}
                if(i+3>=rows.length || !ids.add(Integer.parseInt(row.substring(2)))
                        || !rows[i+1].startsWith("S:") || Integer.parseInt(rows[i+1].substring(2))!=id
                        || !rows[i+2].startsWith("Y:") || !rows[i+3].startsWith("C:")){
                    complete=false;
                    continue;
                }
                String type=rows[i+2].substring(2);
                int clients=Integer.parseInt(rows[i+3].substring(2));
                String name;
                if(type.equalsIgnoreCase("e46b26a0-dddd-11db-8afd-0002a5d5c51b")){
                    name="Visualizer";
                    busy|=clients>0;
                }else if(type.equalsIgnoreCase("7261676f-6d75-7369-6364-28e2fd3ac39e")){
                    name="DynamicsProcessing";
                    processor=Integer.parseInt(row.substring(2));
                    processorBusy|=clients>0;
                }else if(type.equalsIgnoreCase("0bed4300-ddd6-11db-8f34-0002a5d5c51b"))name="Equalizer";
                else name="Другой эффект";
                if(found++>0)names.append(", ");
                names.append(name).append(" (клиентов ").append(clients).append(")");
                i+=3;
            }else if(selected && !row.startsWith("T") && !row.equals("H"))complete=false;
        }
        complete&=found==count;
        if(!complete){
            if(names.length()>0)names.append(" · ");
            names.append("Неполные данные, эффектов ").append(count);
        }
        return new BtSession(fast?Status.FAST:Status.READY,pid,id,rate,complete?processor:-1,processorBusy,busy,complete,names.toString());
    }
    boolean contains(int handle){
        // Some vendor builds omit descriptors. Use the Android control
        // and parameter readback in that case, never infer a conflict.
        return !identified || processor==handle && processorBusy;
    }
    String diagnostics(){
        return "Сессия "+id+" · "+(chain.isEmpty()?"эффектов нет":chain);
    }
    boolean same(BtSession other){
        return other!=null && status==Status.READY && other.status==status
                && pid==other.pid && id==other.id && rate==other.rate;
    }

    static BtSession parse(String frame){
        String prefix="{\"bt\":\"";
        if(frame==null || !frame.startsWith(prefix) || !frame.endsWith("\"}"))return error(Status.UNAVAILABLE);
        if(frame.equals("{\"bt\":\"off\"}"))return error(Status.IDLE);
        String[] parts=frame.substring(prefix.length(),frame.length()-2).split("\\|",-1);
        if(parts.length!=3 || !parts[0].equals(parts[2]))return error(Status.UNKNOWN);
        try{
            int pid=Integer.parseInt(parts[0]),id=0,rate=0;
            boolean header=false,fast=false;
            String[] rows=parts[1].trim().split(" +");
            for(String row:rows){
                if(row.equals("H")){header=true;continue;}
                if(row.startsWith("E:") || row.startsWith("I:") || row.startsWith("S:")
                        || row.startsWith("Y:") || row.startsWith("C:") || row.equals("X"))continue;
                String[] fields=row.split(":",-1);
                if(!header || fields.length!=6 || !(fields[0].equals("T") || fields[0].equals("TF")))
                    return error(Status.UNKNOWN);
                if(!fields[5].equals("3"))continue; // ST = AUDIO_STREAM_MUSIC, not the state column S
                if(id!=0)return error(Status.MULTIPLE);
                id=Integer.parseInt(fields[1]);
                rate=Integer.parseInt(fields[4]);
                fast=fields[0].equals("TF");
                if(id<=0 || Integer.parseInt(fields[2],16)!=1 || Integer.parseInt(fields[3],16)!=3
                        || rate<=2*ProEq.UPPER_HZ[ProEq.COUNT-2])return error(Status.UNKNOWN);
            }
            if(pid<=0 || !header)return error(Status.UNKNOWN);
            if(id==0)return error(Status.IDLE);
            return music(pid,id,rate,fast,rows);
        }catch(IllegalArgumentException | ArithmeticException invalid){return error(Status.UNKNOWN);}
    }
}
