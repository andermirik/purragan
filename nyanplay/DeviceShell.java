package dev.univ.nyanplay;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

// App-private commands share the OEM's su and authenticated local ADB path.
final class DeviceShell {
    static String run(Context context, String command, String header, int timeout, BooleanSupplier valid) throws Exception {
        return execute(context,command,header,timeout,valid,false,null);
    }

    static String readData(Context context,String command,String header,int timeout,BooleanSupplier valid) throws Exception {
        return execute(context,command,header,timeout,valid,true,null);
    }

    // Only read-only probes may retry a failed process with no response.
    // readData also carries mutations and must never implicitly replay them.
    static String query(Context context,String command,String header,int timeout,BooleanSupplier valid,
                        java.util.function.LongSupplier remainingMs) throws Exception {
        return execute(context,command,header,timeout,valid,true,remainingMs);
    }

    private static String execute(Context context,String command,String header,int timeout,BooleanSupplier valid,
                                  boolean data,java.util.function.LongSupplier remainingMs) throws Exception {
        if (!valid.getAsBoolean()) return "CANCELLED";
        String su = new File("/system/xbin/su").exists() ? "/system/xbin/su" : "/system/bin/su";
        String result = null;
        try {
            if(!valid.getAsBoolean())return "CANCELLED";
            Process process = new ProcessBuilder(su, "0", "/system/bin/sh", "-c", command)
                    .redirectErrorStream(true).start();
            ByteArrayOutputStream captured = new ByteArrayOutputStream();
            java.util.concurrent.atomic.AtomicBoolean overflow=new java.util.concurrent.atomic.AtomicBoolean();
            Thread reader = new Thread(() -> {
                try (InputStream input = process.getInputStream()) {
                    byte[] buffer = new byte[1024];
                    int count;
                    while ((count = input.read(buffer)) != -1) {
                        if (captured.size() + count <= 4096) captured.write(buffer, 0, count);
                        else overflow.set(true);
                    }
                } catch (Exception failure) {
                    android.util.Log.w("Purragan", "Root command output " + failure.getClass().getSimpleName());
                }
            }, "nyan-root-output");
            reader.start();
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) process.destroy();
            reader.join(1000);
            // A timed-out PackageManager operation may still finish. Its caller
            // checks the installed package before allowing another attempt.
            if (!finished) return "TIMEOUT";
            if (reader.isAlive()) return "OUTPUT_UNCONFIRMED";
            if(data && overflow.get())return "OUTPUT_LIMIT";
            String text=new String(captured.toByteArray(),StandardCharsets.UTF_8);
            result = data?parseData(text,header):parse(text,header);
            if(data && result==null && (remainingMs==null || process.exitValue()==0))return "OUTPUT_UNCONFIRMED";
            if (result == null && process.exitValue() == 0) return "UNCERTAIN";
        } catch (java.io.IOException unavailable) { result = null; }
        if (result != null && !"ROOT_REQUIRED".equals(result)) return result;
        if (!valid.getAsBoolean()) return "CANCELLED";
        String script = "# " + header + "\n" + su + " 0 /system/bin/sh -c " + quote(command) + "\nexit\n";
        String reply;
        synchronized (AdbProbe.class) {
            if(!valid.getAsBoolean())return "CANCELLED";
            if(remainingMs==null)reply=AdbProbe.applyRegion(script,new ShellPassword(context)::read,valid);
            else {
                long left=remainingMs.getAsLong();
                if(left<=0)return "CANCELLED";
                reply=AdbProbe.applyRegion(script,new ShellPassword(context)::read,valid,left);
            }
        }
        String code = data?parseData(reply,header):parse(reply, header);
        return code == null ? "ROOT_UNAVAILABLE" : code;
    }

    static String parseData(String text,String header) {
        if(text==null || text.getBytes(StandardCharsets.UTF_8).length>4096)return null;
        String prefix=header+" ";
        for(String line:text.split("\\r?\\n")) {
            if(!line.startsWith(prefix))continue;
            String body=line.substring(prefix.length());
            if("ROOT_REQUIRED".equals(body))return body;
            // The caller validates JSON, identity and field types before use.
            return body.startsWith("{") && body.endsWith("}")?body:null;
        }
        return null;
    }

    static String quote(String text) { return "'" + text.replace("'", "'\\''") + "'"; }

    static String parse(String text, String header) {
        if (text == null) return null;
        for (String line : text.split("\\r?\\n")) {
            if (line.matches(header + " [A-Z_]+")) return line.substring(header.length() + 1);
        }
        return null;
    }
}
