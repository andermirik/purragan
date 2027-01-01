package dev.univ.nyanplay;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static dev.univ.nyanplay.VoiceNluQuestion.region;

/** Operations that share a control must be checked before any of them is sent. */
final class VoiceNluPlan {
    private static String target(String code){
        if(code.startsWith("status:"))return code;
        int end=code.lastIndexOf(':');
        String key=end<0?code:code.substring(0,end);
        if(key.equals("delta"))return "climate";
        if(key.equals("fan_delta"))return "fan";
        if(key.equals("camera") || key.equals("carplay"))return "screen";
        return key;
    }

    private static boolean conflicts(String a,String b){
        String x=target(a),y=target(b);
        if(x.equals(y))return true;
        if(x.startsWith("window:") && y.startsWith("window:"))
            return (region(x.substring(7))&region(y.substring(7)))!=0;
        return blocks(a,b,y) || blocks(b,a,x);
    }

    private static boolean blocks(String a,String b,String y){
        if(a.startsWith("seat:driver:") && !a.endsWith(":off"))
            return y.equals("ventilation") && !b.endsWith(":off");
        boolean manual=y.equals("fan") || y.equals("direction") || b.equals("defog:on");
        if(a.equals("auto:on"))return manual;
        return a.equals("hvac:off") && (manual || y.equals("climate") || b.equals("auto:on") || b.equals("ac:on"));
    }

    static boolean compatible(List<String> codes){
        for(int i=0;i<codes.size();i++)
            for(int j=0;j<i;j++)if(conflicts(codes.get(i),codes.get(j)))return false;
        return true;
    }

    // Mark both ends, including transitive overlaps. Never let word order pick a winner.
    static List<String> independent(List<String> codes){
        List<String> unique=new ArrayList<>();
        for(String code:codes)if(!unique.contains(code))unique.add(code);
        Set<String> blocked=new HashSet<>();
        for(String a:unique)for(String b:unique)if(!a.equals(b) && conflicts(a,b)){
            blocked.add(a);
            blocked.add(b);
        }
        // A temperature conflict must not leave the power-on half of a setpoint command.
        if(blocked.stream().anyMatch(code->target(code).equals("climate")))blocked.add("hvac:on");
        unique.removeAll(blocked);
        return unique;
    }

    static String group(String code,List<String> codes){
        String key=target(code);
        if(key.equals("ventilation") || key.equals("seat:driver"))return "driverComfort";
        // "Включи климат на 23" is represented by power plus a setpoint.
        if(key.equals("climate") && codes.contains("hvac:on"))return "hvac";
        return key;
    }
}
