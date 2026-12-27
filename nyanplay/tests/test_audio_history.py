"""Run the real startup journal against in-memory Android settings."""
from pathlib import Path
import subprocess
import tempfile

source=Path('AudioHistory.java').read_text()
source='\n'.join(line for line in source.splitlines() if not line.startswith('import android.'))
test="""
class Context {
 int boot=5;
 SharedPreferences prefs=new SharedPreferences();
 Context getContentResolver(){return this;}
 SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
}
class SharedPreferences {
 java.util.Map<String,Object> map=new java.util.HashMap<>();
 int writes;
 int getInt(String k,int d){return (int)map.getOrDefault(k,d);}
 String getString(String k,String d){return (String)map.getOrDefault(k,d);}
 Editor edit(){return new Editor();}
 class Editor {
  Editor putString(String k,String v){map.put(k,v);return this;}
  Editor putInt(String k,int v){map.put(k,v);return this;}
  void apply(){writes++;}
 }
}
class Settings {
 static class Global {
  static int getInt(Context c,String name,int d){assert name.equals("boot_count");return c.boot;}
 }
}
class PlaySettings {static String PREFERENCES="test";}
class Verify {
 public static void main(String[] args){
  Context c=new Context();
  assert AudioHistory.report(c).contains("Нет записи");
  AudioHistory pending=AudioHistory.begin(c,"Загрузка ГУ",true,"Концерт");
  assert pending.needsCheck();
  AudioHistory.begin(c,"Super Race",false,"Драйв");
  pending.dsp("late");
  pending.music("active",true);
  String interrupted=AudioHistory.report(c);
  assert !pending.needsCheck() && interrupted.contains("прервана") && interrupted.contains("EQ не подтверждён");
  assert !interrupted.contains("late") && !interrupted.contains("EQ подключён");
  c.prefs.writes=0;
  AudioHistory boot=AudioHistory.begin(c,"Загрузка ГУ",true,"Концерт");
  boot.dsp("DSP совпал без записи");
  boot.music("Ждём музыку Bluetooth",false);
  assert c.prefs.writes==2;
  boot.music("active",true);
  assert !boot.needsCheck();
  String startup=AudioHistory.report(c);
  assert startup.contains("EQ подключён") && startup.contains("DSP совпал без записи");
  int writes=c.prefs.writes;
  for(int i=0;i<1000;i++){
   boot.music("idle",false);
   assert startup.equals(AudioHistory.report(c));
  }
  assert writes==c.prefs.writes;
  AudioHistory manual=AudioHistory.begin(c,"Выбор профиля",false,"Драйв");
  boot.dsp("late");
  manual.dsp("DSP не готов");
  String changed=AudioHistory.report(c);
  assert changed.startsWith(startup) && changed.contains("Драйв") && !changed.contains("late");
  c.boot++;
  assert AudioHistory.report(c).contains("Нет записи") && !AudioHistory.report(c).contains("Концерт");
  AudioHistory.skipped(c,"Пробуждение ГУ",true,"Звук по Wi-Fi");
  assert AudioHistory.report(c).contains("Звук по Wi-Fi");
  c.boot=-1;
  assert AudioHistory.report(c).contains("загрузка не сверена");
  System.out.println("OK audio history: boot, late playback, 1000 checks with zero writes, stale replies, wake");
 }
}
"""
with tempfile.TemporaryDirectory() as work:
    stub=Path(work,"AudioHistory.java")
    stub.write_text(source+test)
    subprocess.run(["javac","-d",work,stub],check=True)
    subprocess.run(["java","-ea","-cp",work,"dev.univ.nyanplay.Verify"],check=True)
