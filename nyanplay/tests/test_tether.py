"""Run the real request adapter against a minimal local Android test double."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
import os

root = Path(__file__).resolve().parents[1]
env = dict(os.environ, JAVA_HOME='/opt/homebrew/opt/openjdk')
env['PATH'] = env['JAVA_HOME']+'/bin:'+env['PATH']
files = {
'android/os/Handler.java': 'package android.os; public class Handler {}',
'android/net/Network.java': 'package android.net; public class Network {}',
'android/net/NetworkCapabilities.java': 'package android.net; public class NetworkCapabilities {}',
'android/content/Context.java': '''package android.content;
public class Context {
    public Object service;
    public <T> T getSystemService(Class<T> type) { return type.cast(service); }
}''',
'android/provider/Settings.java': '''package android.provider;
public class Settings {
    public static class System {
        public static boolean allowed;
        public static boolean canWrite(android.content.Context ctx) { return allowed; }
    }
}''',
'android/net/ConnectivityManager.java': (root/'compile-only/ConnectivityManager.java').read_text(),
'dev/univ/nyanplay/Check.java': '''package dev.univ.nyanplay;
import android.content.Context;
import android.os.Handler;
import android.provider.Settings;
import android.net.ConnectivityManager;
public class Check extends ConnectivityManager {
    int calls;
    int failures;
    OnStartTetheringCallback pending;
    final Handler timer=new Handler();
    @Override public void startTethering(int type, boolean ui, OnStartTetheringCallback cb, Handler handler) {
        assert type==0 && ui && handler==timer;
        calls++;
        pending=cb;
    }
    void request(Context c) { TetherRequest.start(c,timer,()->failures++); }
    void run() {
        Context c=new Context();
        c.service=this;
        request(c);
        assert failures==1 && calls==0;
        Settings.System.allowed=true;
        c.service=null;
        request(c);
        assert failures==2 && calls==0;
        c.service=this;
        request(c);
        assert calls==1 && pending!=null && failures==2;
        pending.onTetheringFailed();
        assert failures==3;
        request(c);
        pending.onTetheringStarted();
        assert failures==3 && calls==2;
        System.out.println("OK: denied, missing service, pending, failure, success");
    }
    public static void main(String[] args) { new Check().run(); }
}'''
}
with TemporaryDirectory() as temp:
    for name, body in files.items():
        path = Path(temp)/name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
    subprocess.run(['javac','--release','8','-d',temp,*files,str(root/'TetherRequest.java')],
                   cwd=temp,check=True,env=env)
    subprocess.run(['java','-ea','-cp',temp,'dev.univ.nyanplay.Check'],check=True,env=env)
