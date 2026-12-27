'use strict';

// Suppress the OEM's automatic Bluetooth resume, never transport commands.
// The launcher verifies com.iflytek.autofly.mediagroup and the captured APK:
// SHA256 06fa662ef23531151587f9df0a33e4a04286337c20f0abdab069eae0bd23a55a.
// Reviewed source consumers (all matches in the captured sources):
// RBPointManager.hasAudioFocus(AudioSource): PlayManager.notifyInit:674 only.
// DeviceViewModel.tryBtPlay(boolean): FullBtInfoFragment initListener:54 and
// onHiddenChanged:133 only. Its explicit buttons call btPlay/btPause/btNext/btPre.
// Decompiled source SHA256:
// RBPointManager: f4d2dd3c779881787950197a795807f031f0344155863ccaebfdfdee10de69c2
// PlayManager: 229702426526adab3f472f4e0a87692fdc73ae619956f0782a9e375c4d6a87b8
// DeviceViewModel: e03ebc58e4d445a9b67c423790b8335ab98b06b3be0fabd312fbf43eaf89d5d1
// FullBtInfoFragment: 84f9d3e2a80333ba8eae139abbb4f51dd75d8dc5a85ac2de6ed4499f1ce4816b
// enabled means suppress automatic resume. Read at each automatic entry so a
// command change takes effect without a timer or a pause sent to the phone.
// state.enabled reports the last observed command, not a polling heartbeat.
(function () {
    const root = '/data/local/tmp/nyanplay-media-hook/control/';
    let ready = false;
    let enabled = false;
    let lastStatus = null;
    let JavaFile = null;
    const replacements = [];

    function publish(error) {
        const status = JSON.stringify({pid: Process.id, hookVersion: 1,
            ready: ready, enabled: enabled, error: error});
        if (status === lastStatus) return;
        try {
            File.writeAllText(root + 'state.tmp', status);
            if (!JavaFile.$new(root + 'state.tmp').renameTo(JavaFile.$new(root + 'state.json')))
                throw new Error('Cannot publish media hook state');
            lastStatus = status;
        } catch (_) {
            send({event: 'state-unavailable', reason: 'Cannot publish media hook state'});
        }
    }

    function suppress() {
        let error = null;
        try {
            const command = File.readAllText(root + 'command').trim();
            enabled = command === 'enabled';
            if (command !== 'enabled' && command !== 'disabled') error = 'Control command invalid';
        } catch (_) {
            enabled = false;
            error = 'Control channel unavailable';
        }
        publish(error);
        return enabled;
    }

    Java.perform(function () {
        try {
            JavaFile = Java.use('java.io.File');
            const RBPoint = Java.use('com.iflytek.autofly.mediagroup.model.pm.RBPointManager');
            const Device = Java.use('com.iflytek.autofly.cur.vm.media.DeviceViewModel');
            const focus = RBPoint.hasAudioFocus.overload(
                'com.iflytek.autofly.mediagroup.model.util.AudioChannelManager$AudioSource');
            const visibility = Device.tryBtPlay.overload('boolean');
            focus.implementation = function (source) {
                if (source !== null && source.name().toString() === 'BT_MUSIC' && suppress()) return false;
                return focus.call(this, source);
            };
            replacements.push(focus);
            visibility.implementation = function (visible) {
                if (visible && suppress()) return;
                // false must reach the OEM so mbTryPlay resets for a later visit.
                return visibility.call(this, visible);
            };
            replacements.push(visibility);
            ready = true;
            suppress();
            send({event: 'ready', enabled: enabled});
        } catch (_) {
            enabled = false;
            for (const method of replacements) method.implementation = null;
            publish('Hook initialization failed');
            send({event: 'unavailable', reason: 'Media hook initialization failed'});
        }
    });
}());
