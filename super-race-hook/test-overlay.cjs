'use strict';
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const source = fs.readFileSync(__dirname + '/super-race.js', 'utf8');
const start = source.indexOf('function createRaceOverlay(');
const end = source.indexOf('// End overlay player.', start);
assert(start >= 0 && end > start);
let route = 2, mode = 0, tts = 0;
let nextTimer = 1, queue = null;
const timers = new Map(), players = [], files = [], reports = [];
const state = {
    setTimeout(task, delay) { const id=nextTimer++;timers.set(id,{task,delay});return id; },
    clearTimeout(id) { timers.delete(id); },
};
function later(delay) {
    const timer=[...timers].find(([id,value])=>value.delay===delay);
    assert(timer, 'Missing timer '+delay);
    timers.delete(timer[0]);timer[1].task();
}
const manager = {
    getMode() {return mode;},
    requestAudioFocus() {throw Error('Focus request is forbidden');}
};
const context = {
    getSystemService() {return manager;},
    getContentResolver() {return {};},
};
function player() {
    const p={releases:0,starts:0,attrs:null,loop:null,volume:null,
        equals(other){return this===other;},
        setAudioSessionId(id){assert(!this.preparing);this.session=id;if(id===99)throw Error('denied');},
        setAudioAttributes(a){this.attrs=a;},
        setVolume(a,b){this.volume=[a,b];},
        setLooping(v){this.loop=v;},
        setOnPreparedListener(v){this.prepared=v;},
        setOnCompletionListener(v){this.completed=v;},
        setOnErrorListener(v){this.error=v;},
        prepareAsync(){this.preparing=true;},
        start(){this.starts++;},
        release(){this.releases++;assert(this.releases===1,'Player released twice');}
    };
    p.setDataSource={overload(...types){
        assert.deepEqual(types,['java.io.FileDescriptor','long','long']);
        return {call(self,fd,offset,length){assert.equal(self,p);assert.equal(fd,'fd');assert.equal(offset,0);assert.equal(length,1234);}};
    }};
    players.push(p);return p;
}
const classes = {
    'java.io.File': {$new(path){return {length(){return 1234;}};}},
    'java.io.FileInputStream': {$new(name){
        const file={name,closed:0,getFD(){return 'fd';},close(){this.closed++;}};
        files.push(file);return file;
    }},
    'android.media.MediaPlayer': {$new: player},
    'android.media.AudioAttributes$Builder': {$new() {
        const a={};return {setUsage(x){a.usage=x;return this;},setContentType(x){a.content=x;return this;},build(){return a;}};
    }},
    'com.incall.serversdk.source.SourceMngProxy': {getInstance(){return {
        getCurrentSource(){return route;},requestSource(){throw Error('Source change forbidden');}
    };}},
    'android.provider.Settings$System': {getInt:{overload(){return {call(){return tts;}};}}},
    'android.media.AudioManager': {},
};
const Java = {
    use(name){if(name.includes('$On'))return {};assert(name in classes,name);return classes[name];},
    cast(object){return object;},
    registerClass(spec){return {$new(){return Object.assign({},spec.methods);}};},
    scheduleOnMainThread(task){if(queue)queue.push(task);else task();},
    perform(task){task();},
};
state.setImmediate = task => task();
vm.createContext(state);
vm.runInContext(source.slice(start,end)+'\nthis.factory=createRaceOverlay;',state);
const overlay=state.factory(Java,context,(...report)=>reports.push(report));
overlay.start(true);
const p=players.at(-1);
assert.equal(files.at(-1).name,'/data/local/tmp/nyanplay-hook/race-in.wav');assert.equal(files.at(-1).closed,1);
assert.equal(p.attrs.usage,1);assert.equal(p.attrs.content,2);assert.equal(p.loop,false);
assert.deepEqual(p.volume,[1,1]);assert.equal(p.starts,0);
p.prepared.onPrepared(p);assert.equal(p.starts,1);assert.equal(reports.at(-1)[0],'started');
p.completed.onCompletion(p);assert.equal(p.releases,1);assert.equal(timers.size,0);
overlay.start(true);const old=players.at(-1);old.prepared.onPrepared(old);
overlay.start(false);const current=players.at(-1);
assert.equal(old.releases,1);assert.equal(files.at(-1).name,'/data/local/tmp/nyanplay-hook/race-out.wav');
old.prepared.onPrepared(old);old.completed.onCompletion(old);
assert.equal(current.releases,0);assert.equal(current.starts,0);
current.prepared.onPrepared(current);route=3;later(200);
assert.equal(current.releases,1);assert.equal(reports.at(-1)[0],'interrupted');
route=2;mode=3;const count=players.length;overlay.start(true);assert.equal(players.length,count);
assert.equal(reports.at(-1)[0],'skipped');mode=0;
overlay.start(true);const muted=players.at(-1);tts=1;muted.prepared.onPrepared(muted);
assert.equal(muted.starts,0);assert.equal(muted.releases,1);tts=0;
overlay.start(false);const broken=players.at(-1);assert.equal(broken.error.onError(broken,1,1),true);
assert.equal(broken.releases,1);assert.equal(reports.at(-1)[0],'error');
overlay.start(true);const waiting=players.at(-1);later(7500);assert.equal(waiting.releases,1);
assert.equal(reports.at(-1)[0],'timeout');
overlay.start(false);const disabling=players.at(-1);overlay.stop('disabled');
assert.equal(disabling.releases,1);disabling.prepared.onPrepared(disabling);assert.equal(disabling.starts,0);
queue=[];overlay.start(true);overlay.stop('disabled');const queuedCount=players.length;
for(const task of queue.splice(0))task();queue=null;assert.equal(players.length,queuedCount);
assert.equal(timers.size,0);
let session=42;
classes['dev.univ.nyanplay.car.CarServiceBroker']={musicSession(){return session;}};
overlay.start(true);const shared=players.at(-1);assert.equal(shared.session,42);
shared.error.onError(shared,1,0);assert.equal(shared.releases,1);
assert.equal(players.at(-1).session,undefined);
session=99;overlay.start(false);assert.equal(players.at(-2).releases,1);
const ordinary=players.at(-1);assert.equal(ordinary.session,undefined);
ordinary.prepared.onPrepared(ordinary);assert.equal(ordinary.starts,1);
overlay.stop();assert.equal(timers.size,0);
console.log('OK overlay media attributes, no focus/source changes, enter/exit replacement, stale callbacks, cancellation, calls, TTS, route, error and timeout');
