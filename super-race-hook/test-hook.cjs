const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');

const methods = new Map();
function method(name, original = () => {}) {
    const handle = {
        implementation: null,
        call(self, ...args) { return original.apply(self, args); },
        invoke(self, ...args) { return (handle.implementation || original).apply(self, args); }
    };
    methods.set(name, handle);
    return handle;
}
function overload(handle) { return {overload() { return handle; }}; }
const calls = {sound: 0, screen: 0, home: 0, tab: 0, launch: 0, state: null, lights: []};
let launchFails = false;
let actual=28, saved=3, readCount=0, savedOnExit;
const controller = {A2: {value: [6]}, J2: {value: false}, w2: {value: null},
    b: overload(method('read', (group, id)=>{
        assert.equal(group,131072);assert.equal(id,557845027);readCount++;
        if(actual===null)throw Error('offline');
        return actual;
    }))};
const sound = method('sound', () => calls.sound++);
const file = method('file', () => calls.sound++);
const screen = method('screen', () => calls.screen++);
const options = method('options', () => calls.screen++);
const home = method('home', () => calls.home++);
const tab = method('tab', () => calls.tab++);
const intent = {getComponent() { return {getClassName() {return 'com.incall.apps.vehiclesetting.ui.activity.VehicleActivity'; }}; }};
const track = method('track', function () {
    const active = this.A2.value[0] === 6;
    if (this.J2.value === active) return;
    this.J2.value = active;
    sound.invoke(null, null, active);
    if (active) screen.invoke(null, intent);
    else {savedOnExit=saved;home.invoke(null, 3); tab.invoke(null, 524288);}
    calls.state = active ? 'yes' : 'no';
});
const light = method('light', (key, value) => {
    calls.lights.push([key, value]);
    assert.equal(controller.J2.value, false);
    track.invoke(controller); // A synchronous repeated sensor notification is a no-op.
});
const settings = {
    getInt: overload(method('getInt', (_,key) => key==='atmo_color_state_exit_track'?saved:0)),
    putInt(_,key,n) {assert.equal(key,'atmo_color_state_exit_track');saved=n;return true;},
    putString(resolver, key, value) {calls.state = value;}
};
const app = {
    getPackageName() {return 'com.incall.apps.vehiclesetting';},
    getContentResolver() {return {};},
    startActivity() {if (launchFails) throw Error('rejected'); calls.launch++;},
    getPackageManager() {return {getLaunchIntentForPackage() {return {addFlags() {}};}};}
};
const classes = {
    'e.c.a.c.d.b': {p: overload(track), g: overload(light), q() {return controller;}},
    'com.incall.apps.vehiclesetting.utils.MediaPlayerUtils': {startRingtone: {overload(...args) {return args[1] === 'boolean' ? sound : file;}}},
    'com.incall.apps.vehiclesetting.ui.activity.VehicleActivity': {v0: overload(tab)},
    'com.incall.apps.vehiclesetting.utils.KeyUtils': {sendKeyIntent: overload(home)},
    'android.content.ContextWrapper': {startActivity: {overload(...args) {return args.length === 1 ? screen : options;}}},
    'android.app.ActivityThread': {currentApplication() {return app;}},
    'android.provider.Settings$System': settings,
    'android.car.hardware.cabin.CarCabinManager': {ID_BODY_LIGHT_ATMO_COLOR_STATE: {value: 557845027}, ID_BODY_LIGHT_ATMO_BRIGHT_LEVEL: {value: 557845026}}
};
const context = {Process: {getCurrentThreadId() {return 1;}}, rpc: {}, send() {},
    Java: {perform(f) {f();}, performNow(f) {f();}, use(name) {assert(classes[name], name); return classes[name];}}};
vm.runInNewContext(fs.readFileSync(__dirname + '/super-race.js', 'utf8'), context);
const rpc = context.rpc.exports;
assert(rpc.status().ready);
track.invoke(controller); // Observation preserves every original operation.
assert.equal(calls.sound, 1); assert.equal(calls.screen, 1);
controller.J2.value = false;
rpc.setenabled(true);
track.invoke(controller);
assert.equal(calls.sound, 1); assert.equal(calls.screen, 1); assert.equal(calls.launch, 1);
assert.equal(calls.state, 'yes');
sound.invoke(null, null, true); screen.invoke(null, intent); home.invoke(null, 3); tab.invoke(null, 524288);
assert.equal(calls.sound, 2); assert.equal(calls.screen, 2); assert.equal(calls.home, 1); assert.equal(calls.tab, 1);
rpc.setenabled(false); // Exit restoration remains available after disabling.
controller.A2.value = [0]; track.invoke(controller);
assert.equal(calls.state, 'no'); assert.equal(controller.J2.value, false);
assert.equal(calls.lights.length, 2); assert.equal(rpc.status().transition, false);
assert.deepEqual(calls.lights[0],[557845027,28]);assert.equal(saved,28);
rpc.setenabled(true); launchFails = true; controller.A2.value = [6]; track.invoke(controller);
assert.equal(calls.sound, 3); assert.equal(calls.screen, 3); // Rejected NyanPlay launch keeps OEM behavior.
console.log('OK observe, scoped redirect, outside calls, null Activity exit, disable and rejected launch');

const root = '/data/local/tmp/nyanplay-hook/control/';
const files = new Map([[root + 'command', 'enabled']]);
const timers = [];
let writes = 0;
classes['java.io.File'] = {$new(path) {return {renameTo(target) {
    files.set(target.path, files.get(path)); files.delete(path); return true;
}, path};}};
const autonomous = {...context, rpc: {}, NYANPLAY_EMBEDDED: true,
    Process: {...context.Process, id: 123},
    File: {
        writeAllText(path, value) {writes++; files.set(path, value);},
        readAllText(path) {if (!files.has(path)) throw Error('missing'); return files.get(path);}
    },
    setInterval(callback) {timers.push(callback);}
};
controller.A2.value = [6]; controller.J2.value = false; launchFails = false;
vm.runInNewContext(fs.readFileSync(__dirname + '/super-race.js', 'utf8'), autonomous);
assert.equal(autonomous.rpc.exports.status().enabled, true);
const initialWrites = writes;
timers[0](); timers[0]();
assert.equal(writes, initialWrites); // Idle polling must not write flash repeatedly.
track.invoke(controller);
assert.equal(JSON.parse(files.get(root + 'state.json')).transition, true);
files.set(root + 'command', 'disabled'); timers[0]();
assert.equal(autonomous.rpc.exports.status().enabled, false);
assert.equal(autonomous.rpc.exports.status().transition, true);
controller.A2.value = [0]; track.invoke(controller);
assert.equal(JSON.parse(files.get(root + 'state.json')).transition, false);
files.delete(root + 'command'); timers[0]();
assert.equal(JSON.parse(files.get(root + 'state.json')).error, 'Control channel unavailable');
console.log('OK autonomous command, confirmed state, no idle writes and safe disable during transition');

const played = [], stopped = [];
autonomous.createRaceOverlay = (java, owner, report) => ({
    start(entering) {played.push(entering);report('started', null);},
    stop(reason) {stopped.push(reason);}
});
files.set(root + 'command', 'enabled');
files.set(root + 'race_sound', 'overlay');
timers[0]();
controller.A2.value = [6];track.invoke(controller);
assert.deepEqual(played, [true]);
controller.A2.value = [0];track.invoke(controller);
assert.deepEqual(played, [true, false]);
assert(stopped.includes('transition'));
files.set(root + 'race_sound', 'off');timers[0]();
assert(stopped.includes('disabled'));
controller.A2.value = [6];track.invoke(controller);
assert.deepEqual(played, [true, false]);
files.set(root + 'command', 'disabled');timers[0]();
controller.A2.value = [0];track.invoke(controller);
assert.deepEqual(played, [true, false]);
const overlayState = JSON.parse(files.get(root + 'state.json'));
assert.equal(overlayState.hookVersion, 10);
assert.equal(overlayState.raceSound, 'off');
console.log('OK overlay opt-in command, enter and null-Activity exit, replacement, disable and hook version 10');
files.set(root+'command','enabled');timers[0]();
for (const color of [12,3,64,1,0,-2,65,null]) {
    actual=color;
    controller.w2.value={};
    controller.A2.value=[6];track.invoke(controller);
    const before=readCount;
    actual=15;
    track.invoke(controller);
    assert.equal(readCount,before);
    saved=21;
    controller.A2.value=[0];track.invoke(controller);
    assert.equal(savedOnExit,color>0 && color<=64?color:21);
}
controller.w2.value=null;
for(const cache of [-1,0,65,12]){
    actual=null;saved=cache;calls.lights=[];
    controller.A2.value=[6];track.invoke(controller);
    controller.A2.value=[0];track.invoke(controller);
    assert.deepEqual(calls.lights.filter(x=>x[0]===557845027),cache===12?[[557845027,12]]:[]);
}
console.log('OK cabin colour per transition, duplicates, disabled, valid white, unavailable and invalid cache');
