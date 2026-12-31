package dev.univ.nyanplay;

import java.util.TimeZone;
import java.util.Locale;

final class ClockPolicy {
    static boolean adjust(long delta) { return delta>2000 || delta< -2000; }
    static String offset(int minutes) {
        if(minutes==Integer.MIN_VALUE)return "нет данных";
        return String.format(Locale.ROOT,"UTC%s%02d:%02d",minutes<0?"-":"+",Math.abs(minutes)/60,Math.abs(minutes)%60);
    }
    static String difference(long ms) {
        long s=Math.abs(ms)/1000;
        return String.format(Locale.ROOT,"%s%d:%02d:%02d",ms<0?"−":"+",s/3600,s/60%60,s%60);
    }
    static boolean valid(String zone) {
        return !zone.isEmpty() && TimeZone.getTimeZone(zone).getID().equals(zone)
                && java.util.Arrays.asList(TimeZone.getAvailableIDs()).contains(zone);
    }
    static String script(String zone,long target) {
        StringBuilder s=new StringBuilder("# NYAN_TIME\n");
        if(!zone.isEmpty()) {
            if(!valid(zone))throw new IllegalArgumentException();
            s.append("/system/bin/cmd alarm set-timezone ").append(DeviceShell.quote(zone))
                .append(" >/dev/null 2>&1\n");
        }
        if(target!=0)s.append("/system/bin/cmd alarm set-time ").append(target).append(" >/dev/null 2>&1\n");
        return s.append("echo 'NYAN_TIME {\"zone\":\"'$(/system/bin/getprop persist.sys.timezone)'\"}'\nexit\n").toString();
    }
}
