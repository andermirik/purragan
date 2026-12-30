package dev.univ.nyanplay;
public class ReleaseNotesTest {
    public static void main(String[] args){
        for(int code=93;code<=96;code++)
            assert ReleaseNotes.compareBuild("v1.15.31","1.15.31",code,"Сборка Android 96")==Integer.compare(96,code);
        assert ReleaseNotes.compareBuild("v1.15.31","1.15.30",92,"Сборка Android 96")>0;
        assert ReleaseNotes.compareBuild("v1.15.29","1.15.29",87,"Сборка Android 91")>0;
        assert ReleaseNotes.compareBuild("v1.15.30","1.15.30",92,"notes\r\nСборка Android 92\r\n")==0;
        assert ReleaseNotes.compareBuild("v1.15.30","1.15.30",93,"Сборка Android 92")<0;
        assert ReleaseNotes.compareBuild("v1.15.29","1.15.29",87,"Без данных")==null;
        assert ReleaseNotes.compareBuild("v1.15.30","1.15.29",91,"")>0;
        assert ReleaseNotes.compare("v1.15.2","1.15.2")==0;
        assert ReleaseNotes.compare("1.15.10","1.15.2")>0;
        assert ReleaseNotes.compare("v1.9","1.15.2")<0;
        assert ReleaseNotes.compare("v1.15.0","1.15")==0;
        assert ReleaseNotes.compare("stable","1.15.2")==null;
        assert ReleaseNotes.date("2026-12-07T01:02:03Z").equals("7 декабря 2026");
        assert ReleaseNotes.date("unknown").isEmpty();
        assert ReleaseNotes.plain("## Звук\n- **Музыка**\n* [Карта](https://example.org)\n\nSHA-256 abc").equals("Звук\n•  Музыка\n•  Карта");
        assert ReleaseNotes.plain("").contains("описание");
    }
}
