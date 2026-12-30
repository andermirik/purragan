"""A root timeout must not start a second installation through ADB."""
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[1]
tools = Path('/opt/homebrew/opt/openjdk/bin')
files = {
    'android/content/Context': 'public class Context {}',
    'android/util/Log': 'public class Log { public static int w(String tag,String message){return 0;} }',
    'dev/univ/nyanplay/ShellPassword': '''class ShellPassword {
 ShellPassword(android.content.Context c){} byte[] read(){return null;}
}''',
    'dev/univ/nyanplay/AdbProbe': '''class AdbProbe {
 static int calls;
 static String applyRegion(String script,java.util.function.Supplier<byte[]> password,java.util.function.BooleanSupplier valid,long left){
  calls++;assert left==700 && valid.getAsBoolean();
  return "QUERY {}";
 }
 static String applyRegion(String script,java.util.function.Supplier<byte[]> password,java.util.function.BooleanSupplier valid){
  calls++; assert script.startsWith("# NYAN_RECEIVER\\n");
  return "NYAN_RECEIVER INSTALLED";
 }
}''',
    'dev/univ/nyanplay/ProcessBuilder': '''class ProcessBuilder {
 static int code; static boolean finished=true,missing=false;
 static String output="NYAN_RECEIVER INSTALLED\\n";
 static int starts;
 ProcessBuilder(String... args){} ProcessBuilder redirectErrorStream(boolean value){return this;}
 java.lang.Process start() throws java.io.IOException {
  starts++; if(missing)throw new java.io.IOException();
  final byte[] response=output.getBytes(java.nio.charset.StandardCharsets.UTF_8);
  return new java.lang.Process(){
   public java.io.InputStream getInputStream(){return new java.io.ByteArrayInputStream(response);}
   public java.io.InputStream getErrorStream(){return new java.io.ByteArrayInputStream(new byte[0]);}
   public java.io.OutputStream getOutputStream(){return new java.io.ByteArrayOutputStream();}
   public int waitFor(){return 0;}
   public boolean waitFor(long timeout,java.util.concurrent.TimeUnit unit){return finished;}
   public int exitValue(){return code;} public void destroy(){}
  };
 }
}''',
    'dev/univ/nyanplay/DeviceShellTest': '''public class DeviceShellTest {
 static String run()throws Exception {return DeviceShell.run(new android.content.Context(),"true","NYAN_RECEIVER",1,()->true);}
 public static void main(String[] args)throws Exception {
  assert run().equals("INSTALLED") && AdbProbe.calls==0;
  ProcessBuilder.finished=false;
  assert run().equals("TIMEOUT") && AdbProbe.calls==0;
  ProcessBuilder.finished=true;ProcessBuilder.output="";
  assert run().equals("UNCERTAIN") && AdbProbe.calls==0;
  ProcessBuilder.output="NYAN_RECEIVER ROOT_REQUIRED\\n";
  assert run().equals("INSTALLED") && AdbProbe.calls==1;
  ProcessBuilder.missing=true;
  assert run().equals("INSTALLED") && AdbProbe.calls==2;
  int attempts=ProcessBuilder.starts;
  assert DeviceShell.run(new android.content.Context(),"true","NYAN_RECEIVER",1,()->false).equals("CANCELLED");
  assert ProcessBuilder.starts==attempts && AdbProbe.calls==2;
  android.content.Context c=new android.content.Context();
  ProcessBuilder.missing=false;ProcessBuilder.code=1;ProcessBuilder.output="";
  assert DeviceShell.readData(c,"true","QUERY",1,()->true).equals("OUTPUT_UNCONFIRMED");
  assert DeviceShell.query(c,"true","QUERY",1,()->true,()->0).equals("CANCELLED");
  assert DeviceShell.query(c,"true","QUERY",1,()->!Thread.holdsLock(AdbProbe.class),()->700).equals("CANCELLED");
  assert AdbProbe.calls==2;
  assert DeviceShell.query(c,"true","QUERY",1,()->true,()->700).equals("{}") && AdbProbe.calls==3;
  ProcessBuilder.code=0;
  assert DeviceShell.query(c,"true","QUERY",1,()->true,()->700).equals("OUTPUT_UNCONFIRMED") && AdbProbe.calls==3;
  System.out.println("OK root command: no duplicate after timeout, confirmation, refusal fallback and cancellation");
 }
}'''
}
with TemporaryDirectory() as temporary:
    directory = Path(temporary)
    for name, body in files.items():
        path = directory / (name + '.java')
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text('package ' + name.rsplit('/', 1)[0].replace('/', '.') + ';\n' + body)
    subprocess.run([tools / 'javac', '-d', directory, *directory.rglob('*.java'), root / 'DeviceShell.java'], check=True)
    subprocess.run([tools / 'java', '-ea', '-cp', directory, 'dev.univ.nyanplay.DeviceShellTest'], check=True)
