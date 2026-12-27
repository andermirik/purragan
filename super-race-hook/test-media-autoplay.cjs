const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');

const root = '/data/local/tmp/nyanplay-media-hook/control/';
const payload = fs.readFileSync(__dirname + '/media-autoplay.js', 'utf8');
function method(original) {
    return {implementation: null,
        call(self, ...args) {return original.apply(self, args);},
        invoke(self, ...args) {return (this.implementation || original).apply(self, args);}};
}
function harness(command = 'disabled', options = {}) {
    const files = new Map([[root + 'command', command]]);
    const calls = {focus: 0, visibility: [], play: 0, pause: 0, next: 0, previous: 0, reads: 0};
    const events = [];
    const focus = method(function (source) {
        calls.focus++;
        assert.equal(this, owner);
        return source !== null && source.name() === 'BT_MUSIC' ? this.focus : false;
    });
    const visibility = method(function (value) {
        calls.visibility.push(value);
        if (value !== this.mbTryPlay) {
            if (value) this.btPlay();
            this.mbTryPlay = value;
        }
    });
    const owner = {focus: true, mbTryPlay: false,
        btPlay() {calls.play++;}, btPause() {calls.pause++;},
        btNext() {calls.next++;}, btPre() {calls.previous++;}};
    const classes = {
        'java.io.File': {$new(path) {return {path, renameTo(target) {
            if (options.renameFails) return false;
            files.set(target.path, files.get(path)); files.delete(path); return true;
        }};}},
        'com.iflytek.autofly.mediagroup.model.pm.RBPointManager': {hasAudioFocus: {overload(type) {
            assert.equal(type, 'com.iflytek.autofly.mediagroup.model.util.AudioChannelManager$AudioSource');
            return focus;
        }}},
        'com.iflytek.autofly.cur.vm.media.DeviceViewModel': {tryBtPlay: {overload(type) {
            assert.equal(type, 'boolean'); return visibility;
        }}}
    };
    if (options.missingDevice) delete classes['com.iflytek.autofly.cur.vm.media.DeviceViewModel'];
    if (options.failSecondHook) Object.defineProperty(visibility, 'implementation', {
        get() {return null;}, set(value) {if (value !== null) throw Error('hook failed');}
    });
    const context = {
        Process: {id: 456}, send(value) {events.push(value);},
        Java: {perform(f) {f();}, use(name) {assert(classes[name], name); return classes[name];}},
        File: {
            readAllText(path) {calls.reads++; if (!files.has(path)) throw Error('missing'); return files.get(path);},
            writeAllText(path, value) {if (options.writeFails) throw Error('unwritable'); files.set(path, value);}
        },
        setInterval() {throw Error('polling forbidden');}, setTimeout() {throw Error('timer forbidden');}
    };
    vm.runInNewContext(payload, context);
    return {files, calls, events, focus, visibility, owner,
        state() {return JSON.parse(files.get(root + 'state.json'));},
        command(value) {if (value === null) files.delete(root + 'command'); else files.set(root + 'command', value);}};
}
const bt = {name() {return 'BT_MUSIC';}};
const radio = {name() {return 'FM';}};

const initial = harness('enabled');
assert.deepEqual(initial.state(), {pid: 456, hookVersion: 1, ready: true, enabled: true, error: null});
assert.equal(initial.focus.invoke(initial.owner, bt), false);
initial.visibility.invoke(initial.owner, true);
assert.equal(initial.calls.focus, 0); assert.equal(initial.calls.play, 0);

// Disabled preserves original values, receiver and visibility/reset side effects.
const h = harness();
assert.deepEqual(h.state(), {pid: 456, hookVersion: 1, ready: true, enabled: false, error: null});
assert.equal(h.focus.invoke(h.owner, bt), true);
h.visibility.invoke(h.owner, true); assert.equal(h.calls.play, 1);
h.visibility.invoke(h.owner, false); assert.equal(h.owner.mbTryPlay, false);

// Both OEM automatic entry points stop without writing persistent state or pausing.
h.command('enabled\n');
assert.equal(h.focus.invoke(h.owner, bt), false);
h.visibility.invoke(h.owner, true);
assert.equal(h.calls.play, 1); assert.equal(h.owner.mbTryPlay, false);
assert.equal(h.state().enabled, true);
const reads = h.calls.reads;
assert.equal(h.focus.invoke(h.owner, radio), false);
assert.equal(h.focus.invoke(h.owner, null), false);
h.visibility.invoke(h.owner, false);
assert.equal(h.calls.reads, reads); // No control I/O for unrelated sources/reset.
assert.equal(h.calls.pause, 0);

// Manual OEM controls remain the original methods even while suppression is on.
h.owner.btPlay(); h.owner.btPause(); h.owner.btNext(); h.owner.btPre();
assert.equal(h.calls.play, 2); assert.equal(h.calls.pause, 1);
assert.equal(h.calls.next, 1); assert.equal(h.calls.previous, 1);

// Read each automatic event: command flips work immediately with no timer.
h.command('disabled');
assert.equal(h.focus.invoke(h.owner, bt), true);
h.visibility.invoke(h.owner, true); assert.equal(h.calls.play, 3);
h.command('enabled'); h.visibility.invoke(h.owner, false);
assert.equal(h.owner.mbTryPlay, false);
h.visibility.invoke(h.owner, true); assert.equal(h.calls.play, 3);

// Missing/invalid control fails open; recovery clears its observed error.
for (const value of [null, '', 'not-enabled']) {
    h.command(value);
    assert.equal(h.focus.invoke(h.owner, bt), true);
    h.visibility.invoke(h.owner, true); h.visibility.invoke(h.owner, false);
    assert.equal(h.state().enabled, false); assert(h.state().error);
}
h.command('enabled'); assert.equal(h.focus.invoke(h.owner, bt), false);
assert.equal(h.state().error, null);
h.command('disabled'); h.owner.focus = false;
assert.equal(h.focus.invoke(h.owner, bt), false); // Never manufacture focus.

// Installation is transactional: no surviving partial hook on initialization failure.
for (const options of [{missingDevice: true}, {failSecondHook: true}]) {
    const failed = harness('enabled', options);
    assert.equal(failed.focus.implementation, null);
    assert.equal(failed.visibility.implementation, null);
    assert.equal(failed.state().ready, false);
    assert.equal(failed.state().enabled, false);
    assert.equal(failed.state().error, 'Hook initialization failed');
}
for (const options of [{writeFails: true}, {renameFails: true}]) {
    const failed = harness('enabled', options);
    assert(failed.events.some(event => event.event === 'state-unavailable'));
    assert.equal(failed.focus.invoke(failed.owner, bt), false);
}
console.log('OK OEM automatic resume, manual transport, command changes, fail-open and partial-hook rollback');
