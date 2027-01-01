// 281RU. Leave transcription, dialogue and other guides with iFlytek.
Java.perform(function () {
    const pkg = 'com.iflytek.cutefly.speechclient.hmi';
    const app = Java.use('android.app.ActivityThread').currentApplication();
    if (!app || String(app.getPackageName()) !== pkg) return;
    const wake = String(app.getString(0x7f0d01cb)).trim();
    if (!wake) return;
    const App = Java.use(pkg + '.AutoFlyApp');
    const Window = Java.use(pkg + '.cd569windowview.PGSWindow');
    const PGS = Java.use('com.iflytek.autofly.voicecoreservice.cd569windowview.PGSManager');
    const show = Window.showView.overload();
    const sdk = 'com.iflytek.auto.speechclient.sdk.SDKLoader';
    const props = Java.use('android.os.SystemProperties');
    const receive = Java.use(sdk + '$HandCarPlayMessageReceiver').onReceive.overload(
        'android.content.Context', 'android.content.Intent');
    const message = Window.onMessage.overload('java.lang.String','java.lang.String','boolean','java.lang.String');
    function owned() {
        let fg = '';
        try { fg = String(props.get('persist.sys.fg.pkg', '')); } catch (_) {}
        return fg === 'dev.fio.livi' || fg === 'dev.univ.nyanplay';
    }
    function matches(text) {
        const value = String(text).trim();
        return value === wake || value.startsWith(wake + '：“');
    }
    let transcription = PGS.getInstance().isPGSWindow.value;
    let pending;
    function recheck() {
        clearGuide();
        if (pending !== undefined) clearTimeout(pending);
        // The OEM foreground property may lag the window notification.
        pending = setTimeout(clearGuide, 500);
    }
    function clearGuide() {
        Java.scheduleOnMainThread(function () {
            try {
                const window = App.pgsWindow.value;
                if (!window || transcription || PGS.getInstance().isPGSWindow.value || !owned()) return;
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
                    if (matches(text) && owned()) {
                        clearGuide();
                        return 0;
                    }
                    transcription = false;
                    if (matches(text)) recheck();
                }
            }
        } catch (_) {}
        return message.call(this, main, sub, flag, text);
    };
    show.implementation = function () {
        show.call(this);
        try { recheck(); } catch (_) {}
    };
    receive.implementation = function (context, intent) {
        receive.call(this, context, intent);
        try { if (intent && intent.getStringExtra('notification') === 'foreground') recheck(); } catch (_) {}
    };
    recheck();
    const status = new File('/data/local/tmp/nyanplay-hints/control/state.json', 'w');
    try {
        status.write(JSON.stringify({pid:Process.id, hookVersion:2, ready:true, enabled:true, error:null}));
    } finally { status.close(); }
});
