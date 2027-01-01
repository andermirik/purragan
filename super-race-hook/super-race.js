'use strict';

// For IncallVehicleSetting.apk SHA-256 e769a32b28aaa460ef8a8ec70d665d6cfa5cbb211f1b2bd3f7236d3088f26eae.
// Load into the existing vehicle-settings process. Initially observation only.
let enabled = false;
let ready = false;
let application = null;
let launchIntent = null;
let ownsTransition = false;
const scopes = new Map();
const replacements = [];
const embedded = globalThis.NYANPLAY_EMBEDDED === true;
let lastStatus = null;
let raceSound = 'off';
let toneState = 'idle';
let toneError = null;
let overlay = null;
let launchBridge = null;
// Overlay player. It deliberately requests neither audio focus nor a car source.
function createRaceOverlay(Java, context, notify) {
    const MediaPlayer = Java.use('android.media.MediaPlayer');
    const Input = Java.use('java.io.FileInputStream');
    const JavaFile = Java.use('java.io.File');
    const Attributes = Java.use('android.media.AudioAttributes$Builder');
    const Source = Java.use('com.incall.serversdk.source.SourceMngProxy');
    const Settings = Java.use('android.provider.Settings$System');
    const audio = context.getSystemService('audio');
    const AudioManager = Java.use('android.media.AudioManager');
    const manager = Java.cast(audio, AudioManager);
    let current = null;
    let epoch = 0;
    let deadline = null;
    let watch = null;

    function update(state, error = null) { notify(state, error); }
    function allowed() {
        return manager.getMode() === 0 && Source.getInstance().getCurrentSource() === 2 &&
            Settings.getInt.overload('android.content.ContentResolver', 'java.lang.String', 'int')
                .call(Settings, context.getContentResolver(), 'com.iflytek.autofly.tts.state', 0) !== 1;
    }
    function same(player) { return current !== null && current.player.equals(player); }
    function release(player) {
        try { player.release(); }
        catch (_) { update('error', 'Cannot release overlay player'); }
    }
    function stop(reason = 'stopped') {
        ++epoch;
        if (deadline !== null) clearTimeout(deadline);
        if (watch !== null) clearTimeout(watch);
        deadline = watch = null;
        const old = current;
        current = null;
        if (old !== null) {
            Java.scheduleOnMainThread(function () { release(old.player); });
            update(reason);
        }
    }
    function failed(player, message) {
        if (!same(player)) return;
        const retry = current.session > 0 && !current.started;
        const entering = current.entering;
        stop('error');
        if (retry) overlayPlayer.start(entering, false);
        else update('error', message);
    }
    function check(token) {
        Java.perform(function () {
            Java.scheduleOnMainThread(function () {
                if (token !== epoch || current === null) return;
                try {
                    if (!allowed()) { stop('interrupted'); return; }
                    watch = setTimeout(function () { check(token); }, 200);
                } catch (_) { failed(current.player, 'Cannot verify overlay route'); }
            });
        });
    }
    const Prepared = Java.registerClass({
        name: 'dev.univ.nyanplay.injected.RaceTonePreparedV4',
        implements: [Java.use('android.media.MediaPlayer$OnPreparedListener')],
        methods: { onPrepared: function (player) {
            if (!same(player)) return;
            try {
                if (!allowed()) { stop('interrupted'); return; }
                player.start();
                current.started = true;
                update('started'); // Android start is not proof of audible hardware mixing.
                check(epoch);
            } catch (_) { failed(player, 'Cannot start overlay player'); }
        }}
    });
    const Completed = Java.registerClass({
        name: 'dev.univ.nyanplay.injected.RaceToneCompletedV4',
        implements: [Java.use('android.media.MediaPlayer$OnCompletionListener')],
        methods: { onCompletion: function (player) { if (same(player)) stop('completed'); }}
    });
    const ErrorListener = Java.registerClass({
        name: 'dev.univ.nyanplay.injected.RaceToneErrorV4',
        implements: [Java.use('android.media.MediaPlayer$OnErrorListener')],
        methods: { onError: function (player, what, extra) {
            failed(player, 'Overlay decoder failed');
            return true;
        }}
    });
    const overlayPlayer = {
        stop: stop,
        start: function (entering, share = true) {
            stop('replaced');
            const token = epoch;
            // Do the optional Binder lookup off the vehicle UI thread.
            setImmediate(() => Java.perform(function () {
                if (token !== epoch) return;
                let session = 0;
                if (share) {
                    try { session = Java.use('dev.univ.nyanplay.car.CarServiceBroker').musicSession(); }
                    catch (_) { /* A standalone overlay has no car broker. */ }
                }
                Java.scheduleOnMainThread(() => prepare(token, entering, session));
            }));
        }
    };
    function prepare(token, entering, session) {
        if (token !== epoch) return;
        let fd = null;
        let player = null;
        try {
            if (!allowed()) { update('skipped'); return; }
            player = MediaPlayer.$new();
            current = {player: player, session, entering, started: false, prepared: Prepared.$new(),
                completed: Completed.$new(), error: ErrorListener.$new()};
            // USAGE_MEDIA + CONTENT_TYPE_MUSIC match the existing music bus.
            // USAGE_ASSISTANCE_SONIFICATION would select the separate system-sound bus.
            const attrs = Attributes.$new().setUsage(1).setContentType(2).build();
            if (session > 0) player.setAudioSessionId(session);
            player.setAudioAttributes(attrs);
            player.setVolume(1.0, 1.0);
            player.setLooping(false);
            player.setOnPreparedListener(current.prepared);
            player.setOnCompletionListener(current.completed);
            player.setOnErrorListener(current.error);
            // Build-time copies remove OEM leading silence; entry alone has extra gain and soft peak limiting.
            const path = '/data/local/tmp/nyanplay-hook/' + (entering ? 'race-in.wav' : 'race-out.wav');
            const length = JavaFile.$new(path).length();
            fd = Input.$new(path);
            player.setDataSource.overload('java.io.FileDescriptor', 'long', 'long')
                .call(player, fd.getFD(), 0, length);
            player.prepareAsync();
            update('preparing');
            deadline = setTimeout(function () {
                if (token !== epoch) return;
                Java.perform(function () { stop('timeout'); });
            }, entering ? 7500 : 5000);
        } catch (_) {
            if (player !== null && same(player)) failed(player, 'Cannot prepare overlay player');
            else update('error', 'Cannot prepare overlay player');
        } finally {
            if (fd !== null) {
                try { fd.close(); }
                catch (_) { update('error', 'Cannot close overlay asset'); }
            }
        }
    }
    return overlayPlayer;
}
// End overlay player.



function saveStatus(error = null) {
    if (!embedded) return;
    const root = '/data/local/tmp/nyanplay-hook/control/';
    try {
        const status = JSON.stringify({
            pid: Process.id, hookVersion: 10, ready: ready,
            enabled: enabled, transition: ownsTransition, error: error,
            raceSound: raceSound, toneState: toneState, toneError: toneError
        });
        if (status === lastStatus) return;
        File.writeAllText(root + 'state.tmp', status);
        const JavaFile = Java.use('java.io.File');
        if (!JavaFile.$new(root + 'state.tmp').renameTo(JavaFile.$new(root + 'state.json')))
            throw new Error('Cannot publish hook state');
        lastStatus = status;
    } catch (failure) {
        // Without confirmed state the launcher refuses another injection.
        send({event: 'state-unavailable', reason: String(failure)});
    }
}

function configure(value) {
    if (value) {
        if (!ready) throw new Error('Hook unavailable');
        launchIntent = application.getPackageManager().getLaunchIntentForPackage('dev.univ.nyanplay');
        if (launchIntent === null) throw new Error('PURRAGAN is not installed');
        launchIntent.addFlags(0x10000000 | 0x20000000);
    }
    enabled = value;
    if (!value && overlay !== null) overlay.stop('disabled');
    saveStatus();
}

function configureSound(value) {
    if (value !== 'off' && value !== 'overlay') throw new Error('Expected off or overlay');
    raceSound = value;
    if (value === 'off' && overlay !== null) overlay.stop('disabled');
    saveStatus();
}

function playOverlay(entering) {
    if (!enabled || raceSound !== 'overlay') return;
    try {
        if (overlay === null) overlay = createRaceOverlay(Java, application, function (state, error) {
            toneState = state;
            toneError = error;
            saveStatus();
        });
        overlay.start(entering);
    } catch (_) {
        toneState = 'error';
        toneError = 'Overlay API unavailable';
        saveStatus();
    }
}

function suppressed() {
    return scopes.get(Process.getCurrentThreadId()) === true;
}

Java.perform(function () {
    const Controller = Java.use('e.c.a.c.d.b');
    const Player = Java.use('com.incall.apps.vehiclesetting.utils.MediaPlayerUtils');
    const Vehicle = Java.use('com.incall.apps.vehiclesetting.ui.activity.VehicleActivity');
    const Keys = Java.use('com.incall.apps.vehiclesetting.utils.KeyUtils');
    const Context = Java.use('android.content.ContextWrapper');
    const ActivityThread = Java.use('android.app.ActivityThread');
    const Settings = Java.use('android.provider.Settings$System');
    const Cabin = Java.use('android.car.hardware.cabin.CarCabinManager');
    const trackMode = Controller.p.overload();
    const light = Controller.g.overload('int', 'int');
    // Resolve every signature before installing any replacement.
    const ringtone = Player.startRingtone.overload('android.content.Context', 'boolean');
    const ringtoneFile = Player.startRingtone.overload('android.content.Context', 'java.lang.String');
    const start = Context.startActivity.overload('android.content.Intent');
    const startOptions = Context.startActivity.overload('android.content.Intent', 'android.os.Bundle');
    const home = Keys.sendKeyIntent.overload('int');
    const tab = Vehicle.v0.overload('int');

    function replace(method, implementation) {
        replacements.push(method);
        method.implementation = implementation;
    }

    function opensVehicle(intent) {
        const component = intent.getComponent();
        return component !== null && component.getClassName().toString() ===
            'com.incall.apps.vehiclesetting.ui.activity.VehicleActivity';
    }

    // The OEM caches a default colour at service connection, even if the
    // cabin controller was not ready. Keep a snapshot for this transition only.
    const exitColorKey = 'atmo_color_state_exit_track';
    let entryColor = null;
    function validColor(value) {
        return Number.isInteger(value) && value >= 1 && value <= 64;
    }
    function captureColor(controller) {
        try {
            const value = controller.b.overload('int', 'int').call(controller,
                131072, Cabin.ID_BODY_LIGHT_ATMO_COLOR_STATE.value);
            return validColor(value) ? value : null;
        } catch (_) { return null; }
    }
    function restoreColorKey(snapshot) {
        if (snapshot === null) return;
        try {
            const resolver = application.getContentResolver();
            if (Settings.getInt.overload('android.content.ContentResolver', 'java.lang.String', 'int')
                    .call(Settings, resolver, exitColorKey, -1) !== snapshot)
                Settings.putInt(resolver, exitColorKey, snapshot);
        } catch (_) { /* A failed cache update must never block the OEM exit. */ }
    }

    function exitWithoutActivity(controller, snapshot) {
        // OEM exit dereferences w2 before checking null. Suppressing its entry
        // screen makes that path reproducible. Restore the OEM light values
        // and state directly when the Activity has never been created.
        controller.J2.value = false;
        const resolver = application.getContentResolver();
        const color = Settings.getInt.overload('android.content.ContentResolver', 'java.lang.String', 'int');
        const target = snapshot === null ? color.call(Settings, resolver, exitColorKey, -1) : snapshot;
        if (validColor(target)) light.call(controller, Cabin.ID_BODY_LIGHT_ATMO_COLOR_STATE.value, target);
        if (color.call(Settings, resolver, 'atmo_bri_level_exit_track', -1) === 0)
            light.call(controller, Cabin.ID_BODY_LIGHT_ATMO_BRIGHT_LEVEL.value, 1);
        Settings.putString(resolver, 'is_track_mode', 'no');
    }

    try {
        application = ActivityThread.currentApplication();
        if (application === null || application.getPackageName().toString() !==
                'com.incall.apps.vehiclesetting') throw new Error('Unexpected process');
        if(typeof createLaunchControlBridge === 'function') {
            try {launchBridge=createLaunchControlBridge(Java,application);}
            catch(_){send({event:'launch-control-unavailable'});}
        }
        // Validate the obfuscated fields without modifying the singleton.
        const controller = Controller.q();
        void controller.A2.value;
        void controller.J2.value;
        replace(ringtone, function (context, entering) {
            if (suppressed()) return;
            return ringtone.call(this, context, entering);
        });
        replace(ringtoneFile, function (context, file) {
            if (suppressed() && (String(file) === 'sai_in.wav' || String(file) === 'sai_out.wav')) return;
            return ringtoneFile.call(this, context, file);
        });
        replace(start, function (intent) {
            if (suppressed() && opensVehicle(intent)) return;
            return start.call(this, intent);
        });
        replace(startOptions, function (intent, options) {
            if (suppressed() && opensVehicle(intent)) return;
            return startOptions.call(this, intent, options);
        });
        replace(home, function (key) {
            if (suppressed() && key === 3) return;
            return home.call(this, key);
        });
        replace(tab, function (page) {
            if (suppressed() && page === 524288) return;
            return tab.call(this, page);
        });
        replace(trackMode, function () {
            const values = this.A2.value;
            const entering = values !== null && values.length > 0 && values[0] === 6;
            const changed = values !== null && values.length > 0 && this.J2.value !== entering;
            if (changed && overlay !== null) overlay.stop('transition');
            if (changed && !entering && ownsTransition) restoreColorKey(entryColor);
            if (changed && !entering && this.w2.value === null && ownsTransition) {
                const sound = enabled;
                exitWithoutActivity(this, entryColor);
                entryColor = null;
                ownsTransition = false;
                if (sound) playOverlay(false);
                saveStatus();
                send({event: 'super-race', entering: false, intercepted: true});
                return;
            }
            const thread = Process.getCurrentThreadId();
            const previous = scopes.get(thread);
            let intercept = enabled && changed;
            if (intercept && entering) {
                try {
                    // Launch before suppressing OEM UI. A rejected launch keeps the OEM path.
                    application.startActivity(launchIntent);
                } catch (error) {
                    intercept = false;
                    send({event: 'launch-rejected', reason: String(error)});
                }
            }
            const snapshot = intercept && entering ? captureColor(this) : null;
            scopes.set(thread, previous === true || intercept);
            try {
                if (changed) send({event: 'super-race', entering: entering, intercepted: intercept});
                const result = trackMode.call(this);
                if (changed && this.J2.value === entering) {
                    ownsTransition = intercept && entering;
                    entryColor = ownsTransition ? snapshot : null;
                    if (intercept) playOverlay(entering);
                }
                if (changed) saveStatus();
                return result;
            } finally {
                if (previous === undefined) scopes.delete(thread);
                else scopes.set(thread, previous);
            }
        });
        ready = true;
        send({event: 'ready', enabled: false});
        if (embedded) {
            function readCommand() {
                Java.perform(function () {
                    // This independent screen must not disable the working audio hook on an IPC failure.
                    if(launchBridge!==null) {
                        try {launchBridge.poll();}
                        catch(_){send({event:'launch-control-unavailable'});}
                    }
                    try {
                        const command = File.readAllText('/data/local/tmp/nyanplay-hook/control/command').trim();
                        let sound = 'off';
                        try { sound = File.readAllText('/data/local/tmp/nyanplay-hook/control/race_sound').trim(); }
                        catch (_) { sound = 'off'; }
                        configureSound(sound === 'overlay' ? 'overlay' : 'off');
                        const requested = command === 'enabled';
                        if (requested !== enabled) configure(requested);
                        else saveStatus();
                    } catch (error) {
                        enabled = false;
                        if (overlay !== null) overlay.stop('disabled');
                        saveStatus('Control channel unavailable');
                    }
                });
            }
            readCommand();
            setInterval(readCommand, 1000);
        }
    } catch (error) {
        enabled = false;
        for (const method of replacements) method.implementation = null;
        saveStatus('Hook initialization failed');
        send({event: 'unavailable', reason: String(error)});
    }
});

rpc.exports = {
    status() { return {ready: ready, enabled: enabled, transition: ownsTransition,
        raceSound: raceSound, toneState: toneState, toneError: toneError}; },
    setsound(value) {
        Java.performNow(function () { configureSound(value); });
        return {raceSound: raceSound};
    },
    setenabled(value) {
        if (typeof value !== 'boolean') throw new Error('Expected boolean');
        Java.performNow(function () {
            configure(value);
        });
        return {ready: ready, enabled: enabled};
    }
};
