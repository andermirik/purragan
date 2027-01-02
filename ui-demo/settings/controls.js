const $=s=>document.querySelector(s),HU=$('.hu'),nav=NAVDATA;
const icons={down:'M5 9l7 7 7-7',plus:'M4 12h16M12 4v16',minus:'M4 12h16',undo:'M9 5l-6 6 6 6M4 11h10c5 0 7 3 7 8',mic:'M9 5a3 3 0 0 1 6 0v7a3 3 0 0 1-6 0zM5 10v2a7 7 0 0 0 14 0v-2M12 19v3M9 22h6',sound:'M3 9h4l5-4v14l-5-4H3zM16 9q3 3 0 6M19 6q6 6 0 12',bell:'M4 17q2-2 2-5v-2a6 6 0 1 1 12 0v2q0 3 2 5zM10 20q2 3 4 0M12 2v2',music:'M9 17V6L21 3V15M9 9l12-3M9 17a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0M21 15a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0',wave:'M2 10v4m4-8v12m4-16v20m4-15v10m4-13v16m4-11v6',ok:'M4 12l5 5L20 6',back:'M20 12H4M12 4l-8 8 8 8'}
const icon=(id,w=30)=>`<svg width="${w}" height="${w}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.85" stroke-linecap="round" stroke-linejoin="round"><path d="${icons[id]}"/></svg>`;
const click=(s,fn,c='',disabled=false)=>`<button class="${c}" onclick="${fn}" ${disabled?'disabled':''}>${s}</button>`
const radio=(list,sel,fn,c='chooser')=>`<div class="${c}">${list.map((s,i)=>click(s,fn+'('+i+')',sel===i?'on':'')).join('')}</div>`;
let page=0,st;
// PlaySettings, HfpGainService, MicGainMemory and VoiceService.
const dspMax=20
const defaultsHU={
 hotspot:1,connectAuto:true,displayDock:1,displayRate:1,apsta:false,zone:0,
 route:0,sony:0,music:false,boot:true,tone:true,race:0,hidePlot:false,
 gainAuto:true,dsp:dspMax,processing:0,
 enabled:false,pause:false,total:100,duck:75,speak:true,signal:true,keep:true,holdMode:0,return:true,
 // Separate steps are in the Android development version, after 1.15.48.
 abs:false,voice:10,ping:10,
 raceScreen:true,raceSound:true,launch:false,isg:0
}
// Example readings from the car and transient controls, not app preferences.
function initialSettings(){
 return {...defaultsHU,applied:defaultsHU.hotspot,carName:'Purragan',join:false,phoneNet:0,
  x:50,y:50,seat:1,slots:[true,true,false],current:1,record:false,
  micBus:0,channel:0,levels:[4,4,0,0],client:false}
}
function flip(key){
 if(key==='enabled'&&!st.enabled&&st.pack!==undefined&&st.pack!==0){parent.jump(3,1);return}
 if(key==='attenuate'){
   if(st.duck&&!st.pause){st.lastDuck=st.duck;st.duck=0}
   else{st.pause=false;st.duck=st.duck||st.lastDuck||defaultsHU.duck}
 }else{
   st[key]=!st[key]
   if(key==='pause'&&st.pause&&st.duck){st.lastDuck=st.duck;st.duck=0}
 }
 draw()
}
function toggle(label,key,master=false){
 const active=key==='attenuate'?!!st.duck&&!st.pause:st[key]
 return click(`<span>${label}</span><span class="switch ${active?'yes':''}"></span>`,`flip('${key}')`,master?'setting master':'setting').replace('<button','<button role="switch" aria-checked="'+active+'"')
}
const cfg={voice:['mic','Голос',3,20],ping:['bell','Сигнал',3,20],duck:['music','Приглушение',0,100],total:['sound','Голос и сигнал',0,100]};

const glyph={
 voice:'<rect x="17" y="6" width="14" height="25" rx="7" fill="currentColor"/><path d="M11 23v1a13 13 0 0 0 26 0v-1M24 37v6m-6 0h12" stroke="currentColor" stroke-width="3.1" stroke-linecap="round"/>',
 ping:'<path d="M24 5a3 3 0 0 0-3 3v1c-6 1-10 6-10 13v3c0 3-1 5-4 8-1 2 0 4 2 4h30c2 0 3-2 2-4-3-3-4-5-4-8v-3c0-7-4-12-10-13V8a3 3 0 0 0-3-3M19 39a5 5 0 0 0 10 0" fill="currentColor"/>',
 duck:'<path fill="currentColor" d="M5 19q0-2 2-2h6l9-8q3-2 3 1v28q0 3-3 1l-9-8H7q-2 0-2-2Z"/><path d="M36 15v18m-6-6 6 6 6-6" stroke="currentColor" stroke-width="3.4" stroke-linecap="round" stroke-linejoin="round"/>',
 total:'<path fill="currentColor" d="M4 19q0-2 2-2h6l9-8q3-2 3 1v28q0 3-3 1l-9-8H6q-2 0-2-2Z"/><path d="M30 16q8 8 0 16m6-22q14 14 0 28" stroke="currentColor" stroke-width="3.3" stroke-linecap="round"/>'
}
function meter(key,name,input,level,lock){
 const mark=`<svg class="mark" aria-hidden="true" viewBox="0 0 48 48" fill="none">${glyph[key]}</svg>`
 const viz='<div class="fill"></div><div class="cap"></div>'
 const label=`<div class="name">${mark}${name}</div>`
 return `<div class="channel ${lock?'muted':''}" style="--level:${level}" id="${key}">${label}<div class="vert"><div class="tube" aria-hidden="true">${viz}</div>${input}</div></div>`
}


function volume(key,v){
 const [,,min,max]=cfg[key]
 if(key==='duck'&&st.duck)st.lastDuck=st.duck
 st[key]=Math.max(min,Math.min(max,v))
 const el=$('#'+key)
 el.style.setProperty('--level',(st[key]-min)/(max-min))
 if(key==='duck'){
   const sw=$('.duck-toggle button')
   sw.setAttribute('aria-checked',!!st.duck)
   sw.querySelector('.switch').classList.toggle('yes',!!st.duck)
 }
 send()
}
function volumeRow(key){
 const [,name,min,max]=cfg[key],n=st[key],lock=key==='duck'&&(st.pause||!st.duck)
 const input=`<input type="range" aria-orientation="vertical" onchange="if(this.value==='0'&&this.closest('.channel#duck'))draw()" aria-label="${name}" min="${min}" max="${max}" value="${n}" ${lock?'disabled':''} oninput="volume('${key}',+this.value)">`
 return meter(key,name,input,(n-min)/(max-min),lock)
}
Object.assign(icons,{bt:'M6 6l12 12-6 4V2l6 4L6 18',hybrid:'M4 5l10 10-5 5V2l5 5L4 17M17 7q4 5 0 10M20 4q6 8 0 16',wifi:'M2 8q10-9 20 0M5 12q7-6 14 0M8 16q4-3 8 0M12 20v-.3',next:'M9 5l7 7-7 7',power:'M12 2v10M6 5a9 9 0 1 0 12 0',gear:'M3 5h4m4 0h10M3 12h10m4 0h4M3 19h2m4 0h12M7 3v4h4V3zM13 10v4h4v-4zM5 17v4h4v-4z',check:'M1 12h5l3-7 5 14 3-7h6',refresh:'M20 10a8 8 0 1 0 0 5M20 4v6h-6',phone:'M7 2h10q2 0 2 2v16q0 2-2 2H7q-2 0-2-2V4q0-2 2-2M10 19h4',save:'M12 3v13M7 11l5 5 5-5M4 17v4h16v-4',talk:'M2 5q0-2 2-2h16q2 0 2 2v11q0 2-2 2H9l-5 4v-4q-2 0-2-2zM7 10v1m5-4v7m5-5v3',seat:'M6 2h6l1 5H7zM7 10h6l2 5h5q2 0 2 4H10zM10 22h10'});
const routes=['Bluetooth','Гибрид','CarPlay по Wi-Fi'],modes=['Авто','Стерео','Окружающий','Резонанс'],race=['Без смены',...RACEDATA,'Свой'];
const routeDetail=()=>['Музыка и голос идут по Bluetooth.','Музыка идёт по Bluetooth. Микрофон CarPlay доступен, если его выберет iPhone.','Музыка идёт по Wi-Fi. Доступны три штатные полосы.'][st.route];
const toneDetail=()=>st.route==2?'Настройка сохранена для Bluetooth.':st.tone?'На тихой музыке добавляет бас и верх. С уровня 14 коррекция отключается.':'Дополнительная коррекция выключена.';
const sonyDetail=()=>st.sony?'Один режим Sony для 3 и 10 полос.':st.route==2?'Режим задаёт ГУ.':'Стерео по профилю «На каждый день».';
const raceHint='Для 10 полос по Bluetooth. После выхода вернётся основной профиль. Ручной режим Sony сохранится.';
function setParam(key,n){if(key==='holdMode'&&st[key]!==n)parent.holdModeChanged();st[key]=n;draw()}
function setAbs(n){st.abs=!!n;draw()}
function pickSeat(n){st.x=st.y=n===0?25:50;st.seat=n;draw()}
const sect=(name,ic)=>`<h2 class="inlineTitle">${ic?icon(ic,30):''}${name}</h2>`;
const descLine=t=>`<p class="detail">${t}</p>`;
const link=(title,trailing,fn)=>click(`<span>${title}</span><span class="righttext">${trailing}${icon('next',23)}</span>`,fn,'linkrow');
const switcher=(names,key,c='chooser')=>`<div class="${c}">${names.map((s,i)=>click(s,`setParam('${key}',${i})`,st[key]===i?'on':'')).join('')}</div>`;
function source(large=false){
 return large?switcher(routes.map((s,i)=>icon(['bt','hybrid','wifi'][i],34)+s+(st.route==i?icon('ok',24):'')),'route','bigsrc'):switcher(routes,'route')
}
const line='<div class="rule2"></div>',start=()=>toggle('Запускать музыку iPhone','music')+toggle('Открывать CarPlay','boot');
const sony=()=>switcher(modes,'sony')+descLine(sonyDetail())
const check=()=>link('Диагностика звука','Проверить','popup(1)');
function popup(n){
 const data=[['Профиль Super Race',raceHint],['Диагностика звука','В машине здесь можно проверить текущий поток, режим Sony и последнее подключение. В макете нет доступа к ГУ.'],['Кнопки громкости на руле','В разделе специальных возможностей Android выберите «Purragan · Громкость на руле». Если громкость меняется сразу на два деления, отключите службу.'],['Голосовой пакет','В машине откроется раздел «Обновления». В макете загрузка отключена.'],null,['Управление и проверка',''],['Источник звука','']];
 let body=n==0?switcher(race,'race','selection'):n==5?link('Кнопки громкости на руле','Службы Android','popup(2)')+check():n==6?source(true)+descLine(routeDetail()):'';
 $('.infopop')?.remove();$('main').insertAdjacentHTML('beforeend',`<div class="infopop" data-kind="${n}"><article><h2>${data[n][0]}</h2>${data[n][1]?'<p>'+data[n][1]+'</p>':''}${body}<div class="end" style="justify-content:flex-end;margin-top:24px">${click('Закрыть',"draw()",'action')}</div></article></div>`)
}
function mapPad(){
 let x=25+st.x*3.1,y=25+st.y*3.1;
 let seats=[[103,104],[257,104],[103,260],[257,260]].map(([a,b],i)=>`<g transform="translate(${a},${b})" fill="${st.seat===0&&i===0?'#945e38':'#4a4b51'}" stroke="${st.seat===0&&i===0?'#ffbf92':'#74757d'}" stroke-width="1.8"><rect x="-45" y="-38" width="90" height="73" rx="20"/><rect x="-29" y="-35" width="58" height="64" rx="14" fill="#12131533" stroke="none"/><rect x="-44" y="23" width="88" height="18" rx="8"/><rect x="-22" y="29" width="44" height="17" rx="7"/></g>`).join('');
 return `<div class="pad" aria-label="Баланс салона" onpointerdown="shift(event)"><svg viewBox="0 0 360 360"><defs><radialGradient id="glow"><stop stop-color="#ff974e" stop-opacity=".33"/><stop offset="1" stop-color="#ff974e" stop-opacity="0"/></radialGradient></defs>
 <path d="M37 39Q180 -11 323 39Q359 160 325 312Q315 347 258 348H102Q45 347 35 312Q1 160 37 39Z" fill="#15161a" stroke="#797980" stroke-width="2.5"/>
 <path d="M80 43Q180 17 280 43" stroke="#494b52" stroke-width="3" fill="none"/>
 <g stroke="#c1c2c7" stroke-width="3" fill="#202126"><rect x="82" y="32" width="42" height="26" rx="12"/><path d="M83 43H123M103 43V58"/></g>${seats}
 <g id="dot" transform="translate(${x},${y})"><circle r="82" fill="url(#glow)"/><path d="M-360 0H360M0 -360V360" stroke="#ffac69" stroke-width="2" opacity=".8"/><circle r="25" fill="#f697462b" stroke="#ffac69" stroke-width="2"/><circle r="14" fill="#ffb274"/><circle r="5" fill="#392516"/></g></svg></div>`
}
function shift(e){
 let box=e.currentTarget,rect=box.getBoundingClientRect();box.setPointerCapture(e.pointerId)
 box.onpointermove=ev=>{let pos=(n,a)=>Math.max(25,Math.min(335,360*(n-a)/rect.width));let x=pos(ev.clientX,rect.left),y=pos(ev.clientY,rect.top);$('#dot').setAttribute('transform','translate('+x+','+y+')');};
 box.onpointermove(e);
 box.onpointerup=ev=>{let [x,y]=$('#dot').getAttribute('transform').slice(10,-1).split(',').map(Number);st.x=(x-25)/3.1;st.y=(y-25)/3.1;st.seat=null;draw()};box.onpointercancel=draw
}
// «По центру» selects the OEM all-cabin preset. Dragging uses manual balance.
const seatOpts=()=>radio(['Водитель','По центру'],st.seat,'pickSeat');
const balance=()=>`<div class="balance">${mapPad()}<div class="opts">${sect('Баланс салона')}${seatOpts()}</div></div>`;
function soundA(){return `<section class="col sound-a">${sect('Звук с iPhone','phone')}${source()}${descLine(routeDetail())}${line}${sect('При запуске','power')}${start()}<div class="race-block">${sect("Super Race","flag")}${raceControl()}</div></section>
<section class="col">${sect('Режим Sony','sound')}${sony()}${toggle('Тонкомпенсация для 10 полос','tone')}<div style="height:25px"></div>${balance()}</section>`}
const holdLabels=['Выкл.','Открыть GPT','Голос ChatGPT','Звонок Dot'];
const holdHints=['Короткое нажатие запускает Purragan.',
 'Открытие ChatGPT, как раньше. Удерживайте микрофон 0,7 с; для разговора нужен автостарт на iPhone.',
 'Удерживайте 0,7 с. Назовите команду iPhone «Speak to ChatGPT Voice».',
 'Удерживайте 0,7 с. Назовите команду iPhone «Call Dot» и выберите нужного Dot.'];
function holdPicker(){
 return `<h2 class="inlineTitle">Удержание микрофона</h2><div class="chooser hold-picker" role="group" aria-label="Удержание микрофона">${holdLabels.map((s,i)=>click(s,`setParam('holdMode',${i})`,st.holdMode===i?'on':'').replace('<button','<button aria-pressed="'+(st.holdMode===i)+'"')).join('')}</div>${descLine(holdHints[st.holdMode])}${st.holdMode?toggle('Возвращать карту и музыку','return'):''}`
}
function voiceA(){
 const channels=st.abs?['voice','ping','duck']:['total','duck']
 const levelHint=st.abs?'На время ответа ГУ переключает громкость для голоса и сигнала, затем возвращает прежний уровень.':'Громкость голоса и сигнала зависит от уровня речи на ГУ.'
 return `<section class="col vol">
  ${radio(['Общий уровень','Отдельные уровни ГУ'],+st.abs,'setAbs')}
  <div class="meters fader">${channels.map(volumeRow).join('')}</div>
 </section>
 <section class="col audio-a" aria-label="Настройки помощника" tabindex="0">
  ${toggle('Включить помощника','enabled',true)}
  ${descLine('Нажмите микрофон на руле для запуска. Нажмите ещё раз для отмены.')}
  <div class="group" data-topic="3">
   ${sect('Музыка и ответы')}
   <div class="duck-toggle">${toggle('Приглушать музыку','attenuate')}</div>
   ${toggle('Ставить музыку на паузу','pause')}
   <div data-topic="5">${toggle('Озвучивать уточнения','speak')}${toggle('Сигнал при выполнении','signal')}</div>
   <div data-topic="4">${descLine(levelHint)}</div>
  </div>
  <div class="group" data-topic="1">
   ${sect('Запуск и память')}
   ${toggle('Держать модели в памяти','keep')}
   <div data-topic="2">
    ${holdPicker()}
   </div>
  </div>
 </section>`
}
function settings(){
 if(page===1)return `<div class="set voice-settings">${voiceA()}</div>`
 return `<header><h1>Звук и запуск</h1></header><div class="set">${soundA()}</div>`
}
