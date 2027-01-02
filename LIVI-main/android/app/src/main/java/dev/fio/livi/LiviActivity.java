// SPDX-FileCopyrightText: 2025-2026 Lasse Heitgres
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms: see NOTICE

package dev.fio.livi;

import android.Manifest;
import android.app.NativeActivity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.FileUtils;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.SparseArray;
import android.view.Display;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.freedesktop.gstreamer.GStreamer;

public class LiviActivity extends NativeActivity {
    private static final float MM_PER_INCH = 25.4f;
    private static final int PERMISSIONS_REQUEST = 2;
    private static final long CONSENT_WAIT_MS = 120_000;
    private static final long CONSENT_POLL_MS = 500;
    private static final int PICK_REQUEST = 3;
    private static final String INSTALLED = "dev.fio.livi.INSTALLED";

    private static final SparseArray<double[]> OPEN_PLANES = new SparseArray<>();
    private static final AtomicInteger LAST_PLANE = new AtomicInteger();

    private final SparseArray<SurfaceView> planes = new SparseArray<>();
    private FrameLayout stage;
    private volatile boolean kiosk;
    private boolean resumed;
    private int projectionKind;
    private long carplaySession;
    private dev.univ.nyanui.NyanHome home;
    private android.app.Dialog splash;
    private boolean original, nativeReady, streaming, cameraVisible;
    private final ConnectionState connection = new ConnectionState();
    private static native void receiverSettings(boolean service);

    private void reportFailure() {
        String failure = connection.takeFailure(resumed && !original && !isFinishing() && !isDestroyed());
        if (failure != null) openCarPlaySettings(failure);
    }

    private boolean lostPhone;
    void retryPhone() {
        if (isFinishing() || isDestroyed() || original ||
                !getIntent().getBooleanExtra("iphone_hotspot_test",false)) return;
        lostPhone=true;
        if (!resumed) return;
        lostPhone=false;
        startActivity(new Intent(this,PhoneJoin.class)
                .putExtra("auto_wifi",getIntent().getBooleanExtra("auto_wifi",true))
                .putExtra("dock",getIntent().getIntExtra("dock",0))
                .putExtra("fps",getIntent().getIntExtra("fps",0))
                .putExtra("skip_race_tone",getIntent().getBooleanExtra("skip_race_tone",false))
                .putExtra("bt_on_open",getIntent().getBooleanExtra("bt_on_open",false))
                .putExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,getIntent().getBooleanExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,false))
                .putExtra("audio_route",getIntent().getStringExtra("audio_route")));
    }

    // Called by the active CarPlay session when the user selects the OEM icon.
    private void openCarPlaySettings() { openCarPlaySettings(null); }

    private void openCarPlaySettings(String failure) {
        runOnUiThread(() -> {
            if (!resumed || isFinishing() || isDestroyed()) return;
            try {
                Intent page = (failure == null ? dev.univ.nyanui.NyanHome.menuIntent()
                        : dev.univ.nyanui.NyanHome.settingsIntent())
                        .putExtra("from_carplay", true)
                        .putExtra("connection_failure", failure)
                        .putExtra("iphone_hotspot_test", getIntent().getBooleanExtra("iphone_hotspot_test", false))
                        .putExtra("auto_wifi", getIntent().getBooleanExtra("auto_wifi", true))
                        .putExtra("dock",getIntent().getIntExtra("dock",0))
                        .putExtra("fps",getIntent().getIntExtra("fps",0))
                        .putExtra("skip_race_tone",getIntent().getBooleanExtra("skip_race_tone",false))
                        .putExtra("bt_on_open",getIntent().getBooleanExtra("bt_on_open",false))
                        .putExtra("audio_route", activeAudioRoute())
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
                try { startActivity(page); }
                catch (ActivityNotFoundException oldWrapper) {
                    if (failure != null) throw oldWrapper;
                    startActivity(dev.univ.nyanui.NyanHome.settingsIntent().putExtras(page)
                            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP));
                }
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                android.widget.Toast.makeText(this, "Настройки Purragan недоступны",
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void updateHome() {
        if (splash == null || isDestroyed() || isFinishing()) return;
        if (original || streaming || cameraVisible) {
            if (splash.isShowing()) splash.dismiss();
            return;
        }
        home.status(getIntent().getBooleanExtra("iphone_hotspot_test",false)
                ? "Точка iPhone · Ожидаем CarPlay…" : "Ожидаем CarPlay…");
        if (!splash.isShowing() && resumed) splash.show();
    }

    private void createSplash() {
        // NativeActivity owns its drawing surface. Use an attached window above it
        // and leave input focus with the native renderer until the first frame.
        home = new dev.univ.nyanui.NyanHome(this,false);
        splash = new android.app.Dialog(this,android.R.style.Theme_Material_NoActionBar_Fullscreen);
        splash.setOwnerActivity(this);
        splash.setCancelable(false);
        splash.setContentView(home);
        android.view.Window window = splash.getWindow();
        window.setTitle("Purragan");
        window.setWindowAnimations(0);
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.getDecorView().setSystemUiVisibility(getWindow().getDecorView().getSystemUiVisibility());
    }

    private boolean stockCarplayForeground;
    private boolean phoneWindowsBound,phoneWindowsConnected;
    private boolean bluetoothPriorityBound;
    private boolean wifiSessionBound;
    private final android.content.ServiceConnection wifiSession = new android.content.ServiceConnection() {
        @Override public void onServiceConnected(android.content.ComponentName name, android.os.IBinder service) {}
        @Override public void onServiceDisconnected(android.content.ComponentName name) {}
        @Override public void onBindingDied(android.content.ComponentName name) {
            if(wifiSessionBound){unbindService(this);wifiSessionBound=false;}
            if(!isDestroyed() && !isFinishing())followPhoneWindows();
        }
    };
    private final android.content.ServiceConnection bluetoothPriority = new android.content.ServiceConnection() {
        @Override public void onServiceConnected(android.content.ComponentName name, android.os.IBinder service) {
            if(bluetoothPriorityBound && raceAudio!=null)raceAudio.sourceReader(service);
        }
        @Override public void onServiceDisconnected(android.content.ComponentName name) {
            if(raceAudio!=null)raceAudio.sourceReader(null);
        }
        @Override public void onBindingDied(android.content.ComponentName name) {
            onServiceDisconnected(name);
            if(bluetoothPriorityBound){unbindService(this);bluetoothPriorityBound=false;}
            if(!isDestroyed() && !isFinishing())followPhoneWindows();
        }
    };
    private static final java.util.concurrent.atomic.AtomicLong lastHandoffSession =
            new java.util.concurrent.atomic.AtomicLong();
    private long handoffSession;
    private android.content.ServiceConnection phoneWindows;
    private void closePhoneWindows(){
        android.content.ServiceConnection previous=phoneWindows;
        boolean bound=phoneWindowsBound;
        phoneWindows=null;
        phoneWindowsBound=phoneWindowsConnected=false;
        handoffSession=0;
        cancelDashboard();
        if(bound)unbindService(previous);
    }
    private android.content.ServiceConnection phoneWindowConnection(){
        return new android.content.ServiceConnection(){
            @Override public void onServiceConnected(android.content.ComponentName name, android.os.IBinder service){
                if(phoneWindows==this)phoneWindowsConnected=true;
            }
            @Override public void onServiceDisconnected(android.content.ComponentName name){
                renew();
            }
            @Override public void onBindingDied(android.content.ComponentName name){
                renew();
            }
            @Override public void onNullBinding(android.content.ComponentName name){
                if(phoneWindows==this)closePhoneWindows();
            }
            private void renew(){
                if(phoneWindows!=this)return;
                closePhoneWindows();
                if(mediaSession!=null)mediaSession.cancelVoice();
                if(!isDestroyed() && !isFinishing())followPhoneWindows();
            }
        };
    }

    // Protocol alone cannot distinguish consecutive CarPlay links.
    private boolean projectionSessionChanged(int kind,long session){
        long next=kind==1?session:0;
        boolean changed=projectionKind!=kind || carplaySession!=next;
        if(changed && phoneWindowsBound)closePhoneWindows();
        projectionKind=kind;
        carplaySession=next;
        return changed;
    }

    private void followPhoneWindows() {
        boolean wifi=projectionKind==1 && !original && !isDestroyed() && !isFinishing();
        if(wifi!=wifiSessionBound) {
            if(!wifi){unbindService(wifiSession);wifiSessionBound=false;}
            else try {
                wifiSessionBound=bindService(new Intent(dev.univ.nyanui.NyanHome.WIFI_SESSION)
                        .setClassName("dev.univ.nyanplay","dev.univ.nyanplay.PhoneWindowService"),
                        wifiSession,Context.BIND_AUTO_CREATE);
                if(!wifiSessionBound)Log.w("Purragan","Wi-Fi session service unavailable");
            } catch(SecurityException unavailable){Log.w("Purragan","Wi-Fi session service denied");}
        }
        // Music ownership follows the connected session, including our settings.
        // Bind it first so service recreation never briefly restores the stock flag.
        boolean bluetooth=projectionKind==1 && externalMusic && !original && !isDestroyed() && !isFinishing();
        if(bluetooth!=bluetoothPriorityBound) {
            if(!bluetooth) {
                if(raceAudio!=null)raceAudio.sourceReader(null);
                unbindService(bluetoothPriority);
                bluetoothPriorityBound=false;
            } else try {
                bluetoothPriorityBound=bindService(new Intent(dev.univ.nyanui.NyanHome.BLUETOOTH_SESSION)
                        .setClassName("dev.univ.nyanplay","dev.univ.nyanplay.PhoneWindowService"),
                        bluetoothPriority,Context.BIND_AUTO_CREATE);
                if(!bluetoothPriorityBound)Log.w("Purragan","Bluetooth priority service unavailable");
            } catch(SecurityException unavailable) {Log.w("Purragan","Bluetooth priority service denied");}
        }
        boolean visible = resumed && streaming && projectionKind == 1 && carplaySession>0 && !original && !isDestroyed() && !isFinishing();
        if (visible == phoneWindowsBound) return;
        if (!visible) {
            closePhoneWindows();
            return;
        }
        try {
            handoffSession=lastHandoffSession.updateAndGet(previous->
                    Math.max(previous+1,android.os.SystemClock.elapsedRealtimeNanos()));
            phoneWindows=phoneWindowConnection();
            // Android compares binding intents without extras. A fresh data URI
            // also makes the service observe our new session value after rebind.
            phoneWindowsBound = bindService(new Intent(dev.univ.nyanui.NyanHome.PHONE_WINDOWS).setClassName(
                    "dev.univ.nyanplay", "dev.univ.nyanplay.PhoneWindowService")
                    .setData(android.net.Uri.parse("purragan://projection/"+handoffSession))
                    .putExtra(dev.univ.nyanui.NyanHome.HANDOFF_SESSION,handoffSession),
                    phoneWindows, Context.BIND_AUTO_CREATE);
            if (!phoneWindowsBound){
                closePhoneWindows();
                Log.w("Purragan","Phone window service unavailable");
            }
        } catch (SecurityException unavailable) {
            closePhoneWindows();
            Log.w("Purragan","Phone window service denied");
        }
    }

    private LiviMedia mediaSession;
    private long lastEndCall=-1,lastAnswerCall=-1;
    private void phoneKey(boolean answer,long when) {
        if (projectionKind!=1 || original || isFinishing() || isDestroyed() || when<0) return;
        // Reject repeated delivery within the selected input source.
        long last=answer?lastAnswerCall:lastEndCall;
        if (last>=0 && when-last<250) return;
        if(answer)lastAnswerCall=when;
        else lastEndCall=when;
        publish(answer?"{\"Vehicle.Cabin.Infotainment.HMI.Key\":\"acceptPhone\"}"
                :"{\"Vehicle.Cabin.Infotainment.HMI.Key\":\"rejectPhone\"}");
    }

    private boolean chatWindow(){
        return resumed && streaming && projectionKind==1 && carplaySession>0 && !original && !cameraVisible
                && hasWindowFocus() && !isDestroyed() && !isFinishing();
    }
    private long dashboardSession;
    private boolean dashboardWindow(){
        return dashboardSession>0 && dashboardSession==carplaySession && chatWindow();
    }
    private final Runnable dashboard=()->{
        if(dashboardWindow())cpDashboard(dashboardSession);
    };
    // On this iPhone the first Home leaves ChatGPT at the app grid.
    private final Runnable appGrid=()->{
        if(!dashboardWindow())return;
        dashboard.run();
        stage.postDelayed(dashboard,650);
    };
    private void cancelDashboard(){
        dashboardSession=0;
        if(stage==null)return;
        stage.removeCallbacks(appGrid);
        stage.removeCallbacks(dashboard);
    }
    private void chat(boolean back){
        cancelDashboard();
        if(!chatWindow())return;
        requestChat("chatgpt://",back);
    }
    private void shortcut(String mode,boolean back){
        // No arbitrary URL and no legacy fallback: a mismatched request must not
        // open a different assistant or trigger an unsolicited phone shortcut.
        String target;
        if("chatgpt".equals(mode))target="shortcuts://run-shortcut?name=Speak%20to%20ChatGPT%20Voice";
        else if("dot".equals(mode))target="shortcuts://run-shortcut?name=Call%20Dot";
        else return;
        cancelDashboard();
        if(!chatWindow())return;
        AudioManager audio=getSystemService(AudioManager.class);
        // Recheck local audio ownership after delivery, even if the shell was idle.
        if(audio==null || audio.getMode()!=AudioManager.MODE_NORMAL || audio.isBluetoothScoOn())return;
        requestChat(target,back);
    }
    private void requestChat(String target,boolean back){
        long session=carplaySession;
        openCpApp(session,target);
        // requestUI has no app-specific acknowledgement. Yield to any user interaction.
        if(back){
            dashboardSession=session;
            stage.postDelayed(appGrid,3500);
        }
    }
    @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){
        cancelDashboard();
        return super.dispatchTouchEvent(event);
    }

    private static native void wifiProbeEnabled(boolean on);
    private static native long wifiProbeSession();
    private static native int wifiProbeRequest(long session);

    private void wifiProbe(Intent i){
        if(i.hasExtra("enabled")){
            boolean enabled=i.getBooleanExtra("enabled",false);
            getIntent().putExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,enabled);
            wifiProbeEnabled(enabled);
            return;
        }
        android.os.ResultReceiver reply=i.getParcelableExtra("reply");
        if(reply==null)return;
        if(projectionKind!=1 || original || isFinishing() || isDestroyed()
                || android.os.SystemClock.elapsedRealtime()>i.getLongExtra("expires",-1)){
            reply.send(-6,null);return;
        }
        long session=wifiProbeSession();
        new Thread(()->reply.send(wifiProbeRequest(session),null),"purragan-iap2-check").start();
    }

    private static native void assistantAttenuation(int percent);
    private final AssistantDuck assistantDuck=new AssistantDuck(LiviActivity::assistantAttenuation,
            task->runOnUiThread(task));

    // Only the signed shell can request projection controls.
    private final BroadcastReceiver voicePause = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if(dev.univ.nyanui.NyanHome.WIFI_PROBE.equals(i.getAction())){
                wifiProbe(i);
                return;
            }
            if("dev.fio.livi.VOICE_DUCK".equals(i.getAction())){
                Bundle extras=i.getExtras();
                if(extras!=null && !externalMusic && projectionKind==1 && !original)
                    assistantDuck.update(extras.getBinder("session"),
                            i.getBooleanExtra("begin",false)?i.getIntExtra("attenuation",75):0);
                return;
            }
            if(dev.univ.nyanui.NyanHome.CHATGPT.equals(i.getAction())){
                if(!i.hasExtra(dev.univ.nyanui.NyanHome.HANDOFF_SESSION) ||
                        handoffSession>0 && i.getLongExtra(dev.univ.nyanui.NyanHome.HANDOFF_SESSION,0)==handoffSession)
                    chat(i.getBooleanExtra("dashboard",true));
                return;
            }
            if(dev.univ.nyanui.NyanHome.CALL_SHORTCUT.equals(i.getAction())){
                if(handoffSession>0 && i.getLongExtra(dev.univ.nyanui.NyanHome.HANDOFF_SESSION,0)==handoffSession)
                    shortcut(i.getStringExtra("mode"),i.getBooleanExtra("dashboard",true));
                return;
            }
            boolean answer=dev.univ.nyanui.NyanHome.ANSWER_CALL.equals(i.getAction());
            if (answer || dev.univ.nyanui.NyanHome.END_CALL.equals(i.getAction())) {
                cancelDashboard();
                if (externalMusic) phoneKey(answer,i.getLongExtra("when",-1));
                return;
            }
            if (mediaSession == null || externalMusic || projectionKind != 1 || original) return;
            mediaSession.voice(i.getBooleanExtra("begin", false), i.getBooleanExtra("resume", false));
        }
    };
    private volatile boolean externalMusic;
    private boolean voiceOnly;

    private String activeAudioRoute() {
        return voiceOnly ? "hybrid" : externalMusic ? "bluetooth" : "carplay";
    }

    private RaceAudio raceAudio;
    private boolean phonePlaying;

    private void updateBluetooth() {
        followPhoneWindows();
        boolean connected = projectionKind == 1 && externalMusic && !original;
        if (!connected) phonePlaying = false;
        if (raceAudio != null) {
            raceAudio.autoplay(getIntent().getBooleanExtra("bt_on_open",false));
            raceAudio.windowFocus(hasWindowFocus());
            raceAudio.foreground(connected && resumed && streaming);
            raceAudio.follow(connected);
        }
        boolean playback=phonePlaying || getIntent().getBooleanExtra("bt_on_open",false);
        boolean ready=raceAudio!=null && raceAudio.transportReady();
        boolean blocked=raceAudio!=null && raceAudio.blocked();
        if(raceAudio!=null)raceAudio.channel.projection(connected,
                resumed && !cameraVisible && (streaming || playback),ready,blocked);
    }

    private void selectMediaOwner(boolean bluetooth) {
        if(bluetooth)assistantDuck.clear();
        externalMusic = bluetooth;
        LiviPlayback.activeRoute = activeAudioRoute();
        updateBluetooth();
        if (bluetooth && mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        } else if (!bluetooth && mediaSession == null) {
            mediaSession = new LiviMedia(this, () -> projectionKind == 1);
        }
    }

    static {
        System.loadLibrary("gstreamer_android");
        System.loadLibrary("livi");
    }

    private static native void key(int keycode, int scancode, int typed, boolean down, boolean repeat);

    static native void media(int control);

    static native void seekStep(int steps);

    static native void publish(String json);
    private static native void openCpApp(long session,String target);
    private static native void cpDashboard(long session);

    private static native void surface(int plane, Surface surface);

    private static native void screen(int widthPx, int heightPx, float widthMm, float heightMm);

    private static native void picked(String path);

    private static native void bluetoothAddress(String address);

    @Override
    protected void onCreate(Bundle state) {
        dev.univ.nyanui.NyanHome.foreground(this,true);
        try {
            GStreamer.init(this);
        } catch (Exception e) {
            Log.w("livi", "[gst] " + e);
        }
        Display display = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? getDisplay()
                : getWindowManager().getDefaultDisplay();
        Display.Mode mode = display.getMode();
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int width = mode.getPhysicalWidth();
        int height = mode.getPhysicalHeight();
        screen(width, height, width / metrics.xdpi * MM_PER_INCH, height / metrics.ydpi * MM_PER_INCH);
        bluetoothAddress(LiviBluetooth.address(this));
        LiviHotspot.preferCarAp = getIntent().getBooleanExtra("system_tether", CarHotspot.present());
        String route = getIntent().getStringExtra("audio_route");
        if (route == null) route = LiviPlayback.activeRoute;
        voiceOnly = "hybrid".equals(route);
        externalMusic = voiceOnly || "bluetooth".equals(route);
        if (externalMusic || "carplay".equals(route)) {
            applyOptions(true, !externalMusic);
        }
        wifiProbeEnabled(getIntent().getBooleanExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,false));
        super.onCreate(state);
        IntentFilter controls=new IntentFilter("dev.fio.livi.VOICE_PAUSE");
        controls.addAction(dev.univ.nyanui.NyanHome.WIFI_PROBE);
        controls.addAction("dev.fio.livi.VOICE_DUCK");
        controls.addAction(dev.univ.nyanui.NyanHome.CHATGPT);
        controls.addAction(dev.univ.nyanui.NyanHome.CALL_SHORTCUT);
        controls.addAction(dev.univ.nyanui.NyanHome.ANSWER_CALL);
        controls.addAction(dev.univ.nyanui.NyanHome.END_CALL);
        registerReceiver(voicePause, controls,
                "dev.fio.livi.NYAN_CONTROL", null);
        raceAudio = new RaceAudio(this, playing -> runOnUiThread(() -> {
            if (raceAudio == null || !externalMusic || projectionKind != 1 || original) return;
            phonePlaying = playing;
            updateBluetooth();
        }));
        LiviNight.start(this);
        getWindow().setBackgroundDrawable(null);
        getWindow().setFormat(PixelFormat.TRANSLUCENT);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        List<String> wanted = new ArrayList<>(Arrays.asList(LiviBluetooth.PERMISSIONS));
        wanted.addAll(Arrays.asList(LiviHotspot.PERMISSIONS));
        for (String permission : LiviLocation.PERMISSIONS) {
            if (!wanted.contains(permission)) {
                wanted.add(permission);
            }
        }
        wanted.add(Manifest.permission.RECORD_AUDIO);
        wanted.addAll(Arrays.asList(LiviMedia.PERMISSIONS));
        if (Build.VERSION.SDK_INT >= 37) {
            wanted.add("android.permission.ACCESS_LOCAL_NETWORK");
        }
        wanted.removeIf(permission -> checkSelfPermission(permission)==android.content.pm.PackageManager.PERMISSION_GRANTED);
        if (!wanted.isEmpty()) requestPermissions(wanted.toArray(new String[0]), PERMISSIONS_REQUEST);
        LiviLocation.start(this);
        stage = new FrameLayout(this);
        stage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int[] origin = new int[2];
            stage.getLocationInWindow(origin);
            projectionBounds = new double[] {origin[0], origin[1], stage.getWidth(), stage.getHeight()};
            Log.i("livi", "[touch] projection stage=" + Arrays.toString(projectionBounds));
            for (int i = 0; i < planes.size(); i++) {
                place(planes.valueAt(i));
            }
        });
        addContentView(stage, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        for (int i = 0; i < OPEN_PLANES.size(); i++) {
            addPlane(OPEN_PLANES.keyAt(i), OPEN_PLANES.valueAt(i));
        }
        original=getIntent().getBooleanExtra("original_ui",false);
        applyKiosk();
        createSplash();
        selectMediaOwner(externalMusic);
        LiviPlayback.start(this);
    }

    private volatile double[] projectionBounds = new double[] {0, 0, 0, 0};

    private double[] projectionBounds() {
        return projectionBounds.clone();
    }

    private static native void carplayOptions(boolean initial, boolean audio, boolean voiceOnly, int dock, int fps);

    private void applyOptions(boolean initial, boolean audio) {
        carplayOptions(initial, audio, voiceOnly, getIntent().getIntExtra("dock", 0), getIntent().getIntExtra("fps", 0));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        boolean wasStation = getIntent().getBooleanExtra("iphone_hotspot_test", false);
        // The playback notification reopens this activity without route extras.
        if (!intent.hasExtra("audio_route") && !intent.hasExtra("iphone_hotspot_test")
                && !intent.hasExtra("system_tether") && !intent.hasExtra("original_ui")) return;
        lostPhone=false;
        boolean changed = (original && !intent.getBooleanExtra("original_ui",false))
                || getIntent().getIntExtra("dock",0) != intent.getIntExtra("dock",0)
                || getIntent().getIntExtra("fps",0) != intent.getIntExtra("fps",0);
        if(intent.hasExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE))
            wifiProbeEnabled(intent.getBooleanExtra(dev.univ.nyanui.NyanHome.WIFI_PROBE,false));
        setIntent(intent);
        if(resumed && hasWindowFocus())dev.univ.nyanui.OpeningResult.report(intent,true);
        boolean station = intent.getBooleanExtra("iphone_hotspot_test", false);
        boolean service = intent.getBooleanExtra("original_ui",false);
        if (service != original) {
            if (mediaSession != null) mediaSession.cancelVoice();
            assistantDuck.clear();
            original = service;
            applyKiosk();
            connection.cancelAttempt();
            followPhoneWindows();
            if (nativeReady) receiverSettings(service);
        }
        updateHome();
        if (intent.hasExtra("system_tether")) {
            LiviHotspot.preferCarAp = intent.getBooleanExtra("system_tether", true);
        }
        if (wasStation != station || (station && !original && projectionKind==0)) LiviHotspot.restartNetwork();
        String route = intent.getStringExtra("audio_route");
        if ("bluetooth".equals(route) || "carplay".equals(route) || "hybrid".equals(route)) {
            boolean bluetooth = !"carplay".equals(route);
            if (changed || !route.equals(activeAudioRoute())) {
                voiceOnly = "hybrid".equals(route);
                connection.cancelAttempt();
                selectMediaOwner(bluetooth);
                applyOptions(false, !bluetooth);
            }
        }
        updateBluetooth();
    }

    @Override
    protected void onDestroy() {
        resumed = false;
        projectionKind = 0;
        assistantDuck.clear();
        unregisterReceiver(voicePause);
        followPhoneWindows();
        if (splash != null) splash.dismiss();
        if (raceAudio != null) raceAudio.follow(false);
        raceAudio = null;
        LiviLocation.stop();
        LiviNight.stop();
        if (mediaSession != null) {
            mediaSession.release();
            mediaSession = null;
        }
        super.onDestroy();
    }

    private int plane(int rank) {
        int id = LAST_PLANE.incrementAndGet();
        runOnUiThread(() -> {
            double[] at = {rank, 0, 0, 0, 0, 0, 0, 1};
            OPEN_PLANES.put(id, at);
            addPlane(id, at);
        });
        return id;
    }

    private void addPlane(int id, double[] at) {
        SurfaceView view = new SurfaceView(this);
        view.setTag(at);
        view.setAlpha((float) at[7]);
        view.setZOrderMediaOverlay(at[0] > 0);
        view.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                reveal(view);
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                surface(id, holder.getSurface());
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                surface(id, null);
            }
        });
        int index = 0;
        while (index < stage.getChildCount() && ((double[]) stage.getChildAt(index).getTag())[0] <= at[0]) {
            index++;
        }
        stage.addView(view, index, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        planes.put(id, view);
    }

    private void planeShown(int id, boolean shown) {
        runOnUiThread(() -> {
            double[] at = OPEN_PLANES.get(id);
            if (at != null) {
                at[7] = shown ? 1 : 0;
            }
            SurfaceView view = planes.get(id);
            if (view != null) {
                view.setAlpha(shown ? 1f : 0f);
                reveal(view);
            }
        });
    }

    private static void reveal(SurfaceView view) {
        if (Build.VERSION.SDK_INT < 29) {
            view.setVisibility(view.getAlpha() > 0f ? View.VISIBLE : View.INVISIBLE);
            return;
        }
        SurfaceApi29.reveal(view);
    }

    private static final class SurfaceApi29 {
        static void reveal(SurfaceView view) {
            SurfaceControl control = view.getSurfaceControl();
            if (control != null && control.isValid()) {
                new SurfaceControl.Transaction().setAlpha(control, view.getAlpha()).apply();
            }
        }
    }

    private void planePlace(int id, double cropL, double cropT, double visW, double visH, double tierW, double tierH) {
        runOnUiThread(() -> {
            double[] at = OPEN_PLANES.get(id);
            if (at == null) {
                return;
            }
            at[1] = cropL;
            at[2] = cropT;
            at[3] = visW;
            at[4] = visH;
            at[5] = tierW;
            at[6] = tierH;
            SurfaceView view = planes.get(id);
            if (view != null) {
                place(view);
            }
        });
    }

    private void planeGone(int id) {
        runOnUiThread(() -> {
            OPEN_PLANES.remove(id);
            SurfaceView view = planes.get(id);
            if (view != null) {
                planes.remove(id);
                stage.removeView(view);
            }
        });
    }

    private void place(SurfaceView view) {
        double[] at = (double[]) view.getTag();
        double ww = stage.getWidth();
        double wh = stage.getHeight();
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) view.getLayoutParams();
        int width = ViewGroup.LayoutParams.MATCH_PARENT;
        int height = ViewGroup.LayoutParams.MATCH_PARENT;
        int left = 0;
        int top = 0;
        Rect clip = null;
        if (ww > 0 && wh > 0 && at[3] > 0 && at[4] > 0 && at[5] > 0 && at[6] > 0) {
            double scale = Math.min(ww / at[3], wh / at[4]);
            width = (int) Math.round(at[5] * scale);
            height = (int) Math.round(at[6] * scale);
            left = (int) Math.round((ww - at[3] * scale) / 2 - at[1] * scale);
            top = (int) Math.round((wh - at[4] * scale) / 2 - at[2] * scale);
            clip = new Rect(
                    (int) Math.round(at[1] * scale),
                    (int) Math.round(at[2] * scale),
                    (int) Math.round((at[1] + at[3]) * scale),
                    (int) Math.round((at[2] + at[4]) * scale));
        }
        if (!Objects.equals(clip, view.getClipBounds())) {
            view.setClipBounds(clip);
        }
        if (p.width != width || p.height != height || p.leftMargin != left || p.topMargin != top) {
            p.width = width;
            p.height = height;
            p.leftMargin = left;
            p.topMargin = top;
            view.setLayoutParams(p);
        }
    }

    private void kiosk(boolean on) {
        kiosk = on;
        runOnUiThread(this::applyKiosk);
    }

    private final ShortPlayback shortPlayback = new ShortPlayback();
    private View audioHint;

    private void hideAudioHint() {
        if (audioHint != null && audioHint.getParent() instanceof ViewGroup) {
            ((ViewGroup) audioHint.getParent()).removeView(audioHint);
        }
        audioHint = null;
    }

    private void offerBluetooth() {
        if (audioHint != null || !hasWindowFocus()) return;
        Intent source = dev.univ.nyanui.NyanHome.stockPlayerIntent();
        if (getPackageManager().resolveService(source, 0) == null) return;
        android.widget.TextView button = new android.widget.TextView(this);
        button.setText("Включить музыку по Bluetooth");
        button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 26);
        button.setGravity(android.view.Gravity.CENTER);
        button.setTextColor(0xff281507);
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setColor(dev.univ.nyanui.NyanHome.AMBER);
        pill.setCornerRadius(44);
        button.setBackground(pill);
        button.setElevation(10);
        button.setOnClickListener(v -> {
            hideAudioHint();
            if (!resumed || !externalMusic || projectionKind != 1) return;
            if(!cameraVisible)dev.univ.nyanui.NyanHome.stockBluetooth(this);
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(510,88,
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = 36;
        audioHint = button;
        addContentView(button, lp);
        button.postDelayed(() -> { if (audioHint == button) hideAudioHint(); }, 9000);
    }

    private void mediaState(boolean playing, boolean audible) {
        runOnUiThread(() -> {
            if (externalMusic && projectionKind == 1 && !original) {
                phonePlaying = playing;
                updateBluetooth();
            }
            if (!externalMusic || !resumed || projectionKind != 1 || audible) {
                shortPlayback.reset();
                hideAudioHint();
            } else if (shortPlayback.update(playing, android.os.SystemClock.elapsedRealtime())) {
                offerBluetooth();
            } else if (playing) {
                hideAudioHint();
            }
            if (mediaSession != null) {
                mediaSession.setPlaying(playing, audible);
            }
        });
    }

    private void nowPlaying(String title, String artist, String album, long durationMs, byte[] art, int width, int height) {
        runOnUiThread(() -> {
            if (mediaSession != null) {
                mediaSession.setMetadata(title, artist, album, durationMs, art, width, height);
            }
        });
    }

    private final PhoneClock phoneClock = new PhoneClock();

    private void phoneTime(long seconds, int offset) {
        long received = android.os.SystemClock.elapsedRealtime();
        runOnUiThread(() -> {
            if (!isDestroyed()) phoneClock.sample(seconds, offset, received,
                    android.os.SystemClock.elapsedRealtime(), this::publishClock);
        });
    }

    private void publishClock(long seconds, int offset, long received) {
        Intent event = new Intent().setClassName("dev.univ.nyanplay", "dev.univ.nyanplay.CarClock")
                .putExtra("seconds", seconds).putExtra("offset", offset).putExtra("received", received);
        sendBroadcast(event, "dev.fio.livi.NYAN_CONTROL");
    }

    private void projection(int kind, boolean video, boolean camera,long session) {
        runOnUiThread(() -> {
            boolean first = !nativeReady;
            nativeReady = true;
            boolean changed = projectionSessionChanged(kind,session);
            if (changed && mediaSession != null) mediaSession.cancelVoice();
            if(changed)assistantDuck.clear();
            cameraVisible = camera;
            streaming = kind != 0 && video && !camera;
            if(changed || !streaming)cancelDashboard();
            connection.projection(kind, video, original);
            if (first) receiverSettings(original);
            if (changed) {
                phoneClock.projection(kind == 1, android.os.SystemClock.elapsedRealtime(), this::publishClock);
                if(kind==1 && raceAudio!=null)raceAudio.newProjection();
                LiviFytKeys.follow(this, kind);
                stockCarplayVisibility();
            } else {followPhoneWindows();updateBluetooth();}
            updateHome();
            reportFailure();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if(hasWindowFocus())dev.univ.nyanui.OpeningResult.report(getIntent(),true);
        stockCarplayVisibility();
        updateHome();
        if (lostPhone) retryPhone();
        else reportFailure();
    }

    @Override
    protected void onPause() {
        cancelDashboard();
        shortPlayback.reset();
        hideAudioHint();
        resumed = false;
        stockCarplayVisibility();
        super.onPause();
    }

    private void stockCarplayVisibility() {
        followPhoneWindows();
        updateBluetooth();
        WheelVolume.foreground(resumed && projectionKind == 1 && hasWindowFocus());
        if (resumed == stockCarplayForeground) return;
        stockCarplayForeground = resumed;
        dev.univ.nyanui.NyanHome.foreground(this,resumed);
    }

    void wheel(int keyCode) {
        runOnUiThread(() -> {
            key(keyCode, 0, 0, true, false);
            key(keyCode, 0, 0, false, false);
        });
    }

    private float volume() {
        AudioManager audio = getSystemService(AudioManager.class);
        int max = audio == null ? 0 : audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        return max > 0 ? (float) audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max : -1f;
    }

    private void setVolume(float level) {
        if (externalMusic) return;
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio != null) {
            int max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(level * max), 0);
        }
    }

    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        dev.univ.nyanui.OpeningResult.leave(getIntent());
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if(!hasFocus)cancelDashboard();
        if(raceAudio!=null)raceAudio.windowFocus(hasFocus);
        if(!hasFocus && raceAudio!=null)raceAudio.cancelWheel();
        WheelVolume.foreground(hasFocus && resumed && projectionKind == 1);
        if (hasFocus && resumed) {
            dev.univ.nyanui.OpeningResult.report(getIntent(),true);
            dev.univ.nyanui.NyanHome.foreground(this,true);
            if (streaming && projectionKind==1 && !original) {
                followPhoneWindows();
                // Only remind the stock window owner while the service owns cleanup.
                if (phoneWindowsBound && phoneWindowsConnected)
                    dev.univ.nyanui.NyanHome.phoneWindows(this,true);
            }
        }
        if (hasFocus && (kiosk || !original)) {
            applyKiosk();
        }
    }

    private void applyKiosk() {
        // The Purragan projection fills the display independently of the LIVI settings UI.
        boolean on = kiosk || !original;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            getWindow().getDecorView().setSystemUiVisibility(on
                    ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | (original ? 0 : View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
                    : 0);
            return;
        }
        WindowInsetsController bars = getWindow().getInsetsController();
        bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (on) {
            bars.hide(WindowInsets.Type.systemBars());
        } else {
            bars.show(WindowInsets.Type.systemBars());
        }
    }

    private void exit(boolean restart) {
        runOnUiThread(() -> {
            if (restart) {
                startActivity(Intent.makeRestartActivityTask(getComponentName()));
            } else {
                finishAndRemoveTask();
            }
            Runtime.getRuntime().exit(0);
        });
    }

    private boolean bluetoothOn() {
        return LiviBluetooth.on(this);
    }

    private String install(String path) {
        CompletableFuture<String> result = new CompletableFuture<>();
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    startActivity(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                            ? intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class)
                            : intent.getParcelableExtra(Intent.EXTRA_INTENT));
                } else if (status == PackageInstaller.STATUS_SUCCESS) {
                    result.complete(null);
                } else {
                    String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    result.complete(message != null ? message : "install failed with status " + status);
                }
            }
        };
        registerReceiver(receiver, new IntentFilter(INSTALLED), RECEIVER_NOT_EXPORTED);
        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(getPackageName());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            }
            int id = installer.createSession(params);
            try (PackageInstaller.Session session = installer.openSession(id)) {
                File apk = new File(path);
                try (InputStream in = new FileInputStream(apk);
                        OutputStream out = session.openWrite("livi.apk", 0, apk.length())) {
                    FileUtils.copy(in, out);
                    session.fsync(out);
                }
                Intent done = new Intent(INSTALLED).setPackage(getPackageName());
                session.commit(PendingIntent.getBroadcast(
                                this, id, done, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE)
                        .getIntentSender());
            }
            return result.get();
        } catch (IOException | ExecutionException e) {
            return e.toString();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return e.toString();
        } finally {
            unregisterReceiver(receiver);
        }
    }

    private void copy(String text) {
        runOnUiThread(() -> getSystemService(ClipboardManager.class)
                .setPrimaryClip(ClipData.newPlainText("Purragan", text)));
    }

    private void pick() {
        runOnUiThread(() -> {
            if (!open(Intent.ACTION_OPEN_DOCUMENT) && !open(Intent.ACTION_GET_CONTENT)) {
                Log.w("livi", "[pick] no file picker installed");
            }
        });
    }

    private boolean open(String action) {
        try {
            startActivityForResult(
                    new Intent(action).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_REQUEST);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_REQUEST && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            new Thread(() -> copy(uri)).start();
        }
        if (request == LiviStorage.TREE_REQUEST && result == RESULT_OK && data != null) {
            LiviStorage.granted(this, data);
        }
    }

    private void copy(Uri uri) {
        File picked = new File(getCacheDir(), "picked");
        try (InputStream in = getContentResolver().openInputStream(uri);
                OutputStream out = new FileOutputStream(picked)) {
            if (in == null) {
                throw new IOException("nothing to read at " + uri);
            }
            FileUtils.copy(in, out);
        } catch (IOException e) {
            Log.w("livi", "[pick] " + e);
            return;
        }
        picked(picked.getPath());
    }

    static boolean awaited(BooleanSupplier done) throws InterruptedException {
        long deadline = System.currentTimeMillis() + CONSENT_WAIT_MS;
        while (!done.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                return false;
            }
            Thread.sleep(CONSENT_POLL_MS);
        }
        return true;
    }

    private boolean bluetooth(String name, boolean carplay, boolean androidAuto) {
        boolean listening = LiviBluetooth.listen(this, name, carplay, androidAuto);
        for(int retry=0;!listening && retry<3 && !isDestroyed() && !isFinishing()
                && LiviBluetooth.retryable(this);retry++) {
            try { Thread.sleep(1000L << retry); }
            catch(InterruptedException stopped) {Thread.currentThread().interrupt();break;}
            if(!isDestroyed() && !isFinishing())
                listening=LiviBluetooth.listen(this,name,carplay,androidAuto);
        }
        final boolean available=listening;
        if (carplay) runOnUiThread(() -> {
            connection.bluetooth(available, original);
            reportFailure();
        });
        return listening;
    }

    private boolean dropPhone(String peer) {
        return LiviBluetooth.drop(peer);
    }

    private String pagePhone(String peer, String uuid) {
        return LiviBluetooth.page(peer, uuid);
    }

    private String[] removable() {
        return LiviStorage.roots(this);
    }

    private String[] sharedFolders() {
        return LiviStorage.folders(this);
    }

    private String[] removableList(String root, String path) {
        return LiviStorage.list(this, root, path);
    }

    private int removableOpen(String root, String path) {
        return LiviStorage.open(this, root, path);
    }

    private String[] hotspot(String name, String passphrase, int frequency) {
        return LiviHotspot.start(this, name, passphrase, frequency);
    }

    private void closeBluetooth() {
        LiviBluetooth.stop();
    }

    private void closeHotspot() {
        LiviHotspot.stop();
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == PERMISSIONS_REQUEST) {
            LiviLocation.start(this);
        }
        // This receiver test runs in its own Activity and needs no overlay permission.
    }

    private static boolean system(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
                || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE;
    }

    @Override
    public void finish() {
        dev.univ.nyanui.OpeningResult.report(getIntent(),false);
        moveTaskToBack(true);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        LiviNight.follow(config);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int action = event.getAction();
        if(action==KeyEvent.ACTION_DOWN)cancelDashboard();
        boolean answer=event.getKeyCode()==KeyEvent.KEYCODE_CALL;
        if ((answer || event.getKeyCode()==KeyEvent.KEYCODE_ENDCALL) && !original && projectionKind==1
                && (action==KeyEvent.ACTION_DOWN || action==KeyEvent.ACTION_UP)) {
            // Bluetooth keys have one owner in the OEM session listener.
            // Wi-Fi projection receives its keys through this window.
            if (!externalMusic && action==KeyEvent.ACTION_UP && !event.isCanceled()) phoneKey(answer,event.getEventTime());
            return true;
        }
        if (mediaSession != null && action == KeyEvent.ACTION_DOWN && WheelVolume.stockMediaKey(event.getKeyCode()))
            mediaSession.cancelVoice();
        if (externalMusic && !original && projectionKind == 1
                && WheelVolume.stockMediaKey(event.getKeyCode())
                && (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP)) {
            if (raceAudio != null) {
                if(action==KeyEvent.ACTION_DOWN)raceAudio.userTransport();
                if(resumed && streaming && !cameraVisible && hasWindowFocus())
                    raceAudio.wheel(event);
                else raceAudio.cancelWheel();
            }
            // Never duplicate the stock or Bluetooth command over CarPlay HID.
            return true;
        }
        if (system(event.getKeyCode())
                || (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP)) {
            return super.dispatchKeyEvent(event);
        }
        key(
                event.getKeyCode(),
                event.getScanCode(),
                event.getUnicodeChar(),
                action == KeyEvent.ACTION_DOWN,
                event.getRepeatCount() > 0);
        return true;
    }
}
