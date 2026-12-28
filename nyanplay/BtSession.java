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
            "-e 's/^ +([0-9]+) effects for session ([0-9]+)$/E:\\2:\\1/p' | /system/bin/tr '\\n' ' '); "+
            "printf 'NYAN_BT_EQ {\"bt\":\"%s|%s|%s\"}\\n' \"$p\" \"$rows\" \"$(/system/bin/pidof com.android.bluetooth)\"";

    enum Status {
        READY(""), IDLE("Включите музыку по Bluetooth"),
        UNKNOWN("Не удалось распознать поток ГУ"),
        MULTIPLE("Несколько музыкальных потоков Bluetooth"),
        FAST("Поток FAST не поддерживает программный эквалайзер"),
        UNAVAILABLE("Нет доступа к аудиосессии ГУ"),
        CONFLICT("Эта сессия уже использует другой эффект");
        final String message;
        Status(String message){this.message=message;}
        boolean uncertain(){return this==UNKNOWN || this==MULTIPLE || this==UNAVAILABLE;}
        boolean restoreStock(boolean retrying){return !retrying && this!=IDLE && this!=READY;}
    }
    final Status status;
    final int pid,id,rate,effects;
    private BtSession(Status status,int pid,int id,int rate,int effects){
        this.status=status;this.pid=pid;this.id=id;this.rate=rate;this.effects=effects;
    }
    static BtSession error(Status status){return new BtSession(status,0,0,0,0);}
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
            int pid=Integer.parseInt(parts[0]),id=0,rate=0,effects=0;
            boolean header=false,fast=false;
            String[] rows=parts[1].trim().split(" +");
            for(String row:rows){
                if(row.equals("H")){header=true;continue;}
                if(row.startsWith("E:"))continue;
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
            for(String row:rows)if(row.startsWith("E:")){
                String[] fields=row.split(":",-1);
                if(fields.length!=3)return error(Status.UNKNOWN);
                if(Integer.parseInt(fields[1])==id)effects=Math.addExact(effects,Integer.parseInt(fields[2]));
            }
            return new BtSession(fast?Status.FAST:Status.READY,pid,id,rate,effects);
        }catch(IllegalArgumentException | ArithmeticException invalid){return error(Status.UNKNOWN);}
    }
}
