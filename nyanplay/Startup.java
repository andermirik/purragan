package dev.univ.nyanplay;

import java.util.function.Supplier;

final class Startup {
    interface Wait {boolean next() throws InterruptedException;}

    private static boolean unavailable(String result) {
        return AdbProbe.TCP_FAILED.equals(result) || AdbProbe.TCP_TIMEOUT.equals(result);
    }

    static boolean needsPreparation(String result,boolean ap) {
        return unavailable(result) || "CHECK_OFF".equals(result) || "CHECK_MISMATCH".equals(result)
                || ("CHECK_READY".equals(result) && !ap);
    }

    // A failed TCP connect cannot have sent a login or modified a hotspot.
    static String connect(boolean boot,Supplier<String> start,Wait wait) throws InterruptedException {
        String result=start.get();
        for(int i=0;boot && i<15 && unavailable(result);i++) {
            if(!wait.next())return null;
            result=start.get();
        }
        return result;
    }
}
