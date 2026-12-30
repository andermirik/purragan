package dev.univ.nyanplay;

import java.io.*;
import java.net.*;
import java.nio.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

public final class AdbProbeSmoke {
    private static void reply(int command,boolean malformed,String expected) throws Exception {
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) {
            AtomicReference<Throwable> failure=new AtomicReference<>();
            Thread peer=new Thread(()->{
                try(Socket socket=server.accept()) {
                    socket.setSoTimeout(2000);
                    DataInputStream in=new DataInputStream(socket.getInputStream());
                    byte[] hello=new byte[24];
                    in.readFully(hello);
                    ByteBuffer h=ByteBuffer.wrap(hello).order(ByteOrder.LITTLE_ENDIAN);
                    if (h.getInt()!=0x4e584e43) throw new AssertionError("Expected ADB hello");
                    in.readFully(new byte[h.getInt(12)]);
                    byte[] response=ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                        .putInt(command).putInt(0).putInt(0).putInt(0).putInt(0)
                        .putInt(malformed ? 0 : ~command).array();
                    socket.getOutputStream().write(response);
                    if(in.read()!=-1) throw new AssertionError("Unexpected client frames");
                } catch(Throwable e) { failure.set(e); }
            });
            peer.start();
            String actual=AdbProbe.run(false,server.getLocalPort());
            peer.join(TimeUnit.SECONDS.toMillis(4));
            if(peer.isAlive() || failure.get()!=null || !actual.contains(expected))
                throw new AssertionError(actual,failure.get());
        }
    }

    private static void stalledQuery() throws Exception {
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
            java.lang.reflect.Method method=AdbProbe.class.getDeclaredMethod("run",boolean.class,int.class,
                    String.class,java.util.function.Supplier.class,java.util.function.BooleanSupplier.class,long.class);
            method.setAccessible(true);
            long start=System.nanoTime();
            method.invoke(null,false,server.getLocalPort(),"fixture",null,(java.util.function.BooleanSupplier)()->true,150L);
            long duration=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start);
            assert duration>=100 && duration<3000:"stalled read blocked the shared channel: "+duration;
        }
    }

    public static void main(String[] args) throws Exception {
        stalledQuery();
        reply(0x4e584e43,false,"владельца локального ADB");
        reply(0x534c5453,false,"другой режим");
        reply(0x4e584e43,true,"IOException");
        reply(0x12345678,false,"не ответила");
        System.out.println("OK: unauthenticated, STLS, malformed and unrecognized frames");
    }
}
