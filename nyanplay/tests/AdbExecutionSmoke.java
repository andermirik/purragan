package dev.univ.nyanplay;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicReference;

public final class AdbExecutionSmoke {
    private static void reply(String fixture,String expected) throws Exception {
        reply("fixture-command",fixture,expected);
    }
    private static void reply(String script,String fixture,String expected) throws Exception {
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"));
            Socket client=new Socket("127.0.0.1",server.getLocalPort())) {
            AtomicReference<Throwable> failure=new AtomicReference<>();
            Thread peer=new Thread(()->{
                try(Socket socket=server.accept()) {
                    socket.setSoTimeout(2000);
                    DataInputStream in=new DataInputStream(socket.getInputStream());
                    byte[] hello=new byte[24];
                    ByteArrayOutputStream scriptBytes=new ByteArrayOutputStream();
                    while(scriptBytes.size()<script.length()+1){
                        in.readFully(hello);
                        ByteBuffer h=ByteBuffer.wrap(hello).order(ByteOrder.LITTLE_ENDIAN);
                        if(h.getInt()!=0x45545257)throw new AssertionError("Expected shell input");
                        byte[] data=new byte[h.getInt(12)];
                        in.readFully(data);
                        scriptBytes.write(data);
                        if(scriptBytes.size()<=script.length())
                            socket.getOutputStream().write(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                                .putInt(0x59414b4f).putInt(2).putInt(1).putInt(0).putInt(0).putInt(~0x59414b4f).array());
                    }
                    if(!(script+"\n").equals(scriptBytes.toString("US-ASCII")))
                        throw new AssertionError("Unexpected input");
                    byte[] out=(fixture+"\r\n").getBytes("US-ASCII");
                    int sum=0;
                    for(byte b:out)sum+=b&255;
                    socket.getOutputStream().write(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(0x45545257).putInt(2).putInt(1).putInt(out.length).putInt(sum)
                        .putInt(~0x45545257).array());
                    socket.getOutputStream().write(out);
                    byte[] ack=new byte[24];
                    in.readFully(ack);
                    if(ByteBuffer.wrap(ack).order(ByteOrder.LITTLE_ENDIAN).getInt()!=0x59414b4f)
                        throw new AssertionError("Missing output ACK");
                } catch(Throwable e) {failure.set(e);}
            });
            peer.start();
            Method method=AdbProbe.class.getDeclaredMethod("execute",Socket.class,DataInputStream.class,
                OutputStream.class,int.class,String.class);
            method.setAccessible(true);
            String actual=(String)method.invoke(null,client,new DataInputStream(client.getInputStream()),
                client.getOutputStream(),2,script);
            peer.join(3000);
            if(peer.isAlive() || failure.get()!=null || !actual.equals(expected))
                throw new AssertionError(actual,failure.get());
        }
    }

    public static void main(String[] args) throws Exception {
        reply("NYAN_WIFI_RU_OK","RU_OK");
        reply("NYAN_WIFI_RU_OK_ROOT","RU_OK_ROOT");
        reply("NYAN_WIFI_RU_OK_SHELL","RU_OK_SHELL");
        reply("NYAN_WIFI_PROFILE_READ","Не удалось прочитать профиль точки. Проверьте право OVERRIDE_WIFI_CONFIG.");
        reply("NYAN_WIFI_PROFILE_WRITE","Android не подтвердил запись выбранного диапазона.");
        reply("NYAN_WIFI_PROFILE_VERIFY","Выбранный диапазон не подтверждён повторным чтением.");
        reply("NYAN_WIFI_DENIED","Оболочка не подтвердила установку RU");
        reply("# NYAN_HOOK\nfixture", "NYAN_WIFI_RU_OK\r\nNYAN_HOOK READY_ENABLED", "NYAN_HOOK READY_ENABLED");
        reply("# NYAN_HOOK\nfixture", "NYAN_HOOK ROOT_REQUIRED", "NYAN_HOOK ROOT_REQUIRED");
        reply("# NYAN_INTERNET\nfixture", "NYAN_WIFI_RU_OK\r\nNYAN_INTERNET OK", "NYAN_INTERNET OK");
        for(String result:new String[]{"ROOT_REQUIRED","{\"ok\":true}","{\"ok\":false}","{\"resident\":true}"}){
            String expected="VOICE "+result;
            reply("# VOICE\nfixture"+new String(new char[520]).replace((char)0,'x'),"NYAN_WIFI_RU_OK\r\nVOICE {}\r\n"+expected,expected);
        }
        String clock="NYAN_TIME {\"zone\":\"Europe/Moscow\"}";
        reply("# NYAN_TIME\nfixture","NYAN_WIFI_RU_OK\r\n"+clock,clock);
        String eq="NYAN_BT_EQ {\"bt\":\"142|H T:49:00000001:00000003:44100:3 |142\"}";
        reply("# NYAN_BT_EQ\nfixture","NYAN_WIFI_RU_OK\r\n"+eq,eq);
        String stock=StockPreference.HEADER+" "+StockPreference.YES;
        reply("# "+StockPreference.HEADER+"\nfixture",eq+"\r\nNYAN_WIFI_RU_OK\r\n"+stock,stock);
        String other=StockPreference.HEADER+" {\"bluetooth\":false}";
        reply("# "+StockPreference.HEADER+"\nfixture",other,other);
        System.out.println("OK shell transport: RU accepted, wrong band and permission refusal");
    }
}
