package dev.univ.nyanplay;

import java.util.Locale;

final class ReleaseNotes {
    static String version(String tag){
        return tag.replaceFirst("^[vV](?=[0-9])","");
    }

    // Only classify standard numeric tags. The APK versionCode remains authoritative.
    static Integer compare(String tag,String installed){
        String v=version(tag);
        String format="[0-9]+(\\.[0-9]+)*";
        if(!v.matches(format)||!installed.matches(format))return null;
        String[] a=v.split("\\."),b=installed.split("\\.");
        try{
            for(int i=0;i<Math.max(a.length,b.length);i++){
                int x=i<a.length?Integer.parseInt(a[i]):0;
                int y=i<b.length?Integer.parseInt(b[i]):0;
                if(x!=y)return Integer.compare(x,y);
            }
            return 0;
        }catch(NumberFormatException ignored){return null;}
    }

    // Catalog metadata is a hint only. The signed APK is checked again after download.
    static Integer compareBuild(String tag,String installed,long localCode,String body) {
        Integer order=compare(tag,installed);
        if(order==null || order!=0)return order;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("(?m)^Сборка Android ([0-9]+)[ \\t]*\\r?$").matcher(body);
        if(!m.find())return null;
        try {return Long.compare(Long.parseLong(m.group(1)),localCode);}
        catch(NumberFormatException ignored){return null;}
    }

    static String date(String utc){
        if(!utc.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T.*"))return "";
        String[] months={"января","февраля","марта","апреля","мая","июня","июля","августа","сентября","октября","ноября","декабря"};
        int month=Integer.parseInt(utc.substring(5,7));
        if(month<1||month>12)return "";
        return Integer.parseInt(utc.substring(8,10))+" "+months[month-1]+" "+utc.substring(0,4);
    }

    static String plain(String body){
        StringBuilder text=new StringBuilder();
        for(String raw:body.split("\n")){
            String line=raw.trim();
            if(line.isEmpty() || line.toLowerCase(Locale.ROOT).matches("^(sha-?256|[0-9a-f]{64}\\b|\\*\\*full changelog).*"))continue;
            if(text.length()>0)text.append('\n');
            text.append(line.replaceFirst("^#{1,6}\\s+","").replaceFirst("^[-*+]\\s+","•  ")
                .replaceAll("\\[([^\\]]+)\\]\\(https?://[^)]+\\)","$1").replace("**","").replace("`",""));
        }
        return text.length()==0?"Автор не добавил описание этой версии.":text.toString();
    }
}
