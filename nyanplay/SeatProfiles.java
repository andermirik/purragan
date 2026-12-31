package dev.univ.nyanplay;

import android.content.Context;
import android.os.Build;
import android.util.Log;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;

/** Private driver positions. The OEM SeatMemory preferences are a separate store. */
final class SeatProfiles {
    static final int COUNT=3;
    static final int PROPERTY=561001556;

    // VehicleSetting ProjectConfig, VehicleModel and BodySettingsDates (bits are LSB first).
    static boolean supported(byte[] config){
        String[] parts=Build.DISPLAY.split("\\.");
        return parts.length>1 && parts[1].contains("281") &&
                config.length>=64 && config[63]>=11 && config[63]<=14 && (config[31]&0x30)!=0;
    }

    private static File file(Context context,int slot){
        if(slot<1 || slot>COUNT)throw new IllegalArgumentException("Invalid seat slot");
        return new File(context.getFilesDir(),"driver-seat-"+slot);
    }

    // DSM horizontal, vertical, backrest. 0xff is the OEM missing value.
    // The all-zero tuple is the *read* command and cannot recall a position.
    static int position(byte horizontal,byte vertical,byte backrest){
        int value=((horizontal&255)<<16)|((vertical&255)<<8)|(backrest&255);
        return horizontal==-1 || vertical==-1 || backrest==-1 || value==0?-1:value;
    }

    // Slot numbers belong to PURRAGAN. A position alone cannot distinguish
    // two identical records, or exclude a duplicate in an unreadable slot.
    static int match(Integer[] slots,int position){
        if(position<=0)return 0;
        int found=0;
        for(int i=0;i<slots.length;i++){
            if(slots[i]==null)return 0;
            if(slots[i]!=position)continue;
            if(found!=0)return 0;
            found=i+1;
        }
        return found;
    }

    static boolean canMatch(Integer[] slots){
        for(Integer value:slots)if(value!=null && match(slots,value)!=0)return true;
        return false;
    }

    static byte[] request(int value){
        byte[] bytes=new byte[9];
        bytes[0]=9;
        if(value!=0){
            bytes[1]=(byte)(value>>>16);
            bytes[3]=(byte)(value>>>8);
            bytes[4]=(byte)value;
            if(position(bytes[1],bytes[3],bytes[4])!=value || value<0)
                throw new IllegalArgumentException("Invalid seat position");
        }
        return bytes;
    }

    // Zero = empty, negative = damaged. A mismatched slot or torn record must
    // never become a motion command. Readers see only the last committed file.
    static int read(Context context,int slot)throws IOException{
        File file=file(context,slot);
        if(!file.exists())return 0;
        try(DataInputStream in=new DataInputStream(new FileInputStream(file))){
            int record=in.readInt();
            if(record>>>24!=slot || in.readInt()!=~record || in.read()!=-1)return -1;
            return position((byte)(record>>>16),(byte)(record>>>8),(byte)record);
        }catch(EOFException truncated){return -1;}
    }

    // Only the owner of the single outstanding DSM operation can replace a slot.
    static void store(Context context,int slot,int value)throws IOException{
        File target=file(context,slot);
        File temp=new File(target.getPath()+".tmp");
        int record=slot<<24|value;
        try{
            try(FileOutputStream file=new FileOutputStream(temp);
                DataOutputStream out=new DataOutputStream(file)){
                out.writeInt(record);
                out.writeInt(~record);
                file.getFD().sync();
            }
            if(!temp.renameTo(target))throw new IOException("Seat profile unavailable");
        }finally{
            if(temp.exists() && !temp.delete())Log.w("Purragan","Seat profile temporary cleanup failed");
        }
    }
}
