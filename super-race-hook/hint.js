// 281RU. Leave transcription, dialogue and other guides with iFlytek.
let attempts = 0;
function installGuide() {
    const pkg = 'com.iflytek.cutefly.speechclient.hmi';
    const app = Java.use('android.app.ActivityThread').currentApplication();
    if (!app) {
        // At cold boot the process can precede its Application.
        if (++attempts < 40) setTimeout(() => Java.perform(installGuide), 250);
        return;
    }
    if (String(app.getPackageName()) !== pkg) return;
    const wake = String(app.getString(0x7f0d01cb)).trim();
    if (!wake) return;
    const App = Java.use(pkg + '.AutoFlyApp');
    const Window = Java.use(pkg + '.cd569windowview.PGSWindow');
    const PGS = Java.use('com.iflytek.autofly.voicecoreservice.cd569windowview.PGSManager');
    const show = Window.showView.overload();
    const message = Window.onMessage.overload('java.lang.String','java.lang.String','boolean','java.lang.String');
    function matches(text) {
        const value = String(text).trim();
        return value === wake || value.startsWith(wake + '：“');
    }
    let transcription = PGS.getInstance().isPGSWindow.value;
    let pending;
    function recheck() {
        clearGuide();
        if (pending !== undefined) clearTimeout(pending);
        // An earlier updateText runnable can still be queued on the UI thread.
        pending = setTimeout(clearGuide, 500);
    }
    function clearGuide() {
        Java.scheduleOnMainThread(function () {
            try {
                const window = App.pgsWindow.value;
                if (!window || transcription || PGS.getInstance().isPGSWindow.value) return;
                const view = window.PGS_TEXT_View.value;
                if (matches(view.getText()) && !String(window.PGS_EDIT_TEXT.value.getText()))
                    view.setText.overload('java.lang.CharSequence').call(view, '');
            } catch (_) {}
        });
    }
    message.implementation = function (main, sub, flag, text) {
        try {
            if (main === 'PGS') {
                if (sub === 'pgs') transcription = true;
                if (sub === 'guid') {
                    if (matches(text)) {
                        clearGuide();
                        return 0;
                    }
                    transcription = false;
                }
            }
        } catch (_) {}
        return message.call(this, main, sub, flag, text);
    };
    show.implementation = function () {
        show.call(this);
        try { recheck(); } catch (_) {}
    };
    recheck();
    const status = new File('/data/local/tmp/nyanplay-hints/control/state.json', 'w');
    try {
        status.write(JSON.stringify({pid:Process.id, hookVersion:3, ready:true, enabled:true, error:null}));
    } finally { status.close(); }
}
Java.perform(installGuide);
