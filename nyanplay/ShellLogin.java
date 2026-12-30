package dev.univ.nyanplay;

import java.io.*;
import java.net.Socket;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

final class ShellLogin {
    static final Pattern VERIFY=Pattern.compile("(?im)^\\s*please input verify password\\s*[:：]?\\s*\\z");
    static final Pattern FAILED=Pattern.compile("(?i)please input|fail|incorrect|wrong|denied|error|invalid");
    static final String REQUIRED="Откройте «Сеть CarPlay» и нажмите «Ввести пароль» для входа в ADB.";
    static final String CANCELLED="Ввод пароля отменён или истекло время";
    private byte[] answer;
    private boolean closed;

    synchronized void submit(byte[] value) {
        if(closed) {
            if(value!=null) java.util.Arrays.fill(value,(byte)0);
            return;
        }
        closed=true;
        answer=value;
        notifyAll();
    }

    synchronized byte[] await() throws InterruptedException {
        long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(60);
        try {
            while(!closed && System.nanoTime()<end)
                TimeUnit.NANOSECONDS.timedWait(this,end-System.nanoTime());
            return answer;
        } finally {
            closed=true;
            answer=null;
        }
    }

    // ADB authenticates the client only. Check the accepted socket before sending a secret.
    static boolean trusted(Socket socket) {
        for(String table:new String[]{"/proc/net/tcp","/proc/net/tcp6"}) {
            try(BufferedReader rows=new BufferedReader(new FileReader(table))) {
                if(trusted(rows,socket.getPort(),socket.getLocalPort())) return true;
            } catch(IOException | SecurityException unavailable) { /* try the other address family */ }
        }
        return false;
    }

    static boolean trusted(BufferedReader rows,int server,int client) throws IOException {
        for(String line;(line=rows.readLine())!=null;) {
            String[] fields=line.trim().split("\\s+");
            if(fields.length<=7 || !fields[3].equals("01")) continue;
            String ip=fields[1].length()==13?"0100007F":"0000000000000000FFFF00000100007F";
            String local=String.format(Locale.ROOT,"%s:%04X",ip,server);
            String peer=String.format(Locale.ROOT,"%s:%04X",ip,client);
            if(fields[1].equals(local) && fields[2].equals(peer))
                return fields[7].equals("0") || fields[7].equals("2000");
        }
        return false;
    }
}
