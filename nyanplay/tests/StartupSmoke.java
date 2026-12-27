package dev.univ.nyanplay;

public class StartupSmoke {
    public static void main(String[] args) throws Exception {
        assert !Startup.needsPreparation(AdbProbe.LOGIN_FAILED,false);
        assert !Startup.needsPreparation("CHECK_READY",true);
        assert Startup.needsPreparation("CHECK_READY",false);
        assert Startup.needsPreparation("CHECK_MISMATCH",true);
        assert Startup.needsPreparation("CHECK_OFF",false);
        int[] calls={0};
        String ready=Startup.connect(true,()->++calls[0]==1?AdbProbe.TCP_FAILED:
            calls[0]==2?AdbProbe.TCP_TIMEOUT:"RU_OK_ACTIVE",()->true);
        assert "RU_OK_ACTIVE".equals(ready) && calls[0]==3;
        for(String end:new String[]{"RU_OK_SYSTEM",AdbProbe.LOGIN_FAILED,"Отказ Android","CHECK_MISMATCH"}) {
            assert Startup.connect(true,()->end,()->{throw new AssertionError();}).equals(end);
        }
        assert Startup.connect(false,()->AdbProbe.TCP_FAILED,()->{throw new AssertionError();}).equals(AdbProbe.TCP_FAILED);
        assert Startup.connect(true,()->AdbProbe.TCP_FAILED,()->false)==null;
        calls[0]=0;
        assert Startup.connect(true,()->{calls[0]++;return AdbProbe.TCP_FAILED;},()->true).equals(AdbProbe.TCP_FAILED);
        assert calls[0]==16;
        System.out.println("OK boot connection: delayed service, no replay after login, manual, cancellation, bounded wait");
    }
}
