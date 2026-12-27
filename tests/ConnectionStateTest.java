package dev.fio.livi;

public class ConnectionStateTest {
    public static void main(String[] args) {
        ConnectionState s=new ConnectionState();
        s.projection(0,false,false);
        assert s.takeFailure(true)==null;
        s.projection(1,false,false);
        s.projection(0,false,false);
        assert s.takeFailure(false)==null;
        assert "video".equals(s.takeFailure(true));
        assert s.takeFailure(true)==null;
        s.projection(1,false,false);
        s.projection(1,true,false);
        s.projection(1,false,false);
        s.projection(0,false,false);
        assert s.takeFailure(true)==null;
        s.projection(1,false,false);
        s.cancelAttempt();
        s.projection(0,false,false);
        assert s.takeFailure(true)==null;
        s.bluetooth(false,false);
        assert s.takeFailure(false)==null;
        assert "bluetooth".equals(s.takeFailure(true));
        s.bluetooth(false,false);
        s.projection(1,true,false);
        assert s.takeFailure(true)==null;
        s.projection(0,false,true);
        s.bluetooth(false,true);
        assert s.takeFailure(true)==null;
        System.out.println("OK idle, failed setup, pending error, disconnect, restart, recovery, service menu");
    }
}
