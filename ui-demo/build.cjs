const fs=require('node:fs'),assert=require('node:assert/strict');
process.chdir(__dirname);
const src='../nyanplay/',res=src+'res/';
const read=f=>fs.readFileSync(f,'utf8');
const java=n=>read(src+n+'.java'),app=java('PlaySettings');
const androidTabs=[...app.matchAll(/new Tab\([^,]+,"([^"]+)","([^"]+)","([^"]+)"/g)].map(m=>m.slice(1));
const nav=androidTabs;
assert.equal(nav.filter(([name])=>name==='CarPlay').length,1)
const fromxml=(s,k)=>(s.match(new RegExp('android:'+k+'="([^"]*)"'))||[])[1];
const icon=n=>{
 const xml=read(res+'drawable/'+n+'.xml'), attr=k=>fromxml(xml,k);
 let content='';
 for(const m of xml.matchAll(/<path\s+([^>]+)\/>/g)){
  let val=k=>fromxml(m[1],k);
  let fill=val('fillColor')||'none';if(fill.length===9)fill='#'+fill.slice(3)+fill.slice(1,3);
  const c=val('strokeColor')?(n.startsWith('nav')?'currentColor':val('strokeColor')):'none';
  if(n.startsWith('nav') && fill!=='none')fill='currentColor';
  content+='<path d="'+val('pathData')+'" fill="'+fill+'" stroke="'+c+'" stroke-linecap="round" stroke-linejoin="round" stroke-width="'+(val('strokeWidth')||0)+'"/>';
 }
 return '<svg '+(n==='nav_car'?'class="uni-v" aria-hidden="true" ':'')+'viewBox="0 0 '+attr('viewportWidth')+' '+attr('viewportHeight')+'">'+content+'</svg>';
};
const profiles=Array.from(java('ProEq').matchAll(/[A-Z]+\("([^"]+)",Mode\.\w+,([0-9,-]+)\)/g),m=>[m[1],m[2].split(',').map(x=>Number(x)/2)]);
assert.equal(profiles.length,5)
const rails=nav.map(([s,_,n])=>[s,icon(n).replace('<svg ','<svg width="29" height="29" ')])
const bands=Array.from(java('ProEq').matchAll(/[A-Z]+\("([^"]+)","([^"]+Гц)"/g),m=>m.slice(1,3))
assert.equal(bands.length,10)
const history=Array.from(fs.readFileSync(res+'values/updates.xml','utf8').matchAll(/<string name="changes_([0-9_]+)">([^<]+)<\/string>/g),m=>[m[1].replaceAll('_','.'),m[2].replaceAll('\\n','\n')]).reverse()

// The update walkthrough compares 1.15.44–46 against the island release.
const start=history.findIndex(([id])=>id==='1.15.47')
assert(start>=0)
const releases=history.slice(start)
const b64=file=>fs.readFileSync(file,'base64')
const logo=name=>b64(res+'drawable-nodpi/purr_'+name+'.png')
const quote=value=>JSON.stringify(value).replaceAll('<','\\u003c')
const assets={
 EQTOP:'top',EQBODY:'spectrum',EQBUTTON:'BUTTON-205-56',COMPACTBG:'PANEL-1551-593',
 COMPACTON:'curve-1920x720-spectrum-transparent',COMPACTOFF:'curve-1920x720-off-transparent'
}
function settings(){
 let css=read('settings/settings.css')
 for(const [key,file] of Object.entries(assets))css=css.replaceAll(key,b64('assets/'+file+'.png'))
 let js=['controls','updates','race','pages','view'].map(file=>read('settings/'+file+'.js')).join('\n')
 const images=['wifi','mic','car','race','diagnostics']
 const data={NAVDATA:rails,PRESETBANDS:bands,PRESETCURVES:profiles.map(x=>x[1]),RACEDATA:profiles.map(x=>x[0]),
  VERSIONS:releases,ARTDATA:Object.fromEntries(images.map(k=>[k,'data:image/png;base64,'+logo(k)]))}
 for(const [key,value] of Object.entries(data))js=js.replace(key,()=>quote(value))
 js=js.replace('LOGOAPP',logo('car')).replace('LOGOMIC',logo('mic')).replace('LOGOUP',logo('updates'))
 js=js.replace('EQINPUT',icon('eq_input')).replace('EQFORECAST',icon('eq_forecast'))
 new Function(js)
 return `<!doctype html><html lang="ru"><meta charset="utf-8"><style>${css}</style><body><div class="hu"></div><script>${js}</script></body></html>`
}

// Local modules in an import map keep the gallery and simulator usable from file://.
function voice(name){
 const source=file=>read('voice/'+file)
 const moduleText=file=>source(file).replaceAll("from './","from 'demo/")
 const modules=name==='index'?['sim','cabin','island','audio']:['sim','cabin','island']
 const imports=Object.fromEntries(modules.map(id=>['demo/'+id+'.js',
  'data:text/javascript;base64,'+Buffer.from(moduleText(id+'.js')).toString('base64')]))
 const icons=source('icons.svg').replace('<svg ','<svg style="position:absolute;width:0;height:0" ')
 return source(name+'.html')
  .replace('<body>',()=>'<body>'+icons)
  .replace('/univ.webp','data:image/webp;base64,'+b64('assets/univ.webp'))
  .replace(/<link rel="stylesheet" href="\/(.*?)">/g,(_,file)=>'<style>'+source(file)+'</style>')
  .replace(/<script type="module" src="\/(.*?)"><\/script>/,(_,file)=>{
   const main=moduleText(file).replace('OFFLINE_EXAMPLES',()=>quote(JSON.parse(source('examples.json'))))
   return '<script type="importmap">'+quote({imports})+'</script><script type="module">'+main+'</script>'
  })
}
const documents={settings:settings(),assistant:voice('index'),icons:voice('island')}
const script='const nav='+quote(rails)+',documents='+quote(documents)+';\n'+read('shell.js')
const html=read('shell.html').replace('HANDOFF_AVATAR',()=>b64(res+'drawable-nodpi/voice_handoff.png')).replace('/*shell*/',()=>read('shell.css')).replace('/*app*/',()=>script)
fs.writeFileSync('Purragan.html',html)
