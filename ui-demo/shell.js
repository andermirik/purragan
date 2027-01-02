const $=s=>document.querySelector(s),all=s=>[...document.querySelectorAll(s)]
var railFor=[1,3,7,6,0,2,4,5]
const paths=[['Эквалайзер','Обработка','Баланс','iPhone','Запуск','Super Race'],['Кнопка на руле','Память','Удержание микрофона','Музыка','Громкость','Ответы'],['Диагностика звука','Кнопки громкости','Время','Микрофон','Сеть','ADB'],['Приложение','Голосовой пакет','История версий'],
 ['Источник Wi-Fi','Параметры сети','Панель приложений','Частота кадров'],['Усиление','Уровень DSP','Обработка','Проверка'],['Кресло','Super Race','Super Purr','Старт-стоп','Имя машины'],['Подключение','Помощь','Во время CarPlay']]
const go=(p,t)=>'jump('+p+','+t+')'
const svg=d=>`<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${d}"/></svg>`
$('#directory').innerHTML=svg("M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z")+'Все разделы ГУ'
$('.map').innerHTML=paths.map((items,i)=>`<div class="branch path" data-page="${i}"><button class="root" onclick="jump(${i},${i===2?2:0})">${nav[railFor[i]][1]}${nav[railFor[i]][0]}</button><div class="line">${items.map((s,t)=>`<button onclick="${go(i,t)}">${s}</button>`).join('')}</div></div>`).join('')
$('.map').append(...nav.map((_,j)=>all('.branch')[railFor.indexOf(j)]))
const other=['Wi-Fi, панель приложений и частота кадров','Эквалайзер, баланс, iPhone и запуск','Автоусиление, профиль голоса и проверка','Кнопка, память, голосовые вызовы и отклик','Кресло, режимы движения, старт-стоп и имя машины','Точка доступа и проверка Wi-Fi','Приложение, голосовой пакет и история','Звук, кнопки громкости, CarPlay, микрофон, Wi-Fi и ADB']
function directory(i=-1){
 $('#all').innerHTML=nav.map(([title,img],j)=>{
 const tag=railFor.includes(j)?'button':'div'
 return `<${tag} class="entry ${j===i?'mark':''}" ${tag==='button'?'onclick="this.closest(\'dialog\').close();jump('+railFor.indexOf(j)+','+(railFor.indexOf(j)===2?2:0)+')"':''}>${img}${title}<span>${other[j]}</span></${tag}>`
 }).join('')
 $('dialog').showModal()
}

let timer
var notesOpen=false
function viewNotes(open){notesOpen=open;render()}
function changeFrom(id){state.from=id;state.verified=false;render()}
function scenario(n){
 notesOpen=false
 clearInterval(timer)
 Object.assign(state,{scenario:n,from:n===4?'1.15.44':'1.15.46',pack:n===1?1:n===2?2:0,offline:n===3,verified:false,upgrade:n===1||n===2||n===4,checked:false,busy:'',progress:0})
 if(state.pack!==0)state.enabled=false
 render()
}
function runUpdate(op){
 notesOpen=false
 clearInterval(timer)
 const s=state
 if(op==='stop'){
   if(s.busy==='pack'&&s.progress>=60)s.pack=1
   s.busy='';render();return
 }
 if(op==='remove'){s.pack=2;render();return}
 if(op==='install'){s.upgrade=false;s.verified=false;s.scenario=s.pack===0?0:s.scenario;render();return}
 s.progress=0;s.busy=op;render()
 timer=setInterval(()=>{
   s.progress+=op==='check'?25:4
   if(s.progress>=100){
     clearInterval(timer)
     if(op==='pack')s.pack=0
     if(op==='apk')s.verified=true
     if(op==='check')s.checked=true
     s.busy=''
   }
   if(p===3){
     if(!s.busy)render()
     else view.contentWindow.progressTick(s.progress)

   }
 },160)
}

const view=$('.frame iframe')
let state,defaults,p=6,t=0,editor=false
function ready(values){
 defaults=structuredClone(values)
 state=values
 scenario(4)
}
function restore(){
 clearInterval(timer)
 editor=notesOpen=false
 if(state?.holdMode!==defaults.holdMode)holdModeChanged()
 state=structuredClone(defaults)
 scenario(4)
}
function sync(values){state=values}
function voiceFeedback(){return {signal:state?.signal??true,speak:state?.speak??true}}
function jump(page,section,open=true){
 p=page;t=section
 editor=open&&page===0&&section===5
 notesOpen=false
 render()
 window.scrollTo(0,0)
}
function tracked(section){t=section;update()}
function keys(e){
 if(e.key==='Escape'&&!$('#assistant').hidden)$('#assistant').contentWindow.cancelVoice?.()
 if(e.key==='Escape'&&notesOpen)viewNotes(false)
 if(e.key==='Escape'&&editor)jump(0,5,false)
}
window.addEventListener('keydown',keys)
function render(){
 update()
 view.contentWindow.show(p,t,state,editor)
}
function update(){
 for(const row of all('.branch')){
  const current=+row.dataset.page===p
  row.classList.toggle('active',current)
  row.querySelectorAll('.line button').forEach((el,i)=>el.classList.toggle('active',current&&t===i))
 }
 $('#installed').hidden=p!==3||!state.upgrade
 $('#installed select').value=state.from||'1.15.46'
 $('#installed select').disabled=!!state.busy
 $('#scenario').hidden=p!==3
 $('#scenario').selectedIndex=state.scenario||0
 const tips=[
  editor?'Выберите «Свой» и потяните точки кривой.':t?'Прокрутите вверх, чтобы вернуться к эквалайзеру.':'Под эквалайзером находятся настройки звука и запуска.',
  'Громкость слева. Для настроек запуска прокрутите правую колонку.',
  'Системные действия показаны без доступа к ГУ.',
  'Загрузка и установка имитируются.',
  'Имя сети меняется в разделе «Автомобиль».',
  'Проверка показывает пример сигнала без доступа к микрофону.',
  'Левая колонка прокручивается независимо от правой.',
  'Подключение к iPhone и проверка сети имитируются.'
 ]
 $('#hint').textContent=tips[p]
 const next=$('#shortcut')
 next.hidden=p===3
 next.textContent=!p?(editor?'Вернуться к звуку':t?'К эквалайзеру':'К настройкам звука'):p===1?'Открыть помощника':p===4?'Имя машины':'Все разделы ГУ'
 next.onclick=()=>!p?jump(0,editor?5:t?0:1,false):p===1?openTab('assistant'):p===4?jump(6,4):directory()
}

$('#reset').innerHTML=svg("M4 10a8 8 0 1 1 1 7M4 4v6h6")
const tabs=all('[data-tab]')
var live=location.origin==='http://127.0.0.1:8778'||location.origin==='http://localhost:8778'
const iconDefaults={window:3,rear_glass:5,defog:3,spoiler:11,camera:4}
// The previous stand stored trials under island.* in this same origin.
var iconPrefix='purragan.demo.icon.'
const choices=new Map()
function readIcon(key){
 if(choices.has(key))return choices.get(key)
 try{
  const n=Number(localStorage.getItem(iconPrefix+key))
  if(Number.isInteger(n)&&n>=1&&n<=16)return n
 }catch{}
 return iconDefaults[key]||1
}
function saveIcon(key,n){
 choices.set(key,n)
 try{localStorage.setItem(iconPrefix+key,n);return true}catch{return false}
}
function restoreIcons(keys){
 for(const key of keys){
  choices.set(key,iconDefaults[key]||1)
  try{localStorage.removeItem(iconPrefix+key)}catch{}
 }
}
const overlay=$('#overlay').attachShadow({mode:'open'})
function mountHud(node,css){
 const sheet=document.createElement('style')
 sheet.textContent=css
 overlay.replaceChildren(sheet,node)
 return overlay
}
const talk=$('#talk')
talk.innerHTML=svg('M8 6a4 4 0 0 1 8 0v6a4 4 0 0 1-8 0zM5 11v1a7 7 0 0 0 14 0v-1M12 19v3M9 22h6')
let pendingTalk,holdTimer,held,holdGeneration=0
function holdModeChanged(){holdGeneration++}
const handoffPreview=$('#handoffPreview')
let handoffAnimation,handoffDismiss
function hideHandoff(){
 clearTimeout(handoffDismiss)
 handoffAnimation?.cancel()
 handoffAnimation=null
 handoffPreview.hidden=true
}
function showHandoff(){
 hideHandoff()
 handoffPreview.hidden=false
 if(!matchMedia('(prefers-reduced-motion: reduce)').matches){
  const small='translateX(-50%) scale(.91)',full='translateX(-50%) scale(1)'
  handoffAnimation=handoffPreview.animate([
   {opacity:0,transform:small,offset:0,easing:'cubic-bezier(.22,1,.36,1)'},
   {opacity:1,transform:full,offset:280/1330},
   {opacity:1,transform:full,offset:1080/1330,easing:'cubic-bezier(.4,0,.7,1)'},
   {opacity:0,transform:small,offset:1}
  ],{duration:1330,fill:'both'})
 }
 handoffDismiss=setTimeout(hideHandoff,1330)
}
function voiceReady(){
 const intent=pendingTalk
 pendingTalk=null
 if(intent&&!$('#assistant').hidden)$('#assistant').contentWindow.toggleTalk(intent)
}
function steer(intent){
 openTab('assistant')
 pendingTalk=intent
 if($('#assistant').contentWindow.toggleTalk)voiceReady()
}
talk.onpointerdown=e=>{
 if(!e.isPrimary||e.button!==0)return
 held=false
 talk.setPointerCapture(e.pointerId)
 const mode=state?.holdMode,selection=holdGeneration
 if(mode && !overlay.querySelector('#pending:not([hidden])')){
  holdTimer=setTimeout(()=>{
   held=true
   if(state?.holdMode!==mode || holdGeneration!==selection)return
   showHandoff()
  },700)
 }
}
function releaseTalk(){
 clearTimeout(holdTimer)
 talk.classList.remove('holding')
}
talk.onpointerup=talk.onpointercancel=talk.onlostpointercapture=releaseTalk
talk.oncontextmenu=e=>e.preventDefault()
talk.onclick=e=>{
 if(!held||!e.detail){hideHandoff();steer('press')}
 held=false
}
window.addEventListener('keydown',e=>{
 if(e.key==='Escape'&&!$('#assistant').hidden)$('#assistant').contentWindow.cancelVoice?.()
})
let offlineMode=!live
function assistantMode(offline){
 offlineMode=offline
 if(!$('#assistant').hidden)$('#mode').textContent=offline?'Быстрые тесты':'Локальный стенд'
}
function size(){
 document.documentElement.style.setProperty('--top',$('header').offsetHeight+'px')
 if(!$('#settings').hidden){
  const w=$('.frame').clientWidth
  $('#settings').style.setProperty('--frame-h',w*720/1920+'px')
  view.style.transform='scale('+w/1920+')'
  $('#overlay').style.transform='scale('+w/1280+')'
 }
}
function openTab(id){
 const leavingIcons=!$('#icons').hidden
 if(!tabs.some(b=>b.dataset.tab===id))id='settings'
 if(id!=='assistant'){pendingTalk=null;releaseTalk()}
 hideHandoff()
 if(id!=='assistant'&&!$('#assistant').hidden)$('#assistant').contentWindow.leaveDemo?.()
 for(const b of tabs){
  const active=b.dataset.tab===id, pane=document.getElementById(b.dataset.tab)
  b.setAttribute('aria-pressed',active)
  b.classList.toggle('active',active)
  pane.hidden=!active&&!(b.dataset.tab==='settings'&&id==='assistant')
  if(active&&id!=='settings'&&!pane.srcdoc)pane.srcdoc=documents[id]
 }
 $('#settingsTools').hidden=id!=='settings'
 talk.hidden=id==='icons'
 $('#reset').hidden=id!=='settings'
 if(leavingIcons)$('#assistant').contentWindow.refreshArt?.()
 $('#mode').hidden=id==='settings'
 $('#mode').textContent=id==='assistant'?(offlineMode?'Быстрые тесты':'Локальный стенд'):'Иконки острова'
 window.scrollTo(0,0)
 size()
}
tabs.forEach(b=>b.onclick=()=>openTab(b.dataset.tab))
new ResizeObserver(size).observe($('header'))
new ResizeObserver(size).observe($('.frame'))
view.srcdoc=documents.settings
function openLocation(){
 const id=location.hash.slice(1)
 const target=new Map([['carplay',4],['microphone',5],['voice-settings',1]]).get(id)
 openTab(target===undefined?id:'settings')
 if(target!==undefined){
  if(state)jump(target,0)
  else p=target
 }
}
window.addEventListener('hashchange',openLocation)
openLocation()
