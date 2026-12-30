package dev.univ.nyanplay;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.JSONObject;

final class LaunchControlBridge {
    private static final ExecutorService worker=Executors.newSingleThreadExecutor();
    private static final String HEADER="NYAN_LAUNCH";

    static void request(Context context,String action,JSONObject previous,long expiresMs,BooleanSupplier valid,Consumer<JSONObject> result) {
        Context app=context.getApplicationContext();
        final String snapshot=previous==null?null:previous.toString();
        worker.execute(()->{
            JSONObject answer;
            String seq=UUID.randomUUID().toString();
            boolean dispatched=false;
            try {
                JSONObject last=snapshot==null?null:new JSONObject(snapshot);
                if(!Runner.action(action))answer=Runner.reply(null,seq,"rejected","INVALID_ACTION");
                else if(!valid.getAsBoolean())answer=Runner.reply(null,seq,"rejected","CANCELLED_BEFORE_DISPATCH");
                else {
                    String instance="-",raw="-";
                    if(!"read".equals(action)) {
                        if(last==null || !Runner.uuid(last.optString("instance")) || !Runner.raw(last.opt("raw"))) {
                            answer=Runner.reply(null,seq,"rejected","READ_REQUIRED");
                            post(result,answer);return;
                        }
                        if(!Runner.currentCommands(last)) {
                            answer=Runner.reply(null,seq,"rejected","BACKEND_UPDATE_REQUIRED");
                            post(result,answer);return;
                        }
                        instance=last.getString("instance");raw=Integer.toString(last.getInt("raw"));
                    }
                    long expires=Math.min(expiresMs,SystemClock.elapsedRealtime()+6000);
                    String command="if [ \"$(id -u)\" != 0 ]; then echo NYAN_LAUNCH ROOT_REQUIRED; else CLASSPATH="
                            +DeviceShell.quote(app.getApplicationInfo().sourceDir)
                            +" /system/bin/app_process /system/bin "
                            +DeviceShell.quote("dev.univ.nyanplay.LaunchControlBridge$Runner")+" "
                            +DeviceShell.quote(action)+" "+DeviceShell.quote(instance)+" "+DeviceShell.quote(raw)
                            +" "+DeviceShell.quote(seq)+" "+expires+"; fi";
                    if(!valid.getAsBoolean())answer=Runner.reply(instance,seq,"rejected","CANCELLED_BEFORE_DISPATCH");
                    else {
                        dispatched=true;
                        String frame=DeviceShell.readData(app,command,HEADER,"read".equals(action)?22:12,valid);
                        if("CANCELLED".equals(frame))answer=Runner.reply(instance,seq,"rejected","CANCELLED_BEFORE_DISPATCH");
                        // Cancellation prevents dispatch, but a write already sent can complete after Back.
                        // Preserve the verified response for the owner of the closing session.
                        else if("read".equals(action)&&!valid.getAsBoolean())answer=Runner.reply(instance,seq,"unknown","RESULT_NOT_OBSERVED");
                        else if(frame!=null && frame.startsWith("{")) {
                            JSONObject state=new JSONObject(frame);
                            if(!seq.equals(state.optString("seq")))answer=Runner.reply(instance,seq,"unknown","REPLY_ID_MISMATCH");
                            else if(!"read".equals(action) && !instance.equals(state.optString("instance")))
                                answer=Runner.reply(instance,seq,"unknown","INSTANCE_CHANGED");
                            else {
                                JSONObject checked=Runner.clean(state);
                                String kind=checked.optString("kind");
                                boolean read="read".equals(action);
                                boolean unsuccessful="unknown".equals(kind)||"rejected".equals(kind);
                                boolean expected=read?"read".equals(kind):"confirmed".equals(kind)
                                        && Runner.raw(checked.opt("raw")) && checked.getInt("raw")==("on".equals(action)?1:2);
                                answer=unsuccessful||expected?checked:Runner.reply(instance,seq,"unknown","REPLY_STATE_MISMATCH");
                            }
                        } else answer=Runner.reply(instance,seq,"unknown","ROOT_UNAVAILABLE".equals(frame)?"ROOT_UNAVAILABLE":"RESULT_UNCONFIRMED");
                    }
                }
            } catch(Exception failure) {
                android.util.Log.w("Purragan","Launch bridge "+failure.getClass().getSimpleName());
                answer=Runner.reply(null,seq,dispatched?"unknown":"rejected",dispatched?"RESULT_UNCONFIRMED":"INVALID_REQUEST");
            }
            post(result,answer);
        });
    }
    private static void post(Consumer<JSONObject> result,JSONObject answer) {
        new Handler(Looper.getMainLooper()).post(()->result.accept(answer));
    }

    // Loaded independently by app_process. This class has no Looper, Activity or outer-class dependency.
    public static final class Runner {
        private static final File ROOT=new File("/data/local/tmp/nyanplay-hook");
        private static final File DIRECTORY=new File(ROOT,"control");
        private static final File STATE=new File(DIRECTORY,"launch-state.json");
        private static final File REQUEST=new File(DIRECTORY,"launch-request.json");
        static boolean uuid(String value) {
            if(value==null || !value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))return false;
            try{return UUID.fromString(value).toString().equals(value);}catch(IllegalArgumentException e){return false;}
        }
        static boolean action(String value){return "read".equals(value)||"on".equals(value)||"off".equals(value);}
        static boolean raw(Object value){return value instanceof Number && (((Number)value).doubleValue()==1 || ((Number)value).doubleValue()==2);}
        private static final int COMMAND_VERSION=3;
        static boolean currentCommands(JSONObject state){
            Object version=state.opt("commandVersion");
            return version instanceof Number && ((Number)version).doubleValue()==COMMAND_VERSION;
        }
        static JSONObject reply(String instance,String seq,String kind,String reason) {
            JSONObject out=new JSONObject();
            try {
                out.put("instance",uuid(instance)?instance:JSONObject.NULL).put("seq",seq==null?JSONObject.NULL:seq)
                   .put("kind",kind).put("raw",JSONObject.NULL).put("acc",JSONObject.NULL)
                   .put("capability",JSONObject.NULL).put("at",SystemClock.elapsedRealtime());
                if(reason!=null)out.put("reason",reason);
            } catch(Exception impossible){throw new IllegalStateException(impossible);}
            return out;
        }
        static JSONObject clean(JSONObject state) throws Exception {
            String kind=state.optString("kind");
            if(!kind.matches("idle|read|confirmed|rejected|unknown|pending"))throw new IOException();
            String instance=state.optString("instance");
            String seq=state.optString("seq");
            boolean localError=state.isNull("instance") && ("unknown".equals(kind)||"rejected".equals(kind));
            if((!uuid(instance) && !localError) || (!state.isNull("seq") && !uuid(seq)))throw new IOException();
            JSONObject out=reply(instance,state.isNull("seq")?null:seq,kind,null);
            if(currentCommands(state))out.put("commandVersion",COMMAND_VERSION);
            if(raw(state.opt("raw")))out.put("raw",state.getInt("raw"));
            Object acc=state.opt("acc");
            if(acc instanceof Boolean)out.put("acc",acc);
            Object capability=state.opt("capability");
            if(capability instanceof Number && (((Number)capability).doubleValue()==0 || ((Number)capability).doubleValue()==1))
                out.put("capability",((Number)capability).intValue());
            Object at=state.opt("at");if(at instanceof Number)out.put("at",at);
            String reason=state.optString("reason");
            if(reason.matches("[A-Z_]{1,48}"))out.put("reason",reason);
            if(out.toString().getBytes(StandardCharsets.UTF_8).length>3500)throw new IOException();
            return out;
        }
        private static boolean plain(File file) throws IOException {
            return !Files.isSymbolicLink(file.toPath()) && file.getCanonicalFile().equals(file.getAbsoluteFile());
        }
        private static JSONObject state() throws Exception {
            if(!plain(DIRECTORY)||!plain(STATE)||!DIRECTORY.isDirectory()||!STATE.isFile()||STATE.length()>3500)throw new IOException();
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            try(java.nio.channels.SeekableByteChannel input=Files.newByteChannel(STATE.toPath(),
                    java.nio.file.StandardOpenOption.READ,java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                java.nio.ByteBuffer buffer=java.nio.ByteBuffer.allocate(512);int count;
                while((count=input.read(buffer))!=-1) {
                    if(data.size()+count>3500)throw new IOException();
                    data.write(buffer.array(),0,count);buffer.clear();
                }
            }
            return new JSONObject(new String(data.toByteArray(),StandardCharsets.UTF_8));
        }
        private static void command(String... args) throws Exception {
            Process p=new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(new File("/dev/null")).start();
            if(!p.waitFor(2,java.util.concurrent.TimeUnit.SECONDS)){p.destroy();throw new IOException();}
            if(p.exitValue()!=0)throw new IOException();
        }
        private static void publish(JSONObject request,String seq) throws Exception {
            File temp=new File(ROOT,".launch-"+seq+".tmp");
            if(!plain(ROOT)||!ROOT.isDirectory()||!plain(DIRECTORY)||!plain(REQUEST)||!plain(temp)||!temp.createNewFile())throw new IOException();
            try {
                try(FileOutputStream output=new FileOutputStream(temp)) {
                    output.write(request.toString().getBytes(StandardCharsets.UTF_8));output.getFD().sync();
                }
                command("/system/bin/chown","1000:1000",temp.getAbsolutePath());
                command("/system/bin/chmod","0640",temp.getAbsolutePath());
                if(!temp.renameTo(REQUEST))throw new IOException();
            } finally {temp.delete();}
        }
        static JSONObject resultFor(JSONObject state,String instance,String seq) throws Exception {
            if(!instance.equals(state.optString("instance")))return reply(instance,seq,"unknown","INSTANCE_CHANGED");
            if(seq.equals(state.optString("seq"))) {
                if(!"pending".equals(state.optString("kind")))return clean(state);
                return null;
            }
            JSONObject rejection=state.optJSONObject("rejection");
            if(rejection!=null && seq.equals(rejection.optString("seq")) && "rejected".equals(rejection.optString("kind"))) {
                String reason=rejection.optString("reason");
                JSONObject out=reply(instance,seq,"rejected",reason.matches("[A-Z_]{1,48}")?reason:"REQUEST_REJECTED");
                return out;
            }
            return null;
        }
        public static void main(String[] args) {
            String instance=null,seq=null;
            boolean submitted=false;
            JSONObject result;
            try {
                if(args.length!=5 || !action(args[0]) || !uuid(args[3]))throw new IllegalArgumentException();
                String action=args[0];instance=args[1];seq=args[3];
                boolean read="read".equals(action);
                int expected="-".equals(args[2])?0:Integer.parseInt(args[2]);
                long expires=Long.parseLong(args[4]);
                if(!read && (!uuid(instance)||(expected!=1 && expected!=2)))throw new IllegalArgumentException();
                if(android.os.Process.myUid()!=0){System.out.println("NYAN_LAUNCH ROOT_REQUIRED");return;}
                JSONObject current=null;
                long ready=SystemClock.elapsedRealtime()+(read?10000:0);
                do {
                    try{current=state();break;}catch(Exception missing){if(SystemClock.elapsedRealtime()>=ready)break;}
                    SystemClock.sleep(120);
                }while(true);
                if(current==null)result=reply(instance,seq,"unknown","BACKEND_NOT_READY");
                else {
                    String actual=current.optString("instance");
                    if(!uuid(actual))throw new IOException();
                    if(read){instance=actual;expires=SystemClock.elapsedRealtime()+6000;}
                    if(!instance.equals(actual))result=reply(instance,seq,"rejected","INSTANCE_CHANGED");
                    else if(!read && !currentCommands(current))result=reply(instance,seq,"rejected","BACKEND_UPDATE_REQUIRED");
                    else if(SystemClock.elapsedRealtime()>=expires)result=reply(instance,seq,"rejected","EXPIRED");
                    else if(!read && (!raw(current.opt("raw")) || current.getInt("raw")!=expected))
                        result=reply(instance,seq,"rejected","STALE_STATE");
                    else {
                        JSONObject request=new JSONObject().put("instance",instance).put("seq",seq).put("action",action)
                                .put("expires",expires).put("expectedRaw",read?JSONObject.NULL:expected);
                        publish(request,seq);submitted=true;
                        long until=SystemClock.elapsedRealtime()+7000;
                        result=null;
                        while(SystemClock.elapsedRealtime()<until) {
                            result=resultFor(state(),instance,seq);
                            if(result!=null)break;
                            SystemClock.sleep(100);
                        }
                        if(result==null)result=reply(instance,seq,"unknown","READBACK_TIMEOUT");
                    }
                }
            } catch(Exception failure) {
                result=reply(instance,seq,submitted?"unknown":"rejected",submitted?"RESULT_UNCONFIRMED":"REQUEST_NOT_DISPATCHED");
            }
            System.out.println("NYAN_LAUNCH "+result.toString());
        }
    }
}
