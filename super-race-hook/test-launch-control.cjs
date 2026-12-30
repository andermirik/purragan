'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const {test} = require('node:test');

const source = fs.readFileSync(__dirname + '/launch-control.js', 'utf8');
const root = '/data/local/tmp/nyanplay-hook/control/';
const requestPath = root + 'launch-request.json';
const statePath = root + 'launch-state.json';
function id(n) { return '00000000-0000-4000-8000-' + String(n).padStart(12, '0'); }

function harness() {
    const files = new Map();
    const timers = [];
    const calls = {motion: [], reads: [], writes: [], publications: 0, singletons: 0, fileReads: []};
    const env = {time: 10000, raw: 2, acc: true, capability: 0, manager: true,
        readError: false, writeError: false, apply: false, failRename: false, failDelete: false,
        readLatency: 0, pendingPublishLatency: 0, gear: [0,3], valid: 0, speed: 0, age: 0, delay: 0};
    let serial = 100;
    const manager = {
        mCarPropertyMgr: {value: {getProperty(id, area) {
            calls.motion.push([id, area]);
            const value = {557921322: env.gear, 692073501: env.valid, 291504647: env.speed}[id];
            if (env.missing === id) return null;
            if (id === 291504647) env.time += env.delay;
            return {getPropertyId: () => id, getAreaId: () => area,
                getStatus: () => env.unavailable === id ? 1 : 0,
                getValue: () => value, getTimestamp: () => (env.time - env.age) * 1000000};
        }}},
        getIntProperty(property, area) {
            assert.equal(files.has(requestPath), false, 'claim deleted before car access');
            assert.equal([...files.keys()].some(path => path.includes('launch-claim-')), false);
            calls.reads.push([property, area]);
            env.time += env.readLatency;
            if (env.readError) throw Error('private read error');
            return env.raw;
        },
        setIntProperty(property, area, value) {
            assert.equal(files.has(requestPath), false);
            calls.writes.push([property, area, value]);
            if (env.writeError) throw Error('private write error');
            // Factory touch handler sends the opposite of the GET encoding.
            if (env.apply) env.raw = value === 2 ? 1 : 2;
        }
    };
    const controller = {
        get q2() {
            const config = Array.from({length: 52}, () => [0]);
            config[51][0] = env.capability;
            return {value: config};
        },
        get u2() { return {value: env.manager ? manager : null}; }
    };
    const classes = {
        'java.io.File': {$new(path) { return {path,
            exists() {return files.has(path);},
            length() {return Buffer.byteLength(files.get(path) || '');},
            delete() {if (env.failDelete) return false; return files.delete(path);},
            renameTo(target) {
                if (env.failRename || !files.has(path)) return false;
                files.set(target.path, files.get(path)); files.delete(path); return true;
            }
        }; }},
        'android.os.SystemClock': {elapsedRealtime() {return env.time;}, elapsedRealtimeNanos() {return env.time * 1000000;}},
        'java.lang.Integer': {}, 'java.lang.Float': {},
        'java.lang.reflect.Array': {getLength: a => a.length, get: (a, i) => a[i]},
        'java.util.UUID': {randomUUID() {return {toString() {return id(serial++);}};}},
        'e.c.a.c.d.b': {q() {calls.singletons++; return controller;}},
        'com.incall.apps.vehiclesetting.utils.VehicleSettingUtil': {
            get isAccOn() {return {value: env.acc};}
        }
    };
    const Java = {cast(v, type) {
        if(typeof v !== 'number') throw Error('wrong type');
        return type === classes['java.lang.Float'] ? {floatValue: () => v} : {intValue: () => v};
    }, use(name) {assert(classes[name], name); return classes[name];}, perform(fn) {fn();}};
    const context = {
        File: {
            readAllText(path) {
                calls.fileReads.push(path);
                if (!files.has(path)) throw Error('file missing'); return files.get(path);
            },
            writeAllText(path, text) {
                assert(Buffer.byteLength(text) <= 4096);
                if (path === root + 'launch-state.tmp') calls.publications++;
                files.set(path, text);
                if (JSON.parse(text).kind === 'pending') env.time += env.pendingPublishLatency;
            }
        },
        setTimeout(fn, delay) {timers.push({fn, at: env.time + delay});}
    };
    vm.runInNewContext(source, context);
    const app = {getPackageName() {return 'com.incall.apps.vehiclesetting';}};
    const bridge = context.createLaunchControlBridge(Java, app);
    function status() {return JSON.parse(files.get(statePath));}
    function request(action = 'read', overrides = {}) {
        const value = Object.assign({instance: bridge.instance, seq: id(serial++), action,
            expires: env.time + 6000, expectedRaw: action === 'read' ? null : env.raw}, overrides);
        files.set(requestPath, JSON.stringify(value));
        bridge.poll();
        return value;
    }
    function tick(ms = 250) {
        env.time += ms;
        const due = timers.filter(timer => timer.at <= env.time);
        for (const timer of due) timers.splice(timers.indexOf(timer), 1);
        for (const timer of due) timer.fn();
    }
    return {env, calls, files, bridge, status, request, tick, timers,
        another() {return context.createLaunchControlBridge(Java, app);}};
}

test('initial identity and idle polling do no car work, timers or repeated flash writes', () => {
    const h = harness();
    assert.deepEqual(h.status(), {instance: h.bridge.instance, commandVersion: 3, seq: null, kind: 'idle',
        raw: null, acc: null, capability: null, at: 0});
    assert.equal(h.bridge.identity(), h.bridge.instance);
    for (let n = 0; n < 100; n++) assert.equal(h.bridge.poll(), false);
    assert.equal(h.calls.singletons, 0);
    assert.equal(h.calls.publications, 1);
    assert.equal(h.timers.length, 0);
});

test('READ reports fixed native raw/ACC/capability without a setter, cap0 remains visible as metadata', () => {
    const h = harness();
    const req = h.request();
    assert.deepEqual(h.calls.reads, [[557855833, 16777216]]);
    assert.deepEqual(h.calls.writes, []);
    assert.equal(h.status().seq, req.seq);
    assert.equal(h.status().kind, 'read');
    assert.equal(h.status().raw, 2);
    assert.equal(h.status().acc, true);
    assert.equal(h.status().capability, 0);
    assert.equal(h.files.has(requestPath), false);
});

test('on/off issue one fixed explicit command, preserve OEM value semantics, then confirm reported state', () => {
    // Independent OEM trace: ACTION_DOWN is consumed before auto-toggle;
    // unchecked sends SET2 and GET1 means checked (and vice versa).
    for (const [action, initial, command, desired] of [['on', 2, 2, 1], ['off', 1, 1, 2]]) {
        const h = harness(); h.env.raw = initial; h.env.apply = true;
        const req = h.request(action);
        assert.deepEqual(h.calls.writes, [[557855833, 16777216, command]]);
        assert.equal(h.status().kind, 'pending');
        h.tick();
        assert.equal(h.status().seq, req.seq);
        assert.equal(h.status().kind, 'confirmed');
        assert.equal(h.status().reason, 'REPORTED_STATE');
        assert.equal(h.status().raw, desired);
        assert.notEqual(h.status().raw, command);
        for (let n = 0; n < 30; n++) h.tick();
        assert.equal(h.calls.writes.length, 1);
    }
});

test('only ON rechecks gear, validity, fresh zero and expiry just before writing', () => {
    for (const change of [{gear:[0,1]}, {gear:[1,3]}, {gear:[0,14]}, {gear:[0,-1]}, {gear:[]},
            {speed:0.1}, {speed:NaN}, {speed:'0'}, {valid:1}, {age:501}, {age:-1},
            ...[557921322,692073501,291504647].flatMap(id => [{missing:id},{unavailable:id}])]) {
        const h = harness();
        h.request('read');
        assert.equal(h.calls.motion.length, 0);
        Object.assign(h.env, change);
        h.request('on');
        assert.equal(h.status().reason, 'STOP_NOT_CONFIRMED');
        assert.equal(h.calls.writes.length, 0);
        const before = h.calls.motion.length;
        h.env.raw = 1;
        h.request('off');
        assert.equal(h.calls.motion.length, before);
        assert.equal(h.calls.writes.length, 1);
    }
    const h = harness(); h.env.age=500; h.env.gear=[0,0]; h.request('on');
    assert.deepEqual(h.calls.motion, [[557921322,0],[692073501,0],[291504647,0]]);
    assert.equal(h.calls.writes.length, 1);
    const late=harness(); late.env.delay=501; late.request('on', {expires:10500});
    assert.equal(late.status().reason, 'EXPIRED');
    assert.equal(late.calls.writes.length, 0);
});

test('strict request schema rejects malformed JSON, actions, UUIDs, expectedRaw and numeric strings', () => {
    const cases = [null, [], 1, {seq: 'not-uuid'}, {action: 'toggle'}, {action: 'ON'},
        {expires: '16000'}, {expires: 16000.5}, {expectedRaw: '2'}, {expectedRaw: 0},
        {expectedRaw: true}, {expectedRaw: null, action: 'on'}, {action: null}];
    for (const bad of cases) {
        const h = harness();
        if (bad === null || Array.isArray(bad) || typeof bad !== 'object') {
            h.files.set(requestPath, JSON.stringify(bad)); h.bridge.poll();
        } else h.request('on', bad);
        assert.equal(h.status().reason, 'INVALID_REQUEST', JSON.stringify(bad));
        assert.equal(h.calls.reads.length, 0);
        assert.equal(h.calls.writes.length, 0);
        assert.equal(h.files.has(requestPath), false);
    }
    const h = harness(); h.files.set(requestPath, '{invalid'); h.bridge.poll();
    assert.equal(h.status().reason, 'INVALID_REQUEST');
});

test('wrong instance and expired/overlong deadlines are consumed without touching car properties', () => {
    for (const [override, reason] of [[{instance: id(999)}, 'INSTANCE_MISMATCH'],
        [{expires: 10000}, 'EXPIRED'], [{expires: 9999}, 'EXPIRED'],
        [{expires: 16001}, 'EXPIRY_TOO_FAR']]) {
        const h = harness(); h.request('on', override);
        assert.equal(h.status().reason, reason);
        assert.equal(h.calls.reads.length, 0);
        assert.equal(h.calls.writes.length, 0);
        assert.equal(h.files.has(requestPath), false);
    }
});

test('a command expiring during Binder reads or pending-status I/O never reaches the setter', () => {
    for (const latency of ['readLatency', 'pendingPublishLatency']) {
        const h = harness(); h.env[latency] = 1001;
        h.request('on', {expires: h.env.time + 1000});
        assert.equal(h.status().kind, 'rejected');
        assert.equal(h.status().reason, 'EXPIRED');
        assert.equal(h.calls.writes.length, 0);
        assert.equal(h.timers.length, 0);
        // No orphaned active operation after an expired command.
        h.env[latency] = 0;
        h.request();
        assert.equal(h.status().kind, 'read');
    }
});

test('oversized requests are claimed and deleted without reading or parsing their contents', () => {
    const h = harness(); h.files.set(requestPath, 'x'.repeat(4097));
    assert.equal(h.bridge.poll(), true);
    assert.equal(h.status().reason, 'TOO_LARGE');
    assert.equal(h.files.has(requestPath), false);
    assert.equal([...h.files.keys()].some(path => path.includes('launch-claim-')), false);
    assert.equal(h.calls.fileReads.length, 0);
    assert.equal(h.calls.reads.length, 0);
    assert.equal(h.calls.writes.length, 0);
});

test('raw CAS and ACC are read again for each command; cap0 does not block explicit owner request', () => {
    const cases = [[{raw: 1}, 'STATE_CHANGED'], [{raw: 0}, 'UNKNOWN_RAW'],
        [{raw: '2'}, 'UNKNOWN_RAW'], [{raw: true}, 'UNKNOWN_RAW'],
        [{acc: false}, 'ACC_OFF'], [{acc: undefined}, 'ACC_UNKNOWN'],
        [{acc: 1}, 'ACC_UNKNOWN'], [{readError: true}, 'READ_FAILED'], [{manager: false}, 'UNAVAILABLE']];
    for (const [change, reason] of cases) {
        const h = harness(); h.request(); Object.assign(h.env, change);
        h.request('on', {expectedRaw: 2});
        assert.equal(h.status().reason, reason);
        assert.equal(h.calls.writes.length, 0);
    }
    const h = harness(); h.request('on');
    assert.equal(h.status().capability, 0);
    assert.equal(h.calls.writes.length, 1);
});

test('claim/delete failure prevents commands; successful claim is deleted even for invalid requests', () => {
    for (const failure of ['failRename', 'failDelete']) {
        const h = harness(); h.env[failure] = true;
        assert.throws(() => h.request('on'));
        assert.equal(h.calls.reads.length, 0);
        assert.equal(h.calls.writes.length, 0);
    }
});

test('duplicates cannot write again even after another request, re-dating or a case change of UUID', () => {
    const h = harness(); h.env.apply = true;
    const req = h.request('on', {seq: 'aabbccdd-0000-4000-8000-000000000001'}); h.tick();
    h.request();
    h.request('on', {...req, seq: req.seq.toUpperCase(), expires: h.env.time + 6000});
    assert.equal(h.status().reason, 'REPLAY');
    assert.equal(h.calls.writes.length, 1);
    h.tick(7000);
    h.request('on', {...req, expires: h.env.time + 6000});
    assert.equal(h.status().reason, 'REPLAY');
    assert.equal(h.calls.writes.length, 1);
});

test('BUSY rejection does not replace active seq or lose its later confirmation', () => {
    const h = harness();
    const first = h.request('on');
    const second = h.request('off');
    assert.equal(h.status().seq, first.seq);
    assert.equal(h.status().kind, 'pending');
    assert.equal(h.status().rejection.seq, second.seq);
    assert.equal(h.status().rejection.reason, 'BUSY');
    assert.equal(h.calls.writes.length, 1);
    h.env.raw = 1; h.tick();
    assert.equal(h.status().seq, first.seq);
    assert.equal(h.status().kind, 'confirmed');
    assert.equal(h.status().rejection.seq, second.seq);
    assert.equal(h.calls.writes.length, 1);
});

test('throwing setter is unknown, never retried, and does not expose exception text', () => {
    const h = harness(); h.env.writeError = true;
    h.request('on');
    assert.equal(h.status().kind, 'unknown');
    assert.equal(h.status().reason, 'WRITE_FAILED');
    for (let n = 0; n < 30; n++) {h.tick(); h.bridge.poll();}
    assert.equal(h.calls.writes.length, 1);
    assert.equal(h.timers.length, 0);
    assert.equal(h.files.get(statePath).includes('private'), false);
});

test('readback samples at 250ms through four seconds, mismatch/failure remain unknown without write retry', () => {
    for (const failure of ['mismatch', 'exception', 'unknown']) {
        const h = harness(); h.request('on');
        h.env.readError = failure === 'exception';
        if (failure === 'unknown') h.env.raw = 0;
        for (let n = 0; n < 15; n++) h.tick();
        assert.equal(h.status().kind, 'pending');
        h.tick();
        assert.equal(h.status().kind, 'unknown');
        assert.equal(h.status().reason, failure === 'mismatch' ? 'READBACK_TIMEOUT' : 'READBACK_FAILED');
        assert.equal(h.calls.writes.length, 1);
        assert.equal(h.calls.reads.length, 17);
        assert.equal(h.timers.length, 0);
    }
});

test('a desired value returned after a blocking readback crosses the deadline is unknown, not confirmed', () => {
    const h = harness(); h.env.apply = true;
    const req = h.request('on');
    h.env.readLatency = 4001;
    h.tick();
    assert.equal(h.status().seq, req.seq);
    assert.equal(h.status().raw, 1);
    assert.equal(h.status().kind, 'unknown');
    assert.equal(h.status().reason, 'READBACK_TIMEOUT');
    assert.equal(h.calls.writes.length, 1);
    assert.equal(h.calls.reads.length, 2);
    assert.equal(h.timers.length, 0);
    for (let n = 0; n < 20; n++) h.tick();
    assert.equal(h.calls.writes.length, 1);
    assert.equal(h.calls.reads.length, 2);
});

test('a replaced status instance/seq or new resident invalidates stale callback before it can read or publish', () => {
    for (const replacement of ['instance', 'seq', 'resident', 'deleted']) {
        const h = harness(); const old = h.request('on');
        const writes = h.calls.publications;
        if (replacement === 'resident') {
            const next = h.another();
            assert.notEqual(next.instance, h.bridge.instance);
            h.files.set(requestPath, JSON.stringify(old)); next.poll();
            assert.equal(h.status().reason, 'INSTANCE_MISMATCH');
        } else if (replacement === 'deleted') h.files.delete(statePath);
        else {
            const other = h.status(); other[replacement] = id(999);
            h.files.set(statePath, JSON.stringify(other));
        }
        const before = h.files.get(statePath);
        h.env.raw = 1; h.tick();
        assert.equal(h.files.get(statePath), before);
        assert.equal(h.calls.reads.length, 1);
        assert.equal(h.calls.writes.length, 1);
        assert.equal(h.calls.publications, writes + (replacement === 'resident' ? 2 : 0));
    }
});
