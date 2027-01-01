const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const pkg='com.iflytek.cutefly.speechclient.hmi', wake='Разбудите меня и скажите';
const guide=wake+'：“Команда”';
let fg='dev.fio.livi', visible=guide, edit='', state, originals=0;
const queue=[];
const view={getText:()=>visible,setText:{overload:()=>({call:(v,s)=>{visible=s;}})}};
const message={call:()=>{originals++;return 7;}}, receive={call:()=>{}};
let later;
const show={call:()=>{}}, pgs={isPGSWindow:{value:false}};
const classes={
    'com.iflytek.autofly.voicecoreservice.cd569windowview.PGSManager':{getInstance:()=>pgs},
    'android.app.ActivityThread':{currentApplication:()=>({getPackageName:()=>pkg,getString:id=>{
        assert.equal(id,0x7f0d01cb);return wake;
    }})},
    [pkg+'.AutoFlyApp']:{pgsWindow:{value:{PGS_TEXT_View:{value:view},PGS_EDIT_TEXT:{value:{getText:()=>edit}}}}},
    [pkg+'.cd569windowview.PGSWindow']:{onMessage:{overload:()=>message},showView:{overload:()=>show}},
    'com.iflytek.auto.speechclient.sdk.SDKLoader':{isCanCarPlay:{value:false}},
    'com.iflytek.auto.speechclient.sdk.SDKLoader$HandCarPlayMessageReceiver':{onReceive:{overload:()=>receive}},
    'android.os.SystemProperties':{get:()=>fg}
};
vm.runInNewContext(fs.readFileSync(__dirname+'/hint.js','utf8'),{
    Java:{perform:f=>f(),use:k=>classes[k],scheduleOnMainThread:f=>queue.push(f)},
    setTimeout:f=>later=f,clearTimeout:()=>{later=null;},Process:{id:123},File:class {write(json){state=JSON.parse(json);}close(){}}
});
assert.equal(state.pid,123);
assert.equal(state.ready,true);
queue.shift()();assert.equal(visible,'');
function send(sub,text,main='PGS'){return message.implementation(main,sub,false,text);}
assert.equal(send('guid',guide),0);
visible='Открой окно';queue.shift()();assert.equal(visible,'Открой окно');
assert.equal(send('pgs',guide),7);
assert.equal(send('guid',''),7);
assert.equal(send('guid','Другой совет'),7);
assert.equal(send('pgs','22','PGS_COLOR'),7);
fg='other';assert.equal(send('guid',guide),7);
fg='';classes['com.iflytek.auto.speechclient.sdk.SDKLoader'].isCanCarPlay.value=true;
assert.equal(send('guid',guide),7);
assert.equal(originals,6);
const foreground=()=>receive.implementation(null,{getStringExtra:()=> 'foreground'});
visible=guide;fg='dev.univ.nyanplay';edit='текст';foreground();queue.shift()();assert.equal(visible,guide);
edit='';foreground();fg='other';queue.shift()();assert.equal(visible,guide);
fg='dev.fio.livi';foreground();queue.shift()();assert.equal(visible,'');
fg='';visible=guide;foreground();queue.shift()();assert.equal(visible,guide);
fg='dev.fio.livi';later();queue.shift()();assert.equal(visible,'');
visible=guide;show.implementation();queue.shift()();assert.equal(visible,'');
visible=wake;pgs.isPGSWindow.value=true;assert.equal(send('pgs',wake),7);
foreground();queue.shift()();assert.equal(visible,wake);
pgs.isPGSWindow.value=false;assert.equal(send('guid',guide),0);
queue.shift()();assert.equal(visible,wake);
console.log('OK stock wake guide, delayed UI, foreground, other apps, transcription');
