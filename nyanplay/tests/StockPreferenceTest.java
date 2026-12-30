package dev.univ.nyanplay;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

public final class StockPreferenceTest {
    private static final String BT="<string name=\"source\">BT_MUSIC</string>";
    private static void check(Path path,String xml,boolean expected)throws Exception {
        byte[] bytes=xml.getBytes(StandardCharsets.UTF_8);
        Files.write(path,bytes);
        assert StockPreference.bluetooth(path.toFile())==expected;
        assert java.util.Arrays.equals(bytes,Files.readAllBytes(path));
    }
    public static void main(String[] args)throws Exception {
        Path dir=Files.createTempDirectory("purragan-source").toRealPath();
        Path file=dir.resolve("sp_player_type.xml"),backup=dir.resolve("sp_player_type.xml.bak");
        Path link=dir.resolve("link.xml");
        try {
            assert !StockPreference.bluetooth(file.toFile());
            for(int focus:new int[]{0,1,-1})check(file,"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n"
                    +"<map>\n  <int name=\"audio_focus\" value=\""+focus+"\" />\n  "+BT+"\n</map>\n",true);
            for(String value:new String[]{"FM","USB_MUSIC","LOCAL_MUSIC","DEFAULT","BT_MUSIC ","","bt_music"})
                check(file,"<map>"+BT.replace("BT_MUSIC",value)+"</map>",false);
            for(String body:new String[]{"",BT+BT,"<int name='source' value='10'/>",BT+"<string name='source'>FM</string>",
                    BT+"<int name='audio_focus' value='bad'/>",BT+"<int name='audio_focus'/>",BT+"<unexpected/>",
                    "<map>"+BT+"</map>",BT+"<",BT+"<!-- ignored -->","<string name='other'>BT_MUSIC</string>"})
                check(file,"<map>"+body+"</map>",false);
            check(file,"<!DOCTYPE map [<!ENTITY x 'BT_MUSIC'>]><map>"+BT.replace("BT_MUSIC","&x;")+"</map>",false);
            check(file,"<map>"+BT+"</map>",true);
            Files.createFile(backup);
            assert !StockPreference.bluetooth(file.toFile());
            Files.delete(backup);
            Files.createSymbolicLink(link,file);
            assert !StockPreference.bluetooth(link.toFile());
            System.out.println("OK MediaGroup preferences: BT only, focus independent, missing, malformed, duplicate, backup, link, no writes");
        } finally {
            Files.deleteIfExists(link);Files.deleteIfExists(backup);Files.deleteIfExists(file);Files.deleteIfExists(dir);
        }
    }
}
