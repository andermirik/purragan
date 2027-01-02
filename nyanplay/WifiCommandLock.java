package dev.univ.nyanplay;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;

// System-UID helpers can outlive an app-side timeout. Keep their admission and
// dispatch ordered across processes. The fixed record contains no credentials.
final class WifiCommandLock implements AutoCloseable {
    private final RandomAccessFile file;
    private final FileLock lock;
    private final UUID boot;
    private final long request;
    private long cancelled,started;

    WifiCommandLock(long request)throws IOException {
        this(new File("/data/system/purragan-wifi-trial.lock"),UUID.fromString(new String(
                Files.readAllBytes(new File("/proc/sys/kernel/random/boot_id").toPath()),
                StandardCharsets.US_ASCII).trim()),request);
    }
    WifiCommandLock(File record,UUID boot,long request)throws IOException {
        if(request<0)throw new IOException("Missing Wi-Fi request identity");
        this.boot=boot;
        this.request=request;
        file=new RandomAccessFile(record,"rw");
        FileLock acquired=null;
        try {
            acquired=file.getChannel().lock();
            if(file.length()!=0){
                if(file.length()!=32)throw new IOException("Invalid Wi-Fi command record");
                file.seek(0);
                UUID previous=new UUID(file.readLong(),file.readLong());
                long oldCancelled=file.readLong(),oldStarted=file.readLong();
                if(boot.equals(previous)){cancelled=oldCancelled;started=oldStarted;}
            }
            lock=acquired;
        }catch(IOException | RuntimeException failure){
            if(acquired!=null)acquired.release();
            file.close();
            throw failure;
        }
    }
    boolean canStart(){return request>cancelled && request>started;}
    void starting()throws IOException {
        if(!canStart())throw new IOException("Stale Wi-Fi start");
        started=request;
        save();
    }
    boolean stopping()throws IOException {
        long next=Math.max(cancelled,request);
        if(next!=cancelled){cancelled=next;save();}
        return started<=request;
    }
    private void save()throws IOException {
        file.seek(0);
        file.writeLong(boot.getMostSignificantBits());
        file.writeLong(boot.getLeastSignificantBits());
        file.writeLong(cancelled);
        file.writeLong(started);
        file.setLength(32);
        file.getFD().sync();
    }
    @Override public void close()throws IOException {
        try{lock.release();}finally{file.close();}
    }
}
