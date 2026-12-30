'use strict';

// Appended to the resident hook, not injected as a second script. The owner calls
// poll() inside Java.perform. No car reads, timers or writes happen while idle.
// Only the explicitly requested OEM setting is exposed; confirmation below is
// reported toggle state, never proof that the ECU is ready to perform a launch.
function createLaunchControlBridge(Java, context) {
    const root = '/data/local/tmp/nyanplay-hook/control/';
    const requestPath = root + 'launch-request.json';
    const statePath = root + 'launch-state.json';
    const JavaFile = Java.use('java.io.File');
    const Clock = Java.use('android.os.SystemClock');
    const Controller = Java.use('e.c.a.c.d.b');
    const Vehicle = Java.use('com.incall.apps.vehiclesetting.utils.VehicleSettingUtil');
    const instance = String(Java.use('java.util.UUID').randomUUID().toString());
    const claimPath = root + 'launch-claim-' + instance + '.json';
    const property = 557855833;
    const area = 16777216;
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
    // Requests are issued only by an explicit screen action. Retain their UUIDs
    // for this resident's lifetime so even a re-dated duplicate cannot write twice.
    const consumed = new Set();
    let active = null;
    let lastStatus = null;
    const commandVersion = 3;
    let state = {instance: instance, commandVersion, seq: null, kind: 'idle', raw: null,
        acc: null, capability: null, at: 0};

    if (context === null || String(context.getPackageName()) !== 'com.incall.apps.vehiclesetting')
        throw new Error('Unexpected Launch Control process');

    function now() { return Number(Clock.elapsedRealtime()); }
    function validRaw(value) { return value === 1 || value === 2; }
    function publish(next) {
        const text = JSON.stringify(next);
        if (text === lastStatus) return;
        File.writeAllText(root + 'launch-state.tmp', text);
        if (!JavaFile.$new(root + 'launch-state.tmp').renameTo(JavaFile.$new(statePath)))
            throw new Error('Cannot publish Launch Control state');
        state = next;
        lastStatus = text;
    }
    function result(seq, kind, reason, snapshot) {
        const value = snapshot || {raw: null, acc: null, capability: null};
        const next = {instance: instance, commandVersion, seq: seq, kind: kind, reason: reason,
            raw: value.raw, acc: value.acc, capability: value.capability, at: now()};
        if (state.rejection) next.rejection = state.rejection;
        publish(next);
    }
    function reject(seq, reason, snapshot) {
        if (active !== null) {
            // A second caller must not replace the first operation's pending or
            // eventual confirmed result. Serialized clients normally avoid this.
            publish(Object.assign({}, state, {rejection: {
                seq: seq, kind: 'rejected', reason: reason, at: now()
            }}));
        } else {
            result(seq, 'rejected', reason, snapshot);
        }
    }
    function snapshot() {
        const value = {raw: null, acc: null, capability: null};
        let controller = null;
        let manager = null;
        let error = null;
        try { controller = Controller.q(); }
        catch (_) { error = 'UNAVAILABLE'; }
        if (controller !== null) {
            try {
                const config = controller.q2.value;
                if (config !== null && config.length > 51 && config[51] !== null && config[51].length > 0) {
                    const flag = config[51][0];
                    if (Number.isInteger(flag)) value.capability = flag;
                }
            } catch (_) { /* Missing capability does not mean unsupported. */ }
            try { manager = controller.u2.value; }
            catch (_) { error = 'UNAVAILABLE'; }
        }
        try {
            const acc = Vehicle.isAccOn.value;
            if (typeof acc === 'boolean') value.acc = acc;
        } catch (_) { /* Unknown ACC must prevent a write, not imply ACC off. */ }
        if (manager === null) error = error || 'UNAVAILABLE';
        else {
            try {
                const raw = manager.getIntProperty(property, area);
                if (validRaw(raw)) value.raw = raw;
                else error = 'UNKNOWN_RAW';
            } catch (_) { error = 'READ_FAILED'; }
        }
        return {value: value, manager: manager, error: error};
    }
    // Same C281 properties and zero freshness as SprintSpeed/Sprint. Read
    // speed last: a queued command may outlive the zero that authorized it.
    function stopped(manager) {
        try {
            const properties = manager.mCarPropertyMgr.value;
            function read(id) {
                const event = properties.getProperty(id, 0);
                if (event === null || event.getPropertyId() !== id ||
                    event.getAreaId() !== 0 || event.getStatus() !== 0) throw Error('Unavailable');
                return event;
            }
            const Integer = Java.use('java.lang.Integer');
            const vector = Java.use('java.lang.reflect.Array');
            const gear = read(557921322).getValue();
            if (vector.getLength(gear) < 2 || Java.cast(vector.get(gear, 0), Integer).intValue() !== 0) return false;
            const code = Java.cast(vector.get(gear, 1), Integer).intValue();
            if (code < 0 || code === 1 || code >= 14) return false;
            if (Java.cast(read(692073501).getValue(), Integer).intValue() !== 0) return false;
            const speed = read(291504647);
            if (Java.cast(speed.getValue(), Java.use('java.lang.Float')).floatValue() !== 0) return false;
            const timestamp = Number(speed.getTimestamp());
            const age = Number(Clock.elapsedRealtimeNanos()) - timestamp;
            return timestamp > 0 && age >= 0 && age <= 500000000;
        } catch (_) { return false; }
    }
    function owns(op) {
        if (active !== op || state.instance !== instance || state.seq !== op.seq) return false;
        // A replaced/deleted status belongs to a newer resident or operation.
        // A delayed callback must never overwrite that operation's result.
        try {
            const published = JSON.parse(File.readAllText(statePath));
            return published.instance === instance && published.seq === op.seq;
        } catch (_) { return false; }
    }
    function readback(op) {
        Java.perform(function () {
            if (!owns(op)) { if (active === op) active = null; return; }
            const observed = snapshot();
            if (!owns(op)) { if (active === op) active = null; return; }
            // The Binder read itself can outlive the observation window. A late
            // matching value is not confirmation within this operation's deadline.
            if (now() >= op.deadline) {
                try { result(op.seq, 'unknown', observed.error ? 'READBACK_FAILED' : 'READBACK_TIMEOUT', observed.value); }
                finally { active = null; }
            } else if (observed.value.raw === op.desired) {
                try { result(op.seq, 'confirmed', 'REPORTED_STATE', observed.value); }
                finally { active = null; }
            } else {
                setTimeout(function () { readback(op); }, 250);
            }
        });
    }
    function handle(request) {
        const seq = request !== null && typeof request === 'object' &&
            typeof request.seq === 'string' && uuid.test(request.seq) ? request.seq.toLowerCase() : null;
        if (seq === null || Array.isArray(request) ||
                typeof request.instance !== 'string' ||
                !Number.isSafeInteger(request.expires) ||
                (request.action !== 'read' && request.action !== 'on' && request.action !== 'off') ||
                (request.expectedRaw !== null && !validRaw(request.expectedRaw)) ||
                (request.action !== 'read' && !validRaw(request.expectedRaw))) {
            reject(seq, 'INVALID_REQUEST');
            return;
        }
        if (request.instance !== instance) { reject(seq, 'INSTANCE_MISMATCH'); return; }
        if (consumed.has(seq)) { reject(seq, 'REPLAY'); return; }
        consumed.add(seq);
        const time = now();
        if (request.expires <= time) { reject(seq, 'EXPIRED'); return; }
        if (request.expires > time + 6000) { reject(seq, 'EXPIRY_TOO_FAR'); return; }
        if (active !== null) { reject(seq, 'BUSY'); return; }

        const observed = snapshot();
        if (request.action === 'read') {
            result(seq, observed.error ? 'unknown' : 'read', observed.error || 'OK', observed.value);
            return;
        }
        // Binder reads can block longer than the request's remaining lifetime.
        if (request.expires <= now()) { reject(seq, 'EXPIRED', observed.value); return; }
        if (observed.error || !validRaw(observed.value.raw)) {
            reject(seq, observed.error || 'UNKNOWN_RAW', observed.value);
            return;
        }
        if (observed.value.acc !== true) {
            reject(seq, observed.value.acc === false ? 'ACC_OFF' : 'ACC_UNKNOWN', observed.value);
            return;
        }
        if (observed.value.raw !== request.expectedRaw) {
            reject(seq, 'STATE_CHANGED', observed.value);
            return;
        }
        // Capability 0 hides the factory row; it is deliberately not a guard for
        // this owner-authorized experimental command. No other ECU preconditions
        // are claimed here. The app displays the factory warnings beside controls.
        // OEM consumes ACTION_DOWN before the switch toggles. Its model sends
        // 2 from unchecked (enable), 1 from checked (disable). Reported state
        // uses the opposite encoding: 1 is checked, 2 is unchecked.
        const op = {seq: seq, command: request.action === 'on' ? 2 : 1,
            desired: request.action === 'on' ? 1 : 2, deadline: 0};
        result(seq, 'pending', 'AWAITING_READBACK', observed.value);
        // Publishing the status is also I/O. Check immediately before the only
        // write, and never leave an active operation if publishing itself fails.
        if (request.expires <= now()) { reject(seq, 'EXPIRED', observed.value); return; }
        if (request.action === 'on') {
            if (!stopped(observed.manager)) { reject(seq, 'STOP_NOT_CONFIRMED', observed.value); return; }
            if (request.expires <= now()) { reject(seq, 'EXPIRED', observed.value); return; }
        }
        active = op;
        try {
            observed.manager.setIntProperty(property, area, op.command);
        } catch (_) {
            // A throwing setter may already have transmitted. Never retry it or
            // claim rejection proves that the underlying setting stayed unchanged.
            try { result(seq, 'unknown', 'WRITE_FAILED', observed.value); }
            finally { active = null; }
            return;
        }
        op.deadline = now() + 4000;
        setTimeout(function () { readback(op); }, 250);
    }
    publish(state);
    return {
        instance: instance,
        identity: function () { return instance; },
        poll: function () {
            const request = JavaFile.$new(requestPath);
            if (!request.exists()) return false;
            // Rename first so a newly published request cannot be removed in
            // place of this one. Delete the claimed request before validation or
            // any car access. A crash/parse error cannot leave a retryable command.
            const claimed = JavaFile.$new(claimPath);
            if (!request.renameTo(claimed)) throw new Error('Cannot claim Launch Control request');
            let text;
            let tooLarge = false;
            try {
                tooLarge = Number(claimed.length()) > 4096;
                if (!tooLarge) text = File.readAllText(claimPath);
            }
            finally {
                if (!claimed.delete()) throw new Error('Cannot consume Launch Control request');
            }
            if (tooLarge) { reject(null, 'TOO_LARGE'); return true; }
            let value;
            try { value = JSON.parse(text); }
            catch (_) { reject(null, 'INVALID_REQUEST'); return true; }
            handle(value);
            return true;
        }
    };
}
