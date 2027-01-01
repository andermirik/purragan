package dev.univ.nyanplay;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

final class AdbProbe {
    static final String TCP_TIMEOUT="Нет ответа TCP за 1,5 с. Повторите проверку после загрузки ГУ.";
    static final String TCP_FAILED="TCP-соединение не установлено. Проверьте порт и состояние службы adbd.";
    static final String LOGIN_FAILED="ГУ не подтвердило вход в shell";
    private static final String ALIAS = "nyanplay-local-adb-test";
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f;
    private static final int OKAY = 0x59414b4f, WRTE = 0x45545257, CLSE = 0x45534c43;
    private static final int STLS = 0x534c5453;
    private static final byte[] EMPTY = new byte[0];
    private static final byte[] SHA1_INFO = {
        0x30,0x21,0x30,0x09,0x06,0x05,0x2b,0x0e,0x03,0x02,0x1a,0x05,0x00,0x04,0x14
    };
    private static final Pattern PASSWORD = Pattern.compile(
        "(?im)(password|passphrase|пароль|密码|login)[^\\r\\n]{0,80}[:：>]");
    private static final Pattern PROMPT = Pattern.compile("(?m)^[^\\r\\n]{0,160}[#$] ?\\z");

    private static final class Packet {
        final int type, arg, remote;
        final byte[] data;
        Packet(int type,int arg,int remote,byte[] data) {
            this.type=type;
            this.arg=arg;
            this.remote=remote;
            this.data=data;
        }
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static void send(OutputStream out,int type,int a,int b,byte[] data) throws IOException {
        int sum=0;
        for(byte v:data) sum+=v&255;
        out.write(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(type).putInt(a).putInt(b).putInt(data.length).putInt(sum).putInt(~type).array());
        out.write(data);
        out.flush();
    }

    private static Packet read(DataInputStream in) throws IOException {
        byte[] raw=new byte[24];
        in.readFully(raw);
        ByteBuffer h=ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        int type=h.getInt(), a=h.getInt(), b=h.getInt(), size=h.getInt(), checksum=h.getInt();
        if(h.getInt()!=~type || size<0 || size>4096) throw new IOException("ADB frame");
        byte[] data=new byte[size];
        in.readFully(data);
        int sum=0;
        for(byte v:data) sum+=v&255;
        if(sum!=checksum) throw new IOException("ADB checksum");
        return new Packet(type,a,b,data);
    }

    private static Packet next(Socket socket,DataInputStream in,long until) throws IOException {
        long left=TimeUnit.NANOSECONDS.toMillis(until-System.nanoTime());
        if(left<=0) throw new SocketTimeoutException();
        socket.setSoTimeout((int)Math.min(left,Integer.MAX_VALUE));
        return read(in);
    }

    private static byte[] publicKey(RSAPublicKey key) {
        BigInteger n=key.getModulus(), radix=BigInteger.ONE.shiftLeft(32);
        if(n.bitLength()!=2048) throw new IllegalArgumentException("Expected RSA 2048");
        ByteBuffer wire=ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        wire.putInt(64).putInt(n.modInverse(radix).negate().intValue());
        for(BigInteger number:new BigInteger[]{n,BigInteger.ONE.shiftLeft(4096).mod(n)}) {
            for(int i=0;i<64;i++) wire.putInt(number.shiftRight(i*32).intValue());
        }
        if(key.getPublicExponent().bitLength()>32) throw new IllegalArgumentException("ADB exponent");
        wire.putInt(key.getPublicExponent().intValue());
        return ascii(Base64.encodeToString(wire.array(),Base64.NO_WRAP)+" Purragan-ADB-test\0");
    }

    private static KeyStore.PrivateKeyEntry key(boolean enroll) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if(!store.containsAlias(ALIAS) && enroll) {
            KeyPairGenerator gen=KeyPairGenerator.getInstance("RSA","AndroidKeyStore");
            gen.initialize(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build());
            gen.generateKeyPair();
        }
        return (KeyStore.PrivateKeyEntry)store.getEntry(ALIAS,null);
    }

    private static boolean challenge(Packet p) {
        return p.type==AUTH && p.arg==1 && p.data.length==20;
    }

    static String run(boolean enroll) {
        int port=AdbStartup.currentPort();
        return "127.0.0.1:"+port+" · "+run(enroll,port);
    }

    static String run(boolean enroll,int port) {
        return run(enroll,port,null,null,null);
    }

    static synchronized String microphone(int channel,int expected,int value,java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready) {
        return run(false,AdbStartup.currentPort(),MicControls.command(channel,expected,value),login,ready);
    }

    static synchronized String hfpGain(boolean opening,int owned,boolean disabling,
            java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready) {
        return run(false,AdbStartup.currentPort(),MicControls.gainCommand(opening,owned,disabling),login,ready);
    }

    static String applyRegion(String script,java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready) {
        return run(false,AdbStartup.currentPort(),script,login,ready);
    }

    static String applyRegion(String script,java.util.function.Supplier<byte[]> login,
                              java.util.function.BooleanSupplier ready,long remainingMs) {
        if(remainingMs<=0 || !ready.getAsBoolean())return "CANCELLED";
        return run(false,AdbStartup.currentPort(),script,login,ready,remainingMs);
    }

    private static String run(boolean enroll,int port,String script,java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready) {
        return run(enroll,port,script,login,ready,0);
    }

    private static String run(boolean enroll,int port,String script,java.util.function.Supplier<byte[]> login,
                              java.util.function.BooleanSupplier ready,long remainingMs) {
        return runLazy(enroll,port,script==null?null:()->script,login,ready,remainingMs);
    }

    static String clock(java.util.function.Supplier<String> script,java.util.function.Supplier<byte[]> login,
                        java.util.function.BooleanSupplier ready,long remainingMs) {
        if(remainingMs<=0 || !ready.getAsBoolean())return "CANCELLED";
        return runLazy(false,AdbStartup.currentPort(),script,login,ready,remainingMs);
    }

    private static String runLazy(boolean enroll,int port,java.util.function.Supplier<String> script,
                                  java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready,long remainingMs) {
        String result="Локальный TCP недоступен";
        java.util.Timer deadline=null;
        try(Socket socket=new Socket()) {
            // A single deadline covers all stages, including a stalled socket.
            if(remainingMs>0) {
                deadline=new java.util.Timer("nyan-query-deadline",true);
                deadline.schedule(new java.util.TimerTask(){
                    public void run(){try{socket.close();}catch(IOException ignored){}}
                },remainingMs);
            }
            try {
                socket.connect(new InetSocketAddress("127.0.0.1",port),1500);
            } catch(ConnectException refused) {
                return TCP_FAILED;
            } catch(SocketTimeoutException timeout) {
                return TCP_TIMEOUT;
            } catch(SecurityException denied) {
                return "Android запретил локальное TCP-соединение.";
            }
            result="TCP доступен. Ответ ADB не получен";
            DataInputStream in=new DataInputStream(socket.getInputStream());
            OutputStream out=socket.getOutputStream();
            send(out,CNXN,0x01000000,4096,ascii("host::\0"));
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(7);
            Packet p=next(socket,in,until);
            if(p.type==STLS) return "TCP доступен. Служба требует другой режим сопряжения";
            if(p.type==CNXN) {
                if(!ShellLogin.trusted(socket)) return "Не удалось проверить владельца локального ADB";
                return shellLazy(socket,in,out,script,login,ready,()->ShellLogin.trusted(socket))
                        .replace("Ключ принят", "ADB без запроса ключа");
            }
            if(!challenge(p)) return "TCP доступен. Служба не ответила штатным запросом ADB";
            result="TCP доступен. Ошибка ключа ADB";
            KeyStore.PrivateKeyEntry pair=key(enroll);
            if(pair==null) return "TCP доступен. Сначала подтвердите ключ";
            Signature signer=Signature.getInstance("NONEwithRSA");
            signer.initSign(pair.getPrivateKey());
            signer.update(SHA1_INFO);
            signer.update(p.data);
            send(out,AUTH,2,0,signer.sign());
            result="TCP доступен. Ответ на подпись не получен";
            p=next(socket,in,until);
            if(challenge(p)) {
                if(!enroll) return "TCP доступен. Сохранённый ключ не принят";
                send(out,AUTH,3,0,publicKey((RSAPublicKey)pair.getCertificate().getPublicKey()));
                result="TCP доступен. Подтверждение ключа не получено";
                try {
                    socket.setSoTimeout(55000);
                    p=read(in);
                } catch(SocketTimeoutException timeout) { return result; }
            }
            if(p.type!=CNXN) return "TCP доступен. Ключ не подтверждён";
            return shellLazy(socket,in,out,script,login,ready,()->ShellLogin.trusted(socket));
        } catch(Exception error) { return result+" ("+error.getClass().getSimpleName()+")"; }
        finally {if(deadline!=null)deadline.cancel();}
    }

    static String shell(Socket socket,DataInputStream in,OutputStream out,String script,
                        java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready,
                        java.util.function.BooleanSupplier trusted) {
        return shellLazy(socket,in,out,script==null?null:()->script,login,ready,trusted);
    }

    private static String shellLazy(Socket socket,DataInputStream in,OutputStream out,java.util.function.Supplier<String> script,
                        java.util.function.Supplier<byte[]> login,java.util.function.BooleanSupplier ready,
                        java.util.function.BooleanSupplier trusted) {
        String result="TCP доступен. Ключ принят. Приглашение shell не получено";
        try {
            send(out,OPEN,1,0,ascii("shell:\0"));
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            int remote=0;
            boolean submitted=false;
            for(int i=0;i<24;i++) {
                Packet p=next(socket,in,until);
                if(p.remote!=1) return result;
                if(p.type==CLSE) return "TCP доступен. Ключ принят. Служба закрыла shell";
                if(p.type==OKAY) {
                    remote=p.arg;
                    continue;
                }
                if(p.type!=WRTE || remote==0 || p.arg!=remote) return result;
                send(out,OKAY,1,remote,EMPTY);
                output.write(p.data);
                if(output.size()>8192) break;
                String visible=new String(output.toByteArray(),StandardCharsets.UTF_8)
                    .replaceAll("\\x1b\\[[0-?]*[ -/]*[@-~]","");
                if(submitted && ShellLogin.FAILED.matcher(visible).find())
                    return LOGIN_FAILED;
                if(ShellLogin.VERIFY.matcher(visible).find()) {
                    if(login==null) return ShellLogin.REQUIRED;
                    if(!trusted.getAsBoolean()) return "Не удалось проверить владельца ADB. Пароль не отправлен";
                    byte[] answer=login.get();
                    if(answer==null) return ShellLogin.CANCELLED;
                    try {
                        if(!ready.getAsBoolean()) return "Подготовка отменена";
                        send(out,WRTE,1,remote,answer);
                    } finally { java.util.Arrays.fill(answer,(byte)0); }
                    submitted=true;
                    output.reset();
                    until=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
                    result=LOGIN_FAILED;
                    continue;
                }
                if(PASSWORD.matcher(visible).find()) {
                    send(out,CLSE,1,remote,EMPTY);
                    return "TCP доступен. Ключ принят. Shell просит отдельный ввод";
                }
                if(PROMPT.matcher(visible).find()) {
                    if(script!=null) {
                        if(!ready.getAsBoolean()) return "Подготовка отменена";
                        result="Shell не вернула результат операции";
                        return execute(socket,in,out,remote,script.get());
                    }
                    send(out,CLSE,1,remote,EMPTY);
                    return "TCP доступен. Ключ принят. Приглашение shell появилось без ввода";
                }
            }
            return result;
        } catch(Exception error) { return result+" ("+error.getClass().getSimpleName()+")"; }
    }
    private static String execute(Socket socket,DataInputStream in,OutputStream out,
                                  int remote,String script) throws Exception {
        byte[] bytes=ascii(script+"\n");
        boolean voice=script.startsWith("# VOICE\n");
        String dataHeader=script.startsWith("# NYAN_HAL\n")?"NYAN_HAL":
                script.startsWith("# NYAN_TIME\n")?"NYAN_TIME":
                script.startsWith("# NYAN_BT_EQ\n")?"NYAN_BT_EQ":
                script.startsWith("# "+StockPreference.HEADER+"\n")?StockPreference.HEADER:null;
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos("NYAN_HAL".equals(dataHeader)?12:dataHeader!=null?4:45);
        int offset=0;
        boolean writable=true;
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        while(System.nanoTime()<deadline) {
            if(writable && offset<bytes.length) {
                int count=Math.min(512,bytes.length-offset);
                send(out,WRTE,1,remote,java.util.Arrays.copyOfRange(bytes,offset,offset+count));
                offset+=count;
                writable=false;
            }
            Packet p=next(socket,in,deadline);
            if(p.remote!=1 || p.arg!=remote) return "ADB изменил канал";
            if(p.type==OKAY) {
                writable=true;
                continue;
            }
            if(p.type==CLSE) return "Shell закрыл канал до получения результата";
            if(p.type!=WRTE) return "Неожиданный ответ оболочки";
            send(out,OKAY,1,remote,EMPTY);
            output.write(p.data);
            if(output.size()>65536) return "Ответ оболочки превысил лимит";
            String text=new String(output.toByteArray(),StandardCharsets.UTF_8);
            int end=text.lastIndexOf('\n');
            if(end<0) continue;
            for(String line:text.substring(0,end+1).split("\r?\n")) {
                if(voice){
                    if(line.equals("VOICE ROOT_REQUIRED") || line.equals("VOICE {\"ok\":true}") ||
                            line.equals("VOICE {\"ok\":false}") || line.equals("VOICE {\"resident\":true}"))return line;
                    continue;
                }
                if(dataHeader!=null) {
                    if(line.startsWith(dataHeader+" {") && line.endsWith("}"))return line;
                    continue;
                }
                if(script.startsWith("# NYAN_LAUNCH\n")) {
                    if(line.startsWith("NYAN_LAUNCH "))return line;
                    continue;
                }
                if(script.startsWith("# NYAN_HOOK\n") || script.startsWith("# NYAN_RECEIVER\n") || script.startsWith("# NYAN_INTERNET\n")) {
                    if(line.matches("NYAN_(HOOK|RECEIVER|INTERNET) [A-Z_]+")) return line;
                    continue;
                }
                if(script.startsWith(MicControls.HEADER)) {
                    if(line.startsWith("NYAN_MIC ")) return line;
                    continue;
                }
                if(line.equals("NYAN_WIFI_CHECK_READY")) return "CHECK_READY";
                if(line.equals("NYAN_WIFI_CHECK_OFF")) return "CHECK_OFF";
                if(line.equals("NYAN_WIFI_CHECK_MISMATCH")) return "CHECK_MISMATCH";
                if(line.equals("NYAN_WIFI_24_OK")) return "24_OK";
                if(line.equals("NYAN_WIFI_24_OK_ACTIVE")) return "24_OK_ACTIVE";
                if(line.equals("NYAN_WIFI_RU_OK_ACTIVE")) return "RU_OK_ACTIVE";
                if(line.equals("NYAN_WIFI_ROLLBACK_OK")) return "Подготовка не удалась. Android подтвердил включение прежнего профиля. Проверьте сеть";
                if(line.equals("NYAN_WIFI_ROLLBACK_FAILED")) return "Подготовка не удалась. Восстановление точки не подтверждено";
                if(line.equals("NYAN_WIFI_RU_OK_SYSTEM")) return "RU_OK_SYSTEM";
                if(line.equals("NYAN_WIFI_RU_OK_ROOT")) return "RU_OK_ROOT";
                if(line.equals("NYAN_WIFI_RU_OK_SHELL")) return "RU_OK_SHELL";
                if(line.equals("NYAN_WIFI_RU_OK")) return "RU_OK";
                if(line.equals("NYAN_WIFI_PROFILE_READ")) return "Не удалось прочитать профиль точки. Проверьте право OVERRIDE_WIFI_CONFIG.";
                if(line.equals("NYAN_WIFI_PROFILE_WRITE")) return "Android не подтвердил запись выбранного диапазона.";
                if(line.equals("NYAN_WIFI_PROFILE_VERIFY")) return "Выбранный диапазон не подтверждён повторным чтением.";
                if(line.equals("NYAN_WIFI_AP_ACTIVE")) return "Точка не завершила смену состояния. Повторите подготовку";
                if(line.equals("NYAN_WIFI_WRONG_BUILD")) return "Тест рассчитан на сохранённую прошивку UNI-V";
                if(line.equals("NYAN_WIFI_DENIED") || line.equals("NYAN_WIFI_RU_FAILED"))
                    return "Оболочка не подтвердила установку RU";
            }
        }
        return "Не получен результат операции";
    }

}
