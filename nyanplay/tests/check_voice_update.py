"""Offline release test: previous APK, candidate APK, voice-v1 folder, voice-v2 folder."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import hashlib
import subprocess
import sys

app = Path(__file__).resolve().parents[1]
old, new, base, extra = (Path(arg).resolve() for arg in sys.argv[1:])
# Only the Android boundary is stubbed. All HTTPS reads go through the project's
# in-memory range server. Refuse routes outside the two release directories.
context = """package android.content;
import java.io.*;
public class Context {
 public Context getApplicationContext(){return this;}
 public File getNoBackupFilesDir(){return new File("storage");}
 public Context getAssets(){return this;}
 public InputStream open(String name)throws IOException{
  if(!name.equals("voice.txt"))throw new AssertionError(name);
  return new FileInputStream(name);
 }
}"""
test = """package dev.univ.nyanplay;
import android.content.Context;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.function.BooleanSupplier;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;

class VoiceService {
 static boolean enabled(Context app){return false;}
 static boolean restoring(){return false;}
}
class UpdatePanel {
 static final String BASE="https://github.com/andermirik/purragan/releases/download/";
 static File base,extra;
 static final List<String> paths=new ArrayList<>();
 static boolean corrupt;
 static String current="";
 static final ReleaseDownloadTest.Server server=new ReleaseDownloadTest.Server("voice"){
  @Override public synchronized HttpsURLConnection open(URL url){
   String path=url.toString();
   if(!path.startsWith(BASE))throw new AssertionError(path);
   String relative=path.substring(BASE.length());
   if(!relative.equals(current)){
    String[] pair=relative.split("/");
    if(pair.length!=2 || !(pair[0].equals("voice-v1") || pair[0].equals("voice-v2")) ||
       !pair[1].matches("[a-z0-9]+[.]zip"))throw new AssertionError(relative);
    try{
     File archive=new File(pair[0].equals("voice-v1")?base:extra,pair[1]);
     ReleaseDownloadTest.payload=Files.readAllBytes(archive.toPath());
    }catch(IOException e){throw new AssertionError(e);}
    if(corrupt)ReleaseDownloadTest.payload[0]^=1;
    current=relative;
    paths.add(current);
   }
   return super.open(url);
  }
 };
 static ReleaseDownload.Route route(Context app,BooleanSupplier cancel){return server;}
}

public class Upgrade extends UpdatePanel {
 static final Context app=new Context();
 static void download(String title,long expected,String... sources)throws Exception{
  paths.clear();
  current="";
  server.delivered.set(0);
  long start=System.nanoTime();
  VoicePack.change(app,false);
  while(VoicePack.busy){
   if(System.nanoTime()-start>60000000000L)throw new AssertionError("Stuck");
   Thread.sleep(1);
  }
  long millis=(System.nanoTime()-start)/1000000;
  assert VoicePack.ready(app)!=corrupt:VoicePack.status;
  assert corrupt || VoicePack.status.isEmpty():"Stale completion status";
  assert server.delivered.get()==expected:server.delivered+" "+VoicePack.status;
  assert paths.equals(Arrays.asList(sources)):paths;
  System.out.println(title+" bytes="+expected+" ms="+millis+" "+paths);
 }
 static void run(String[] args)throws Exception{
  base=new File(args[0]);extra=new File(args[1]);
  VoiceFiles files=VoicePack.catalog(app);
  assert files.missing()==8241376L;
  File weights=new File(files.dir("nlu"),"v23.onnx.data");
  long stamp=weights.lastModified();
  String graphs="voice-v2/v33.zip", clips="voice-v2/feedback.zip";
  download("upgrade",8241376L,graphs,clips);
  files.verify();File shared=files.shared();
  download("no changes",0L);
  files.verify();
  assert shared.equals(files.shared());
  File replies=files.dir("feedback");
  assert replies.renameTo(new File(files.root,"feedback-"+String.join("",Collections.nCopies(64,"0"))));
  corrupt=true;
  download("reject SHA",1603299L,clips);
  assert !replies.exists() && files.missing()==1603299L;
  corrupt=false;
  VoiceFiles.Part part=files.parts.get("feedback");
  File partial=new File(files.root,"release-parts/"+part.digest+"-"+part.bytes+"-4-0");
  byte[] bytes=Files.readAllBytes(new File(extra,"feedback.zip").toPath());
  Files.write(partial.toPath(),Arrays.copyOf(bytes,100000));
  download("resume feedback",1503299L,clips);
  files.verify();
  VoiceFiles.remove(replies);
  download("feedback only",1603299L,clips);
  VoiceFiles.remove(files.dir("v33"));
  download("graphs only",6638077L,graphs);
  files.verify();
  assert weights.lastModified()==stamp;
  VoiceFiles.remove(files.root);
  download("clean",288000792L,"voice-v1/asr.zip","voice-v1/nlu.zip","voice-v1/voice.zip",graphs,clips);
  files.verify();files.shared();
  download("offline",0L);
 }
 public static void main(String[] args){
  try{run(args);System.exit(0);}
  catch(Throwable failure){failure.printStackTrace();System.exit(1);}
 }
}"""
with TemporaryDirectory() as work:
    folder = Path(work)
    with ZipFile(old) as apk:
        version, *parts = apk.read("assets/voice.txt").decode("ascii").splitlines()
        assert version == "voice-v1" and len(parts) == 3
        for line in parts:
            name, size, expanded, digest = line.split()
            archive = base/(name+".zip")
            assert archive.stat().st_size == int(size)
            with archive.open('rb') as stream:
                sha = hashlib.sha256()
                for block in iter(lambda: stream.read(1024*1024), b''):
                    sha.update(block)
                assert sha.hexdigest() == digest
            with ZipFile(archive) as source:
                assert sum(f.file_size for f in source.infolist()) == int(expanded)
                source.extractall(folder/"storage/voice"/(name+"-"+digest))
    with ZipFile(new) as apk:
        (folder/"voice.txt").write_bytes(apk.read("assets/voice.txt"))
    (folder/"Context.java").write_text(context)
    (folder/"Log.java").write_text("package android.util; public class Log { public static void w(String t,String m){} }")
    (folder/"Upgrade.java").write_text(test)
    subprocess.run(["javac", "--release", "8", "-d", work, "Context.java", "Log.java", "Upgrade.java",
                    app/"VoiceFiles.java", app/"VoicePack.java", app/"ReleaseDownload.java",
                    app/"tests/ReleaseDownloadTest.java"], cwd=folder, check=True)
    subprocess.run(["java", "-ea", "-cp", work, "dev.univ.nyanplay.Upgrade", base, extra], cwd=folder, check=True)
