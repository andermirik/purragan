const $=s=>document.querySelector(s),all=s=>[...document.querySelectorAll(s)]
var railFor=[1,3,8,7,0,2,4,5,6]
const paths=[['Эквалайзер','Обработка','Баланс','iPhone','Запуск','Super Race'],['Кнопка на руле','Память','ChatGPT','Музыка','Громкость','Ответы'],['Диагностика звука','Кнопки громкости','Время','Микрофон','Сеть','ADB'],['Приложение','Голосовой пакет','История версий'],
 ['Источник Wi-Fi','Параметры сети','Подключение'],['Усиление','Уровень DSP','Обработка','Проверка'],['Панель приложений','Частота кадров'],['Кресло','Super Race','Super Purr','Старт-стоп','Имя машины'],['Подключение','Помощь','Во время CarPlay']]
const go=(p,t)=>'jump('+p+','+t+')'
const svg=d=>`<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="${d}"/></svg>`
$('#directory').innerHTML=svg("M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z")+'Все разделы ГУ'
$('.map').innerHTML=paths.map((items,i)=>`<div class="branch path" data-page="${i}"><button class="root" onclick="jump(${i},${i===2?2:0})">${nav[railFor[i]][1]}${nav[railFor[i]][0]}</button><div class="line">${items.map((s,t)=>`<button onclick="${go(i,t)}">${s}</button>`).join('')}</div></div>`).join('')
$('.map').append(...nav.map((_,j)=>all('.branch')[railFor.indexOf(j)]))
const other=['Источник Wi-Fi, пароль и автоподключение','Эквалайзер, баланс, iPhone и запуск','Автоусиление, профиль голоса и проверка','Кнопка, память, ChatGPT и отклик','Панель приложений и частота кадров','Кресло, режимы движения, старт-стоп и имя машины','Точка доступа и проверка Wi-Fi','Приложение, голосовой пакет и история','Звук, кнопки громкости, CarPlay, микрофон, Wi-Fi и ADB']
function directory(i=-1){
 $('#all').innerHTML=nav.map(([title,img],j)=>{
 const tag=railFor.includes(j)?'button':'div'
 return `<${tag} class="entry ${j===i?'mark':''}" ${tag==='button'?'onclick="this.closest(\'dialog\').close();jump('+railFor.indexOf(j)+','+(j===8?2:0)+')"':''}>${img}${title}<span>${other[j]}</span></${tag}>`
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
 Object.assign(state,{scenario:n,from:n===4?'1.15.44':'1.15.46',pack:n===1?1:n===2?2:0,enabled:n===0||n===3||n===4,offline:n===3,verified:false,upgrade:n===1||n===2||n===4,checked:false,busy:'',progress:0})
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
let state,defaults,p=7,t=0,editor=false
function ready(values){
 defaults=structuredClone(values)
 state=values
 scenario(4)
}
function restore(){
 clearInterval(timer)
 editor=notesOpen=false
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
  'Проведите по фейдеру вверх или вниз. Уровни действуют в макете.',
  'Системные действия показаны без доступа к ГУ.',
  'Загрузка и установка имитируются.',
  'Имя сети меняется в разделе «Автомобиль».',
  'Проверка показывает пример сигнала без доступа к микрофону.',
  'Положение панели и частота кадров применяются сразу.',
  'Левая колонка прокручивается независимо от правой.',
  'Подключение к iPhone и проверка сети имитируются.'
 ]
 $('#hint').textContent=tips[p]
 const next=$('#shortcut')
 next.hidden=p===3
 next.textContent=!p?(editor?'Вернуться к звуку':t?'К эквалайзеру':'К настройкам звука'):p===1?'Открыть помощника':p===4?'Имя машины':'Все разделы ГУ'
 next.onclick=()=>!p?jump(0,editor?5:t?0:1,false):p===1?openTab('assistant'):p===4?jump(7,4):directory()
}

$('#reset').innerHTML=svg("M4 10a8 8 0 1 1 1 7M4 4v6h6")
const tabs=all('[data-tab]')
var live=location.origin==='http://127.0.0.1:8778'||location.origin==='http://localhost:8778'
const iconDefaults={window:3,rear_glass:5,defog:3,spoiler:11,camera:4}
const choices=new Map()
function readIcon(key){
 if(choices.has(key))return choices.get(key)
 try{
  const n=Number(localStorage.getItem('island.'+key))
  if(Number.isInteger(n)&&n>=1&&n<=16)return n
 }catch{}
 return iconDefaults[key]||1
}
function saveIcon(key,n){
 choices.set(key,n)
 try{localStorage.setItem('island.'+key,n);return true}catch{return false}
}
let offlineMode=!live
function assistantMode(offline){
 offlineMode=offline
 if(!$('#assistant').hidden)$('#mode').textContent=offline?'Быстрые тесты':'Локальный стенд'
}
function size(){
 document.documentElement.style.setProperty('--top',$('header').offsetHeight+'px')
 if(!$('#settings').hidden)view.style.transform='scale('+$('.frame').clientWidth/1920+')'
}
function openTab(id){
 if(!tabs.some(b=>b.dataset.tab===id))id='settings'
 if(id!=='assistant'&&!$('#assistant').hidden)$('#assistant').contentWindow.leaveDemo?.()
 for(const b of tabs){
  const active=b.dataset.tab===id, pane=document.getElementById(b.dataset.tab)
  b.setAttribute('aria-pressed',active)
  b.classList.toggle('active',active)
  pane.hidden=!active
  if(active&&id!=='settings'&&!pane.srcdoc)pane.srcdoc=documents[id]
 }
 $('#reset').hidden=id!=='settings'
 $('#mode').hidden=id==='settings'
 $('#mode').textContent=id==='assistant'?(offlineMode?'Быстрые тесты':'Локальный стенд'):'Иконки острова'
 window.scrollTo(0,0)
 size()
}
tabs.forEach(b=>b.onclick=()=>openTab(b.dataset.tab))
new ResizeObserver(size).observe($('header'))
new ResizeObserver(size).observe($('.frame'))
view.srcdoc=documents.settings
openTab(location.hash.slice(1))
