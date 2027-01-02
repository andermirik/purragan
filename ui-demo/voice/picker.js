import {families,names,choice,choose,glyph,isFan,isTemperature,temperatureLevel,coolantRange,outlets} from './island.js'
import {climateRange,fanMax,initial} from './sim.js'

const $ = s=>document.querySelector(s)
const keys=Object.keys(names)
const pad=n=>String(n).padStart(2,'0')
const hud=$('#assistantHud')
const slider=$('#adjust input')
const flow=$('#flow')
for (const [value,name] of Object.entries(outlets)) flow.append(new Option(name,value))
const examples={
  window:['Опустить','Поднять'],trunk:['Открыть','Закрыть'],spoiler:['Выдвинуть','Убрать'],
  recirc:['В салоне','С улицы'],delta:['Теплее','Прохладнее']
}
let key, mode='on', pick, previousOpening, lastOpen
const {climate:startTemp,engine:startCoolant}=initial()
let previousTemp
const service=Object.keys(families['Помощник'])
const toggle=['wheel','seat','ventilation','window','trunk','shade','roof','spoiler','ac','auto','windshield','rear_glass','defog','recirc','hvac']
const readout={range:'Запас хода 340 км',camera:'Включён обзор 360°',
  carplay:'Открыт CarPlay',recall:'Выбран профиль 2',
  info:'Повторите команду',check:'Готово',close:'Отменено'}
function message() {
  const off=mode==='off'
  if(isFan(key)) return 'Вентилятор · '+slider.value
  if(key==='direction') return 'Обдув · '+outlets[flow.value].toLowerCase()
  if(isTemperature(key)) return (key==='engine'?names.engine:'Климат')+' · '+slider.value+' °C'
  if(key==='recirc') return off?'Воздух с улицы':'Рециркуляция включена'
  if(key==='window') return 'Окно водителя '+(+slider.value===0?'закрыто':+slider.value===100?'открыто':'открыто на '+slider.value+'%')
  if(['seat','ventilation'].includes(key)) return (key==='seat'?'Подогрев сиденья':'Вентиляция кресла')+' водителя '+
    (off?(key==='seat'?'выключен':'выключена'):'на '+slider.value+'-й ступени')
  if(key==='spoiler') return off?'Спойлер убран':'Спойлер выдвинут'
  if(key==='trunk') return off?'Багажник закрыт':'Багажник открыт'
  if(key==='shade') return off?'Шторка закрыта':'Шторка открыта'
  if(key==='roof') return off?'Люк закрыт':'Люк открыт'
  if(readout[key]) return readout[key]
  const label={windshield:'Обогрев лобового стекла',rear_glass:'Обогрев заднего стекла'}[key]||names[key]
  return label+(off?' выключен':' включён')
}
function tone(k) {
  if(k==='window') return 'cool'
  if(mode==='off') return 'off'
  if(isTemperature(k)) return k==='engine'?'coolant':'temperature'
  return ['ventilation','ac'].includes(k)?'cool':'warm'
}
function drawing(k,n,preview=false) {
  if(isTemperature(k)) return glyph(k,{n,degrees:+slider.value,before:preview?previousTemp:undefined})
  const off=mode==='off'
  const before=preview?previousOpening:(k==='window'?undefined:0)
  const level=k===key&&(k==='seat'||isFan(k))?+slider.value:3
  return glyph(k,{n,off,mode:flow.value,level:off?0:level,
    percent:off?0:+slider.value,before})
}
function marked(k,n) {
  const extra=['seat','ventilation','window'].includes(k)?'<span class="place-map"><span data-tone="'+tone(k)+'"></span><span data-tone="other"></span><span data-tone="other"></span><span data-tone="other"></span></span>':''
  return drawing(k,n,true)+extra
}
function preview(){
  const pair=mode==='pair'
  const other=key==='wheel'?'seat':'wheel'
  const phase={mic:'listening',audio:'asking',info:'error',close:'cancelled'}[key]||'success'
  hud.dataset.phase=phase
  hud.dataset.tone=service.includes(key)?'mixed':tone(key)
  hud.setAttribute('aria-label',pair?names[key]+' и '+names[other]:names[key])
  const close=glyph('close',{n:key==='close'?pick:choice('close')})
  if(key==='mic'||key==='audio'){
    const wave=[1,1,1,2,1,2,4,3,1,2,1,3,9,19,10,5,7,10,14,19,18,19,8,6,4,2,1]
    hud.innerHTML='<section id="question" '+(key==='mic'?'hidden':'')+'><div class="heading"><strong id="ask">Какое окно открыть?</strong></div><div id="choices"><button>Левое</button><button>Правое</button></div></section>'+
      '<div id="pending"><div id="hudMic" class="voice-disc">'+glyph(key,{n:pick})+'</div>'+
      (key==='mic'?'<svg id="meter" viewBox="0 0 110 46" preserveAspectRatio="none">'+wave.map((h,i)=>'<path d="M'+(3+i*4)+' '+(23-h)+'v'+2*h+'" stroke="white" stroke-width="2.8" stroke-linecap="round" style="animation-delay:-'+i*93+'ms"/>').join('')+'</svg>':'<div class="hud-close">'+close+'</div>')+'</div>'
    return
  }
  const action=(k,n)=>'<span class="hud-action" data-tone="'+tone(k)+'">'+marked(k,n)+'</span>'
  const actions=pair?action(key,pick)+action(other,choice(other)):marked(key,pick)
  hud.innerHTML='<div id="hudResult"><div id="hudIcon" class="voice-disc">'+actions+'</div><strong id="hudMessage">'+message()+'</strong><div id="hudDismiss" class="hud-close">'+close+'</div></div>'
}
function paint(){
  const off=mode==='off'
  $('#adjust').hidden=!isFan(key)&&!isTemperature(key)&&key!=='window'&&(key!=='seat'||off)
  $('#adjust output').textContent=slider.value+(key==='window'?'%':isTemperature(key)?' °C':'')
  for(const node of document.querySelectorAll('.modes button')) node.setAttribute('aria-pressed',node.dataset.mode===mode)
  $('#options').dataset.tone=service.includes(key)?'mixed':tone(key)
  $('#options').style.setProperty('--temp-level',isTemperature(key)?temperatureLevel(key,+slider.value):'')
  for(const b of $('#options').children) {
    b.setAttribute('aria-pressed',+b.value===pick)
    b.innerHTML='<span>'+pad(b.value)+'</span>'+drawing(key,+b.value)
  }
  const active=$('aside a[aria-current]')
  active.dataset.tone=$('#options').dataset.tone
  active.innerHTML=(key==='window'||isTemperature(key)?drawing(key,pick):glyph(key,{n:pick}))+names[key]+'<small>'+pad(pick)+'</small>'
  preview()
  if(isTemperature(key)) previousTemp=+slider.value
  if(key==='window') {
    previousOpening=+slider.value
    if(previousOpening>0) lastOpen=previousOpening
  }
}
function show(selected='wheel') {
  key=selected
  $('#feedback').textContent='Выбор применяется в демо помощника'
  previousOpening=undefined
  pick=choice(key)
  if(service.includes(key)||mode==='down'||(!toggle.includes(key)&&mode==='off')) mode='on'
  flow.hidden=key!=='direction'
  $('h2').textContent=names[key]
  $('#category').value=key
  $('aside a[aria-current]')?.removeAttribute('aria-current')
  const link=$('aside a[href="#'+key+'"]')
  link.setAttribute('aria-current','page')
  link.scrollIntoView({block:'nearest'})
  $('.modes').hidden=service.includes(key)
  const secondary=$('.modes button:nth-child(2)')
  secondary.hidden=!toggle.includes(key)&&key!=='delta'
  secondary.dataset.mode=key==='delta'?'down':'off'
  secondary.textContent=examples[key]?.[1]??'Выкл.'
  $('[data-mode=on]').textContent=examples[key]?.[0]??(toggle.includes(key)?'Вкл.':'Отдельно')
  if(key==='roof') $('#feedback').textContent='Люка в этой комплектации нет. На стенде доступна шторка.'
  const windowKey=key==='window'
  if(isTemperature(key)) {
    const coolant=key==='engine'
    const [min,max]=coolant?coolantRange:climateRange
    $('#adjust span').textContent=coolant?'ОЖ':'Климат'
    slider.min=min
    slider.max=max
    slider.step=coolant?1:.5
    previousTemp=coolant?startCoolant:startTemp
    slider.value=key==='delta'?startTemp+1:previousTemp
  } else {
    $('#adjust span').textContent=windowKey?'Открытие':'Ступень'
    slider.min=windowKey?0:1
    slider.max=windowKey?100:isFan(key)?fanMax:3
    slider.step=windowKey?5:1
    lastOpen=25
    slider.value=windowKey?(mode==='off'?0:lastOpen):key==='fan_delta'?4:3
  }
  paint()
}
for(const [title,entries] of Object.entries(families)) {
  const group=document.createElement('optgroup')
  group.label=title
  $('aside').insertAdjacentHTML('beforeend','<h3>'+title+'</h3>')
  for(const [k,name] of Object.entries(entries)){
    $('aside').insertAdjacentHTML('beforeend','<a href="#'+k+'">'+glyph(k)+name+'<small>'+pad(choice(k))+'</small></a>')
    group.append(new Option(name,k))
  }
  $('#category').append(group)
}
for(let n=1;n<=16;n++){
  const button=document.createElement('button')
  button.value=n
  button.setAttribute('aria-label','Вариант '+pad(n))
  button.onclick=()=>{
    pick=n
    $('#feedback').textContent=choose(key,n)?'Вариант '+pad(n)+' сохранён в этом браузере':'Выбор сохранён только в этой вкладке'
    paint()
  }
  $('#options').append(button)
}
$('aside').onclick=e=>{
  const link=e.target.closest('a')
  if(!link)return
  e.preventDefault()
  show(link.hash.slice(1))
}
$('.back').onclick=e=>{e.preventDefault();parent.openTab('assistant')}
$('#category').onchange=e=>show(e.target.value)
$('#prev').onclick=()=>show(keys[(keys.indexOf(key)+keys.length-1)%keys.length])
$('#next').onclick=()=>show(keys[(keys.indexOf(key)+1)%keys.length])
for(const b of document.querySelectorAll('.modes button')) b.onclick=()=>{
  mode=b.dataset.mode
  if(key==='window'&&mode!=='pair') slider.value=mode==='off'?0:lastOpen
  if(key==='delta'&&mode!=='pair') slider.value=startTemp+(mode==='down'?-1:1)
  paint()
}
slider.oninput=()=>{
  if(isFan(key)) {
    // Keep the current angle while changing speed, even when dragging rapidly.
    const rotor=$('#hudIcon .climate-fan')
    const spin=rotor.getAnimations()[0]
    const phase=spin?.effect.getComputedTiming().progress
    rotor.style.setProperty('--fan-level',slider.value)
    if(phase!=null) spin.currentTime=phase*spin.effect.getTiming().duration
    $('#hudMessage').textContent=message()
    $('#adjust output').textContent=slider.value
    return
  }
  if(key==='window'&&mode!=='pair') mode=+slider.value===0?'off':'on'
  if(isTemperature(key)) {
    // Follow the thumb directly rather than restarting the voice animation on every tick.
    previousTemp=+slider.value
    if(key==='delta'&&mode!=='pair') mode=previousTemp<startTemp?'down':'on'
  }
  paint()
}
flow.onchange=paint
$('#copy').onclick=async()=>{
  const text=keys.map(k=>names[k]+' '+pad(choice(k))).join('\n')
  try {
    await navigator.clipboard.writeText(text)
    $('#feedback').textContent='Список иконок скопирован'
    $('#copy span').textContent='Скопировано'
    setTimeout(()=>$('#copy span').textContent='Скопировать выбор',1800)
  } catch {
    $('textarea').value=text
    $('dialog').showModal()
    $('textarea').select()
  }
}
$('#restoreArt').onclick=()=>{
  parent.restoreIcons(keys)
  for(const k of keys){
    const link=$('aside a[href="#'+k+'"]')
    link.innerHTML=glyph(k)+names[k]+'<small>'+pad(choice(k))+'</small>'
  }
  show(key)
  $('#feedback').textContent='Восстановлен выбранный набор UNI-V'
}
window.addEventListener('storage',e=>{
  if(!e.key?.startsWith(parent.iconPrefix)) return
  const k=e.key.slice(parent.iconPrefix.length)
  if(!keys.includes(k)) return
  const link=$('aside a[href="#'+k+'"]')
  link.innerHTML=glyph(k)+names[k]+'<small>'+pad(choice(k))+'</small>'
  if(key===k) pick=choice(key)
  paint()
})
show()
