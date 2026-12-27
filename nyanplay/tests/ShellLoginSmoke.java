package dev.univ.nyanplay;

import java.io.*;
import java.net.Socket;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class ShellLoginSmoke {
    static final int WRITE=0x45545257, ACK=0x59414b4f;
    static void frame(OutputStream out,int type,String message) throws IOException {
        byte[] data=message.getBytes(StandardCharsets.UTF_8);
        int sum=0;
        for(byte b:data) sum+=b&255;
        out.write(ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putInt(type)
            .putInt(2).putInt(1).putInt(data.length).putInt(sum).putInt(~type).array());
        out.write(data);
    }

    static void attempt(boolean manual,boolean trusted,boolean enabled,String reply,String expected,int writes)
            throws Exception {
        ByteArrayOutputStream data=new ByteArrayOutputStream(),sent=new ByteArrayOutputStream();
        frame(data,ACK,"");
        frame(data,WRITE,"Please input ver");
        frame(data,WRITE,"ify password:");
        frame(data,ACK,"");
        frame(data,WRITE,reply);
        frame(data,WRITE,"NYAN_WIFI_RU_");
        frame(data,WRITE,"OK\r\n");
        byte[] input={65,10};
        try(Socket socket=new Socket()) {
            String result=AdbProbe.shell(socket,new DataInputStream(new ByteArrayInputStream(data.toByteArray())),
                sent,"fixture",manual?()->input:null,()->enabled,()->trusted);
            assert result.contains(expected):result;
        }
        ByteBuffer frames=ByteBuffer.wrap(sent.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        int count=0;
        while(frames.hasRemaining()) {
            int pos=frames.position(),type=frames.getInt(),size=frames.getInt(pos+12);
            frames.position(pos+24);
            byte[] body=new byte[size];
            frames.get(body);
            if(type==WRITE) assert Arrays.equals(body,count++==0?new byte[]{65,10}:"fixture\n".getBytes());
        }
        assert count==writes;
        if(manual && trusted) assert Arrays.equals(input,new byte[2]);
    }

    static boolean owner(String address,int uid) throws IOException {
        String row="  2: "+address+":15B3 "+address+":C001 01 0:0 00:0 0 "+uid+" 0 1";
        return ShellLogin.trusted(new BufferedReader(new StringReader(row)),5555,49153);
    }
    public static void main(String[] args) throws Exception {
        javax.crypto.SecretKey key=javax.crypto.KeyGenerator.getInstance("AES").generateKey();
        byte[] sample=new byte[]{42,10};
        byte[] sealed=ShellPassword.seal(key,sample);
        assert Arrays.equals(sample,ShellPassword.open(key,sealed));
        assert owner("0100007F",2000);
        assert owner("0000000000000000FFFF00000100007F",0);
        assert !owner("0100007F",10123);
        assert !owner("0200007F",0);
        attempt(false,true,true,"",ShellLogin.REQUIRED,0);
        attempt(true,false,true,"","владельца",0);
        attempt(true,true,false,"","отменена",0);
        attempt(true,true,true,"Password incorrect","не подтвердило",1);
        attempt(true,true,true,"Please input verify password:","не подтвердило",1);
        attempt(true,true,true,"\r\ncar:/ $ ","RU_OK",2);
        ShellLogin cancelled=new ShellLogin();
        cancelled.submit(null);
        byte[] late={1};
        cancelled.submit(late);
        assert late[0]==0 && cancelled.await()==null;
        System.out.println("OK shell login, socket owner, cancellation, refusal, fragmented RU reply");
    }
}
