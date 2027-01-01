import {glyph as islandGlyph, isFan, isTemperature, outlets} from './island.js'
import {initial, apply, describe, climateRange, seatMax, fanMax} from './sim.js'
import {zones} from './cabin.js'
import {microphoneSession, startRecording, NoSpeechError} from './audio.js'

const $ = selector => document.querySelector(selector)
const $$ = selector => document.querySelectorAll(selector)
const icon = name => '<svg class="icon" viewBox="0 0 24 24" aria-hidden="true"><use href="#symbol-'+name+'"/></svg>'
$$('[data-icon]').forEach(node => node.outerHTML = icon(node.dataset.icon))
const retryVersions = ['v28','v33']
const groupedVersions = ['v19','v20','v21','v22','v23','v24','v25.1','v27',...retryVersions]
const supportedVersions = ['v16','v17','v18',...groupedVersions]
const snapshots = OFFLINE_EXAMPLES
async function loadHealth() {
  if(!parent.live)return {}
  const badge = $('#health')
  try {
    const response = await fetch('/api/health')
    if (!response.ok) throw Error()
    const health = await response.json()
    if (!supportedVersions.includes(health.version)) throw Error()
    document.title += ' ' + health.version
    for (const node of $$('[data-version]')) node.textContent = health.version
    badge.className = 'ready'
    badge.textContent = health.vad ? 'Стенд готов' : 'Без автоотправки'
    return health
  } catch (error) {
    console.warn('Не удалось получить версию стенда', error.name)
    badge.className = 'offline'
    badge.textContent = 'Сервер недоступен'
    return {}
  }
}
const health = await loadHealth()
const offline = !health.ready
const {version = 'v33', sunroof = false} = health
if(offline){
  document.body.classList.add('offline-demo')
  document.querySelector('[data-version]').textContent='Демо '+version
  $('#command').hidden=true
  $('#mic').innerHTML=icon('play')
  $('#mic').title='Воспроизвести пример'
  $('#mic').setAttribute('aria-label','Воспроизвести пример')
  $('#micHint').textContent='Воспроизвести пример'
  $('.keys').textContent='Микрофон и свободный ввод доступны на стенде v33'
}
parent.assistantMode(offline)
const groupedChoices = groupedVersions.includes(version)
const call = (name, args = {}) => ({name, arguments: args})
const examples = {
  dialog: [
    ['warm-pair','Включи обогрев руля и водительского сиденья'],
    ...(groupedChoices ? [['rear-window','Открой заднее окно'], ['side-windows','Открой правые окна на четверть']] : []),
    ...(version !== 'v16' ? [['quarter','Открой окно на четверть'], ['percent','Открой окно на 25%']] : []),
    ['glass','Включи обогрев стекла'], ['wheel','Согрей руль'],
    ['seat','Включи подогрев сиденья'], ['rear','Подогрей одно заднее кресло на максимум'],
    ['window','Открой окно'], ['profile','Вызови профиль кресла'],
    ['temp','Измени температуру на полтора градуса'], ['up','На два градуса теплее']
  ],
  body: [
    [22,'Открой багажник'], [31,'Открой CarPlay'],
    [18,'Закрой все окна'], [19,'Открой передние окна наполовину'],
    ...(sunroof ? [[20,'Приподними люк']] : []), [21,'Открой шторку крыши'],
    [23,'Подними спойлер'], [26,'Включи круговой обзор'],
    [28,'Какая температура двигателя?'], [29,'Какой запас хода?'],
    ...(version === 'v18' || groupedChoices ? [['camera','Включи камеры'], ['carplay','Включи кар плей'],
      ['overview','Обзор триста шестьдесят'], ['confirm','Отпрой багажник']] : [])
  ],
  comfort: [
    [15,'Включи обогрев лобового стекла'], [10,'Согрей руль'],
    [11,'Включи подогрев заднего правого сиденья'], [12,'Подогрев водителя на двойку'],
    [13,'Включи все обогревы'], [14,'Включи вентиляцию моего кресла'],
    ['vent-passenger','Включи вентиляцию кресла пассажира'],
    [25,'Вызови второй профиль кресла']
  ],
  climate: [
    [1,'Поставь 29 градусов'], [2,'Сделай на шесть градусов менее жарко'],
    [3,'Сделай прохладнее'], [4,'Выключи климат'],
    [5,'Убавь обдув на две ступени'], [6,'Дуй в ноги'],
    [7,'Включи автоматический режим климата'], [8,'Включи кондиционер'],
    [9,'Включи рециркуляцию'], [16,'Включи обогрев заднего стекла'],
    [17,'Включи обдув лобового']
  ]
}
let state = initial(), task, group = 'comfort'

function shortcuts() {
  $('#shortcuts').replaceChildren(...examples[$('#examples').value].map(([n, text]) => {
    const b = document.createElement('button')
    b.dataset.quick = n
    b.disabled = !!task
    b.innerHTML = icon('play')
    b.append(text)
    b.onclick = () => submit(text)
    return b
  }))
}
$('#examples').onchange = shortcuts

// Manual and parsed commands have the same execution boundary.
function simulate(calls, stationary) {
  if (!sunroof && calls.some(c => c.name === 'roof')) {
    return {state, changes:[], blocked:true, message:'В этой комплектации нет люка. Команда не выполнена.'}
  }
  if (calls.some(c => c.name === 'ventilation' && 'zone' in c.arguments && c.arguments.zone !== 'driver')) {
    return {state, changes:[], blocked:true, message:'Вентиляция есть только у водителя.'}
  }
  // Keep the original NLU output for diagnostics. Only an unqualified "on"
  // selects the maximum. Manual steps and explicit levels are already concrete.
  const resolved = calls.map(c => {
    if (c.arguments.state !== 'on' || !['seat','ventilation'].includes(c.name)) return c
    const zone = c.name === 'ventilation' ? 'driver' : c.arguments.zone
    return call(c.name, {...c.arguments, state:String(seatMax(zone))})
  })
  const result = apply(state, resolved, stationary)
  return {...result, calls:result.blocked ? [] : resolved}
}

function control(field, label, value, command, active, changes) {
  const b = document.createElement('button')
  b.className = 'toggle'
  b.dataset.field = field
  b.setAttribute('aria-pressed', String(active))
  const title = document.createElement('span')
  title.textContent = label
  const badge = document.createElement('b')
  badge.textContent = value
  if (['status','wheel','windshield','ventilation','recall'].includes(command.name)) {
    b.innerHTML = toolIcon(command)
  }
  b.append(title, badge)
  if (changes.includes(field)) b.classList.add('flash')
  b.onclick = () => manual(command, field)
  return b
}

// Same orientation as the simulator grid. Choice IDs come from places19.
const positions = Object.keys(zones)
const placeGroups = {
  front:positions.slice(0,2), rear:positions.slice(2), all:positions,
  left_pair:positions.filter((_,i) => i%2 === 0), right_pair:positions.filter((_,i) => i%2 === 1)
}
const targets = key => Object.hasOwn(placeGroups,key) ? placeGroups[key] : [key]

// Location lives in the marker, so the profile can face the same way throughout.
function seatIcon(detail) {
  return `<svg class="chair" viewBox="0 0 48 48" aria-hidden="true">
    <path opacity=".68" d="M4 8Q3.2 4 7 3.2l2.6-.5q3.4-.7 4.4 3l1 4q.4 1.6-1.2 2l-7 1.6q-1.3.3-1.6-1Z
      M6.8 18q-.4-1.7 1.3-2.1l4.5-1q3.9-.9 5.4 3.5l2.6 8.6q1.2 4.1 5.2 3.6l11.7-1.5q6.5-.8 6.5 5.8V37q0 1.5-1.5 1.5H22q-9.2 0-11.4-8.6Z"/>
    <path d="M7.4 3.1l2.2-.4q3.4-.7 4.4 3l1 4q.4 1.6-1.2 2l-3.6.8Z
      M10.7 15.3l1.9-.4q3.9-.9 5.4 3.5l2.6 8.6q1.2 4.1 5.2 3.6l11.7-1.5q6.5-.8 6.5 5.8v.1H24q-6.1 0-8.3-6Z"/>
    <rect opacity=".62" x="17" y="42" width="24" height="3" rx="1.5"/>
    ${detail}
  </svg>`
}

function heatedSeat(level, before = level) {
  if (level === undefined) return seatIcon('')
  const waves = Array.from({length:Math.max(level,before)}, (_,i) => {
    const lit = i < level
    const x = 32 + (i - ((lit ? level : before) - 1) / 2) * 7
    const change = !lit ? 'fade' : i >= before ? 'rise' : ''
    return `<path class="heat-line ${lit ? 'lit' : ''} ${change}" d="M${x} 24c4.8-6.2-4.8-9 0-15"/>`
  })
  return seatIcon(waves.join(''))
}

function ventilatedSeat() {
  const blades = Array.from({length:5}, (_,i) =>
    `<path transform="rotate(${i * 72})" d="M-1-3Q-6-10 0-10.5C6-11 5-9 3-7L1-3Z"/>`)
  return seatIcon(`<g transform="translate(32 16)"><g class="seat-fan">
    <circle r="2"/>${blades.join('')}</g></g>`)
}

// Window travel is measured down from the top of the frame. The glass stays below the gap.
function windowIcon(zone, open, id, before = open) {
  const rear = zone.startsWith('rear')
  const right = zone === 'passenger' || zone === 'rear_right'
  const frame = rear
    ? 'M10 4H32C51 4 61 12 71 33Q74 40 67 40H9Q4 40 4 35L5 9Q5 4 10 4Z'
    : 'M5 33C19 13 29 4 49 4H66Q71 4 71 9L72 35Q72 40 67 40H9Q1 40 5 33Z'
  const mirror = right ? 'translate(76 0) scale(-1 1)' : ''
  if (open === undefined) {
    return `<svg class="outline" viewBox="0 0 76 48" aria-hidden="true">
      <g transform="${mirror}"><path d="${frame}"/><path d="M37 12 23 34m23-22L32 34"/></g>
    </svg>`
  }
  const top = 4 + 36 * open / 100
  const moving = before !== open
  const travel = moving ? ` class="travel" style="--from:${.36 * (before-open)}px"` : ''
  return `<svg class="pane" viewBox="0 0 76 48" aria-hidden="true">
    <defs>
      <clipPath id="${id}"><path d="${frame}"/></clipPath>
      <linearGradient id="${id}-tint" x2=".3" y2="1">
        <stop stop-color="#c5efff"/><stop offset="1" stop-color="#529edd"/>
      </linearGradient>
    </defs>
    <g transform="${mirror}">
      <path d="${frame}" fill="#10151b"/>
      <g clip-path="url(#${id})">
        <g${travel}><g class="glass" transform="translate(0 ${top})">
          <rect width="76" height="36" fill="url(#${id}-tint)"/>
          <path d="M36 0H46L24 36H14ZM50 0H53L31 36H28Z" fill="#fff" opacity=".42"/>
          <path d="M0 1H76" stroke="#d7f3ff" stroke-width="2"/>
        </g></g>
      </g>
      <path d="${frame}" fill="none" stroke="currentColor" stroke-width="2.8"/>
    </g>
    <path d="M4 46H72" stroke="currentColor" opacity=".6" stroke-width="3" stroke-linecap="round"/>
  </svg>`
}

// The same four positions identify the target in a question and in its result.
function placeMap(kind, selected, values, island=false) {
  const cells = positions.map(zone => {
    const tone = !selected.includes(zone) ? 'other' : !values ? 'choice' :
      island && kind==='window' ? 'cool' : !values[zone] ? 'off' : kind === 'seat' ? 'warm' : 'cool'
    return `<span data-zone="${zone}" data-tone="${tone}"></span>`
  })
  return `<span class="place-map ${kind}-map" aria-hidden="true">${cells.join('')}</span>`
}

function windowControl(zone, title, changes, previous) {
  const current = state.windows[zone]
  const percent = current === 0 ? 50 : current === 50 ? 100 : 0
  const label = current === 0 ? 'Закрыто' : current === 100 ? 'Полностью открыто' : 'Открыто ' + current + '%'
  const button = control('window-'+zone,title,label,call('window',{zone,percent}),current > 0,changes)
  button.classList.add('car-window')
  if (current > 0 && current < 100) {
    const glass = document.createElement('small')
    glass.textContent = 'Стекло ' + (100 - current) + '%'
    button.append(glass)
  }
  button.insertAdjacentHTML('afterbegin', windowIcon(zone,current,'pane-'+zone,previous.windows[zone]))
  return button
}

function manual(command, field) {
  if (!task) closeHud()
  const action = simulate([command], state.speed === 0)
  const previous = state
  state = action.state
  panel(action.changes,previous)
  $('#manual').textContent = action.message
  $('[data-field="'+field+'"]')?.focus({preventScroll:true})
}

function panel(changes = [], previous = state) {
  const readings = $('#readings')
  readings.replaceChildren(...[['engine','Температура ОЖ',' °C'],['range','Запас хода',' км']].map(([key,title,unit]) =>
    control(key, title, Number.isFinite(state[key]) ? state[key]+unit : 'Нет данных',
            call('status',{item:key}), false, changes)))
  for (const b of $$('[data-group]')) b.setAttribute('aria-pressed', String(b.dataset.group === group))
  $('#manual').textContent = ''
  const box = $('#controls')
  box.replaceChildren()
  let grid
  function section(title) {
    const h = document.createElement('h3')
    h.textContent = title
    grid = document.createElement('div')
    grid.className = 'grid'
    box.append(h, grid)
  }
  function button(key, title, value, command, active = false) {
    grid.append(control(key, title, value, command, active, changes))
  }
  function toggle(key, title) {
    const on = state[key]
    button(key, title, on ? 'Вкл.' : 'Выкл.', call(key,{state:on ? 'off' : 'on'}), on)
  }
  function cycle(key, title, labels, value, command) {
    const keys = Object.keys(labels)
    const next = keys[(keys.indexOf(value)+1) % keys.length]
    button(key, title, labels[value], command(next), value !== keys[0])
  }
  function step(key, title, value, suffix, min, max, command, increment = 1) {
    const el = document.createElement('div')
    el.className = 'step'
    el.dataset.field = key
    if (changes.includes(key)) el.classList.add('flash')
    el.innerHTML = '<div></div><div><button>'+icon('minus')+'</button><strong></strong><button>'+icon('plus')+'</button></div>'
    el.firstChild.textContent = title
    el.querySelector('strong').textContent = value + suffix
    el.querySelectorAll('button').forEach((b,i) => {
      const target = value + (i ? increment : -increment)
      b.disabled = target < min || target > max
      b.setAttribute('aria-label', (i ? 'Увеличить ' : 'Уменьшить ') + title.toLowerCase())
      b.onclick = () => {
        manual(command(target), key)
        $('[data-field="'+key+'"]').querySelectorAll('button')[i].focus({preventScroll:true})
      }
    })
    grid.append(el)
  }
  if (group === 'body') {
    section('Кузов')
    const lid = {close:'Закрыт', open:'Открыт'}
    const set = name => value => call(name, {state:value})
    cycle('trunk','Багажник',lid,state.trunk,set('trunk'))
    cycle('spoiler','Спойлер',{down:'Убран', up:'Поднят'},state.spoiler,set('spoiler'))
    if (sunroof) cycle('roof','Люк',{...lid, tilt:'Приподнят'},state.roof,set('roof'))
    cycle('shade','Шторка',{close:'Закрыта', open:'Открыта'},state.shade,set('shade'))
    section('Окна')
    for (const [zone, title] of Object.entries(zones)) {
      grid.append(windowControl(zone,title,changes,previous))
    }
    section('Экран')
    for (const [key,label] of [['camera','Обзор 360°'],['carplay','CarPlay']]) {
      const shown = state.screen === key
      button(key,label,shown ? 'Открыт' : 'Открыть',call(key),shown)
    }
  } else if (group === 'comfort') {
    section('Обогрев')
    toggle('windshield','Лобовое стекло')
    toggle('wheel','Руль')
    section('Подогрев сидений')
    const level = (v, max) => String((v + 1) % (max + 1) || 'off')
    for (const [zone,title] of Object.entries(zones)) {
      const v = state.levels[zone]
      const chair = control(zone,title,v || 'Выкл.',call('seat',{zone,state:level(v,seatMax(zone))}),v > 0,changes)
      chair.insertAdjacentHTML('afterbegin',heatedSeat(v,previous.levels[zone]))
      grid.append(chair)
    }
    section('Кресло водителя')
    button('ventilation','Вентиляция',state.ventilation || 'Выкл.',
           call('ventilation',{state:level(state.ventilation,seatMax('driver'))}),state.ventilation > 0)
    button('recall','Профиль',state.active,call('recall',{profile:state.active % 3 + 1}),true)
  } else {
    section('Температура и обдув')
    step('climate','Температура',state.climate,' °C',...climateRange,degrees => call('climate',{degrees}),0.5)
    step('fan','Вентилятор',state.fan,'',1,fanMax,level => call('fan',{level}))
    toggle('hvac','Климат')
    cycle('direction','Поток',outlets,state.direction,mode => call('direction',{mode}))
    section('Режимы')
    toggle('auto','AUTO')
    toggle('ac','Кондиционер')
    toggle('recirc','Рециркуляция')
    toggle('defog','Обдув лобового')
    toggle('rear_glass','Обогрев заднего стекла')
  }
}
for (const b of $$('[data-group]')) b.onclick = () => {
  group = b.dataset.group
  panel()
}

function speedChanged() {
  const value = $('#speed').valueAsNumber
  state.speed = Number.isFinite(value) && value >= 0 ? value : null
  if (task) task.stationary &&= state.speed === 0
  for (const b of $$('[data-speed]')) {
    b.setAttribute('aria-pressed', String(b.dataset.speed === String(state.speed ?? '')))
  }
}
$('#speed').oninput = speedChanged
function setSpeed(value) {
  $('#speed').value = value ?? ''
  speedChanged()
}
for (const b of $$('[data-speed]')) b.onclick = () => setSpeed(b.dataset.speed)

// The first user gesture unlocks sound for the whole turn, including the reply.
let output, chime
function audioError(message) {
  $('#audioError').textContent = message
  $('#audioError').hidden = !message
}
function unlock() {
  try {
    if (!output || output.state === 'closed') output = new AudioContext()
    if (output.state !== 'running') output.resume().catch(() => audioError('Браузер заблокировал звук.'))
  } catch (e) {
    audioError('Звук недоступен. Можно пользоваться текстом.')
  }
}
function confirmSuccess() {
  if (!parent.voiceFeedback().signal) return
  try {
    if (output?.state !== 'running') throw Error('audio')
    const oscillator = output.createOscillator(), gain = output.createGain(), now = output.currentTime
    // One steady note, with a rounded attack and a soft tail.
    oscillator.setPeriodicWave(output.createPeriodicWave([0,0,0,0], [0,1,.065,.009]))
    oscillator.frequency.setValueAtTime(440, now)
    gain.gain.setValueAtTime(0, now)
    gain.gain.linearRampToValueAtTime(.009, now + .018)
    gain.gain.linearRampToValueAtTime(.055, now + .058)
    gain.gain.linearRampToValueAtTime(.062, now + .082)
    gain.gain.exponentialRampToValueAtTime(.039, now + .24)
    gain.gain.exponentialRampToValueAtTime(.006, now + .68)
    gain.gain.exponentialRampToValueAtTime(.00004, now + 1.2)
    gain.gain.linearRampToValueAtTime(0, now + 1.22)
    oscillator.connect(gain).connect(output.destination)
    oscillator.onended = () => {
      if (chime?.oscillator === oscillator) chime = null
    }
    oscillator.start(now)
    oscillator.stop(now + 1.22)
    chime = {oscillator, level:gain.gain}
  } catch (e) { audioError('Команда выполнена. Не удалось воспроизвести сигнал.') }
}
function fadeChime() {
  if (!chime) return
  const {oscillator, level} = chime
  chime = null
  const now = oscillator.context.currentTime, current = level.value
  level.cancelScheduledValues(now)
  level.setValueAtTime(current, now)
  level.linearRampToValueAtTime(0, now + .015)
  oscillator.stop(now + .015)
}
function silence(t) {
  const source = t.source
  t.source = null
  if (source) {
    source.onended = null
    source.stop()
    source.disconnect()
  }
}
function playSpeech(t, pcm, finished) {
  if (!pcm || output?.state !== 'running') throw Error('audio')
  const bytes = atob(pcm)
  const data = new DataView(Uint8Array.from(bytes,c=>c.charCodeAt(0)).buffer)
  const buffer = output.createBuffer(1,bytes.length/2,24000)
  const channel = buffer.getChannelData(0)
  for (let i=0;i<channel.length;i++) channel[i] = data.getInt16(i*2,true)/32768
  const source = output.createBufferSource()
  source.buffer = buffer
  source.connect(output.destination)
  source.onended = () => {
    source.disconnect()
    if (t.source !== source) return
    t.source = null
    finished()
  }
  source.start()
  t.source = source
}

// Unlike a question, a spoken result never holds the microphone or blocks the next command.
let reading
function stopReading() {
  if (!reading) return
  reading.controller.abort()
  silence(reading)
  reading = null
}
async function sayTemperature(engine, t, r) {
  const current = reading = {controller:new AbortController()}
  try {
    if (output?.state !== 'running') throw Error('audio')
    const response = await fetch('/api/run', {
      method:'POST', headers:{'Content-Type':'application/json'},
      signal:current.controller.signal, body:JSON.stringify({engine})
    })
    if (!response.ok) throw Error('tts')
    const {pcm, ms} = await response.json()
    if (reading !== current) return
    r.timing.tts = ms
    r.ms += ms
    showTiming(t, r)
    playSpeech(current, pcm, () => { reading = null })
  } catch (e) {
    if (reading !== current) return
    reading = null
    audioError('Не удалось озвучить температуру. Показание на экране.')
  }
}
// One set of controls for voice and text. Only voice detaches from the page.
const hud = $('#assistantHud')
const hudMic = $('#hudMic')
function refreshDismiss() {
  for (const node of $$('#hudDismiss .icon, #abort .icon')) node.outerHTML = islandGlyph('close')
}
refreshDismiss()
window.addEventListener('storage', event => {
  if (event.key === 'island.close') refreshDismiss()
})
const meter = $('#meter path')
const levels = Array(27).fill(0)
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)')
// Animate the surface without scaling the controls or text.
new ResizeObserver(([entry]) => {
  if (!hud.classList.contains('floating')) return
  const {inlineSize,blockSize} = entry.borderBoxSize[0]
  hud.style.setProperty('--island-width', inlineSize+'px')
  hud.style.setProperty('--island-height', blockSize+'px')
}).observe(hud, {box:'border-box'})

// Keep a short history of real microphone levels, with dots for silence.
function drawLevels(samples) {
  meter.setAttribute('d',samples.map((sample,i) => {
    const height = Math.round(sample * 20)
    return 'M' + (3 + 4*i) + ' ' + (23 - height) + 'v' + (2*height + .1)
  }).join(''))
}
function resetMeter(reply) {
  // The question header shows only the seven newest bars.
  meter.ownerSVGElement.setAttribute('viewBox', reply ? '81 0 28 46' : '0 0 110 46')
  levels.fill(0)
  // Use a fixed waveform glyph when the user has disabled motion.
  drawLevels(reducedMotion.matches ? [
    0,0,0,.06,.12,.08,0,0,.1,.25,.5,.75,.3,.2,.4,.7,.95,.8,.5,.25,.12,.2,.08,0,0,0,0
  ] : levels)
}
function showLevel(level) {
  if (reducedMotion.matches) return
  levels.shift()
  levels.push(level)
  drawLevels(levels)
}
reducedMotion.addEventListener('change', () => {
  if (task?.recording) resetMeter(task.waiting)
})
let hideResult
function closeHud() {
  clearTimeout(hideResult)
  $('#hudResult').hidden = true
  hud.classList.remove('floating','typing')
  delete hud.dataset.phase
  delete hud.dataset.tone
}

// All paths are local UI assets. Transcript and simulator messages are plain text.
const temperature = 'M9 13.5V5a3 3 0 0 1 6 0v8.5a5 5 0 1 1-6 0ZM12 10v7m0 0h.01M18 5h3m-3 4h2'
const fan = 'M10 10c-4-7 6-10 6-5 0 2-2 3-2 5m0 0c7-4 10 6 5 6-2 0-3-2-5-2m0 0c4 7-6 10-6 5 0-2 2-3 2-5m0 0c-7 4-10-6-5-6 2 0 3 2 5 2M14 12a2 2 0 1 1-4 0 2 2 0 0 1 4 0'
const heat = 'M8 16c3-4-3-4 0-8m4 8c3-4-3-4 0-8m4 8c3-4-3-4 0-8'
const windshield = 'M2 6Q12 1 22 6L19 20Q12 18 5 20Z' + heat
const symbols = {
  windshield, defog:windshield, rear_glass:'M3 5H21V19H3Z'+heat,
  engine:temperature, climate:temperature, delta:temperature,
  fan, fan_delta:fan, direction:fan, hvac:fan, auto:fan, recirc:fan,
  camera:'M2 8H6L8 5H16L18 8H22V20H2ZM16 13a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  carplay:'M2 5H22V19H2ZM10 9l5 3-5 3Z',
  range:'M3 21h12M5 21V4h8v17M5 10h8m0 3h2c4 0 0 6 4 6q2 0 2-2V9l-4-4m1 2v3h3',
  trunk:'M2 17v-6l4-2 8 1 4 3h3v4M2 17h2m4 0h8m4 0h1M8 17a2 2 0 1 1-4 0 2 2 0 1 1 4 0m12 0a2 2 0 1 1-4 0 2 2 0 1 1 4 0M6 9 2 4h7',
  spoiler:'M2 6h20l-2 3H4ZM7 9v5m10-5v5M3 18l2-4h14l2 4v2H3Z',
  roof:'M3 15h18M5 12l14-6v6M5 15v4m14-4v4',
  shade:'M3 4H21V20H3ZM3 10H21M9 14l3 3 3-3'
}
function toolIcon({name, arguments:a}) {
  const key = name === 'status' ? a.item : name
  if (key === 'ventilation') return ventilatedSeat()
  if (Object.hasOwn(symbols,key)) {
    return '<svg class="icon" aria-hidden="true" viewBox="0 0 24 24"><path d="'+symbols[key]+'"/></svg>'
  }
  return icon(({wheel:'wheel', seat:'seat', ac:'snow', recall:'sliders'})[key] || 'check')
}

// Use the simulator's final state, including grouped and repeated actions.
function resultTone({name,arguments:a}) {
  if (name === 'seat') return state.levels[a.zone] ? 'warm' : 'off'
  if (name === 'window') return targets(a.zone).some(z => state.windows[z]) ? 'cool' : 'off'
  if (name === 'ventilation' || name === 'ac') return state[name] ? 'cool' : 'off'
  if (typeof state[name] === 'boolean') return state[name] ? 'warm' : 'off'
  if (['close','down'].includes(state[name])) return 'off'
  return 'warm'
}
function packetTone(calls, island=false) {
  const tones = calls.map(c => {
    if(island && c.name==='status' && c.arguments.item==='engine') return 'coolant'
    if(island && isTemperature(c.name)) return 'temperature'
    if(island && c.name==='window') return 'cool'
    return resultTone(c)
  })
  return tones.every(t => t === tones[0]) ? tones[0] : 'mixed'
}
function resultIcon(calls, id, previous) {
  const {name} = calls[0]
  if (name === 'ventilation' && calls.length === 1) {
    return (id === 'log' ? ventilatedSeat() : islandGlyph(name)) + placeMap(name,['driver'],{driver:state.ventilation})
  }
  if ((name === 'seat' || name === 'window') && calls.every(c => c.name === name)) {
    const selected = calls.flatMap(c => targets(c.arguments.zone))
    const key = name === 'seat' ? 'levels' : 'windows'
    // Never present one zone's setting or travel as common to a mixed group.
    const shared = values => selected.every(z => values[z] === values[selected[0]]) ? values[selected[0]] : undefined
    const value = shared(state[key])
    const before = shared(previous[key])
    const glyph = id !== 'log'
      ? islandGlyph(name,{zone:selected[0],level:value,percent:value,before})
      : name === 'seat' ? heatedSeat(value,before)
      : windowIcon(selected[0],value,id+'-window',before)
    return glyph + placeMap(name,selected,state[key],id!=='log')
  }
  if (id !== 'log') {
    if (isFan(name)) return islandGlyph(name,{level:state.fan})
    const a = calls[0].arguments
    const key = name === 'status' ? a.item : name
    if (isTemperature(key)) {
      const field = key === 'engine' ? 'engine' : 'climate'
      return islandGlyph(key,{degrees:state[field],before:previous[field]})
    }
    return islandGlyph(key, {off:resultTone(calls[0]) === 'off', mode:a.mode})
  }
  return calls.length === 1 ? toolIcon(calls[0]) : icon('check')
}

// A pair of seats or windows at the same setting shares one location map.
function hudActions(calls, previous) {
  const groups = new Map()
  for (const c of calls) {
    const {name,arguments:a} = c
    const key = name === 'seat' ? 'seat-' + state.levels[a.zone] :
      name === 'window' ? 'window-' + a.percent : c
    if (!groups.has(key)) groups.set(key,[])
    groups.get(key).push(c)
  }
  if (groups.size === 1) return resultIcon(calls,'hud',previous)
  return [...groups.values()].map((group,i) =>
    `<span class="hud-action" data-tone="${packetTone(group,true)}" style="--order:${i}">${resultIcon(group,'hud-'+i,previous)}</span>`
  ).join('')
}

// Combine matching seat commands only for the small display. The log stays verbatim.
function seatResult(calls) {
  const places = [...new Set(calls.map(c => c.arguments.zone))]
  const level = zone => state.levels[zone]
  const describeLevel = zone => level(zone) ? 'ступень ' + level(zone) : 'выключен'
  const single = {driver:'сиденья водителя', passenger:'сиденья пассажира',
    rear_left:'заднего левого сиденья', rear_right:'заднего правого сиденья'}
  let where
  if (places.length === 1) where = single[places[0]]
  else if (places.length === Object.keys(zones).length) where = 'всех сидений'
  else if (places.every(zone => zone.startsWith('rear_'))) where = 'задних сидений'
  else if (places.every(zone => zone === 'driver' || zone === 'passenger')) where = 'передних сидений'
  const amount = level(places[0])
  if (!where || places.some(zone => level(zone) !== amount)) {
    if (places.length === positions.length && places.every(z => level(z) === seatMax(z))) {
      return 'Подогрев всех сидений\nСпереди ' + level('driver') + ' · сзади ' + level('rear_left')
    }
    return 'Подогрев сидений\n' + places.map(zone => zones[zone] + ' · ' + describeLevel(zone)).join('\n')
  }
  return 'Подогрев ' + where + (!amount ? ' выключен' : ' на ' + amount + '-й ступени')
}

function resultTitle(calls, report) {
  if (calls.every(c => c.name === 'seat')) return seatResult(calls)
  if (calls.length !== 1) return report.replaceAll(' / ', '\n')
  const {name, arguments:a} = calls[0]
  if (name === 'window') {
    const single = Object.hasOwn(zones, a.zone)
    const title = {driver:'Окно водителя', passenger:'Окно пассажира', rear_left:'Заднее левое окно',
      rear_right:'Заднее правое окно', front:'Передние окна', rear:'Задние окна', all:'Все окна'}[a.zone]
    if (!title) return report
    const position = (a.percent ? 'открыт' : 'закрыт') + (single ? 'о' : 'ы')
    return title + ' ' + position + (a.percent > 0 && a.percent < 100 ? ' на ' + a.percent + '%' : '')
  }
  const heating = {wheel:'Обогрев руля', windshield:'Обогрев лобового стекла', rear_glass:'Обогрев заднего стекла'}
  if (Object.hasOwn(heating, name)) return heating[name] + (state[name] ? ' включён' : ' выключен')
  if (name === 'direction') return 'Обдув · '+outlets[state.direction].toLowerCase()
  if (name === 'auto') return state.auto ? 'Авторежим включён' : 'Авторежим выключен'
  if (name === 'recirc') return state.recirc ? 'Рециркуляция включена' : 'Воздух с улицы'
  if (name === 'spoiler') return state.spoiler === 'up' ? 'Спойлер выдвинут' : 'Спойлер убран'
  if (name === 'trunk') return state.trunk === 'open' ? 'Багажник открыт' : 'Багажник закрыт'
  if (name === 'shade') return state.shade === 'open' ? 'Шторка открыта' : 'Шторка закрыта'
  if (name === 'camera') return 'Включён обзор 360°'
  if (name === 'recall') return 'Выбран профиль ' + state.active
  if (name === 'ventilation') return 'Вентиляция кресла водителя' + (state.ventilation ? ' на ' + state.ventilation + '-й ступени' : ' выключена')
  return report
}
function showResult(message, r, success, previous) {
  const cancelled = r?.status === 'cancel'
  hud.dataset.phase = success ? 'success' : cancelled ? 'cancelled' : 'error'
  if (success) hud.dataset.tone = packetTone(r.calls,true)
  $('#hudIcon').innerHTML = success ? hudActions(r.calls,previous) : islandGlyph(cancelled ? 'close' : 'info')
  $('#hudMessage').textContent = success ? resultTitle(r.calls, message) : message
  $('#hudResult').hidden = false
  hud.classList.add('floating')
  hud.scrollTop = 0
  hideResult = setTimeout(closeHud, success && r.calls.length === 1 ? 4500 : 7000)
}

function status(text = '', phase, hint = '') {
  $('#pending').hidden = !task
  $('#prompt').textContent = text
  $('#voiceHint').textContent = hint
  const recording = !!task?.recording
  const waiting = !!task?.waiting
  $('#mic').disabled = !!task && !recording && (!waiting || task.opening)
  $('#mic').classList.toggle('recording', recording)
  $('#micHint').textContent = task?.mic ? (recording && !waiting ? 'Отправлю после паузы' : '') :
    waiting ? 'Ответить голосом' : task ? '' : 'Нажмите, чтобы говорить'
  if(offline){
    $('#mic').disabled=!!task
    $('#micHint').textContent=waiting?'Выберите ответ':'Воспроизвести пример'
  }else{
    $('#mic').setAttribute('aria-label', recording ? 'Завершить запись' : waiting ? 'Ответить голосом' : 'Начать запись')
    $('#mic use').setAttribute('href','#symbol-'+(recording ? 'stop' : 'mic'))
  }
  if (task?.mic) {
    hud.dataset.phase = phase
    hudMic.classList.remove('hearing')
    if (recording) resetMeter(waiting)
    hud.classList.add('floating')
    hudMic.disabled = $('#mic').disabled
    hudMic.title = hudMic.disabled ? text : recording ? 'Завершить запись' : 'Ответить голосом'
    hudMic.setAttribute('aria-label', hudMic.title)
    hudMic.innerHTML = islandGlyph(phase === 'asking' ? 'audio' : 'mic')
  }
  $('#text').placeholder = waiting ? 'Введите ответ' : 'Введите команду'
  $('#text').disabled = $('.send').disabled = !!task && !waiting
  for (const b of $$('[data-quick]')) b.disabled = !!task
  for (const b of $$('#choices button')) b.disabled = !waiting
}
function begin(mic = false) {
  closeHud()
  stopReading()
  fadeChime()
  audioError('')
  unlock()
  $('#feedback').hidden = true
  $('#manual').textContent = ''
  task = {stationary:state.speed === 0, controller:new AbortController(), mic}
  return task
}
function releaseMic(t) {
  t.input?.close()
  t.input = null
}
function stop(cancel = true) {
  stopReading()
  closeHud()
  const t = task
  if (!t) return
  task = null
  clearInterval(t.timer)
  t.controller.abort()
  t.recording?.cancel()
  releaseMic(t)
  silence(t)
  if (!offline && cancel && t.ticket) {
    fetch('/api/run', {method:'POST', keepalive:true,
      headers:{'Content-Type':'application/json','X-Purragan-Ticket':t.ticket},
      body:JSON.stringify({button:'cancel'})}).catch(e => console.warn('Вопрос закроется по таймеру', e.name))
  }
  $('#question').hidden = true
  $('#choices').replaceChildren()
  if (t.ticket) {
    $('#text').value = ''
    audioError('')
  }
  status()
}
const labels = {execute:'Команда', reject:'Не удалось определить команду. Повторите её целиком.', cancel:'Отменено',
  unavailable:'Команда недоступна в этой комплектации.',
  stale:'Вопрос уже закрыт. Повторите команду.', timeout:'Время ответа истекло. Повторите команду.'}
function showTiming(t, r) {
  $('#timing').textContent = offline ? 'Пример v33' : r ? Math.round((t.first?.ms || 0) + (t.missed?.ms || 0) + r.ms)+' мс' : 'Стенд'
  if (!r) return
  const parts = [t.first, t.missed, r].filter(Boolean).map(turn =>
    Object.entries(turn.timing).map(([k,ms]) => ({asr:'GigaAM', nlu:version || 'Модель', tts:'Синтез'}[k]+' '+ms+' мс')).join(' · '))
  $('#stages').textContent = parts.filter(Boolean).join(' / ') || '—'
}
function feedback(message, error, r, t, executed = [], previous = state) {
  const success = executed.length > 0
  $('#message').textContent = message
  if (success) {
    const mark = document.createElement('span')
    mark.className = 'action-icon'
    mark.innerHTML = resultIcon(r.calls,'log',previous)
    mark.dataset.tone = packetTone(r.calls)
    $('#message').prepend(mark)
  }
  $('#message').className = error ? 'error' : success ? 'success' : ''
  showTiming(t, r)
  $('#heard').textContent = [t?.first?.text,t?.first?.question,t?.missed?.text,r?.text || t?.choice].filter(Boolean).join(' · ')
  $('#detail').hidden = !r
  $('#detail').open = false
  if (r) {
    $('#after').textContent = r.calls.length ? describe(r.calls) : r.reason || labels[r.status] || 'Без вызова'
    $('#executed').textContent = describe(executed)
    $('#raw').textContent = JSON.stringify({status:r.status,reason:r.reason,calls:r.calls}, null, 2)
  }
  $('#feedback').hidden = false
  if (t) showResult(message, r, success, previous)
}
function fail(t, e) {
  if (t !== task) return
  stop()
  feedback(e.message, true, null, t)
}
function tick(t) {
  if (t !== task || !t.waiting) return false
  const left = Math.ceil((t.deadline - performance.now()) / 1000)
  if (left <= 0) {
    stop()
    feedback(labels.timeout,false,null,t)
    return false
  }
  $('#seconds').textContent = left+' с'
  return true
}
function ask(t, r) {
  const repeat = t.first?.question === r.question
  if (repeat) t.missed = r
  else t.first = r
  t.ticket = r.ticket
  t.waiting = true
  t.deadline = performance.now() + r.remaining_ms
  $('#request').textContent = repeat ? 'Не понял ответ. Попробуйте ещё раз.' : t.mic ? '' : '«'+t.first.text+'»'
  $('#request').classList.toggle('retry',repeat)
  $('#ask').textContent = r.question
  const choices = $('#choices')
  const kind = r.buttons.some(([id]) => id.startsWith('seat_')) ? 'seat' :
    r.buttons.some(([id]) => Object.hasOwn(placeGroups,id)) ? 'window' : null
  // Keep the full set of spoken and typed answers. Only individual seats
  // or windows need buttons when the whole cabin is offered.
  const places = r.buttons.filter(([id]) => Object.hasOwn(zones,id))
  const fullCabin = groupedChoices && places.length === positions.length
  const buttons = (fullCabin ? places : r.buttons).map(([id,label]) => {
    const button = document.createElement('button')
    button.dataset.choice = id
    button.textContent = label
    const key = id.startsWith('seat_') ? id.slice(5) : id
    if (kind && (Object.hasOwn(zones,key) || Object.hasOwn(placeGroups,key))) {
      button.insertAdjacentHTML('afterbegin',placeMap(kind,targets(key)))
    }
    button.onclick = () => {
      if (!tick(t)) return
      unlock()
      t.choice = label
      send(t, {button:id})
    }
    return button
  })
  choices.classList.toggle('places', fullCabin)
  choices.replaceChildren(...buttons)
  $('#question').hidden = false
  if (!tick(t)) return
  t.timer = setInterval(() => tick(t), 150)
  status(repeat ? 'Повторяю вопрос' : t.mic ? 'Уточнение' : 'Задаю вопрос…', 'asking')
  if (offline) return status('Выберите ответ','waiting')
  if (!t.mic) $('#text').focus({preventScroll:true})
  const wait = () => status(t.mic ? 'Выберите ответ или нажмите микрофон' : 'Выберите ответ, введите его или нажмите микрофон', 'waiting')
  try {
    if (!parent.voiceFeedback().speak) {
      if (t.mic && !document.hidden) listen(t)
      else wait()
      return
    }
    playSpeech(t, r.pcm || t.first.pcm, () => {
      if (!tick(t)) return
      if (t.mic && !document.hidden) listen(t)
      else wait()
    })
  } catch (e) {
    // Don't auto-open the microphone if we couldn't play the question.
    releaseMic(t)
    audioError('Не удалось озвучить вопрос. Выберите ответ или нажмите микрофон.')
    wait()
  }
}

function complete(t, r) {
  const previous = state
  const execute = r.status === 'execute' && r.calls.length > 0
  const action = execute ? simulate(r.calls,t.stationary) : null
  const ok = execute && !action.blocked
  if (ok) {
    state = action.state
    const name = r.calls[0].name
    if (['window','trunk','roof','shade','spoiler','carplay','camera','status'].includes(name)) group = 'body'
    else if (['wheel','windshield','seat','ventilation','recall'].includes(name)) group = 'comfort'
    else group = 'climate'
    panel(action.changes,previous)
  }
  stop(false)
  const rejected = t.first && r.status === 'reject' ? 'Ответ не распознан. Повторите команду.' : labels[r.status]
  feedback(action?.message || r.reason || rejected || 'Без вызова', !!action?.blocked || r.status === 'unavailable', r, t, action?.calls, previous)
  if (!ok) {
    if (t.mic && r.status === 'unavailable' && r.pcm) {
      reading = {controller:new AbortController()}
      try { playSpeech(reading, r.pcm, () => { reading = null }) }
      catch { reading = null; audioError('Не удалось озвучить подсказку. Она на экране.') }
    }
    return
  }
  if (!offline && r.calls.some(c => c.name === 'status' && c.arguments.item === 'engine')) {
    sayTemperature(state.engine, t, r)
  } else confirmSuccess()
}
async function send(t, body) {
  if (t !== task || (t.ticket && !tick(t))) return
  const audio = body instanceof ArrayBuffer
  t.waiting = false
  clearInterval(t.timer)
  silence(t)
  t.recording?.discard()
  t.recording = null
  // An answer can arrive while a different capture is still opening.
  if (t.opening) {
    releaseMic(t)
    t.opening = false
  }
  $('#question').hidden = true
  status(audio ? 'Распознаю…' : 'Обрабатываю…', 'processing')
  // Only replay snapshots for built-in examples. Never infer free speech offline.
  if(offline){
    const row=t.first?snapshots[t.first.text]?.answers?.[body.button]:snapshots[body.text]
    if(!row)return fail(t,new Error('Выберите команду из быстрых тестов.'))
    const r={calls:[],text:body.text||'',timing:{},...row}
    if(r.status==='ask')ask(t,{...r,ticket:'demo',remaining_ms:30000})
    else complete(t,r)
    return
  }
  const headers = {'Content-Type':audio ? 'application/octet-stream' : 'application/json'}
  if (t.ticket) headers['X-Purragan-Ticket'] = t.ticket
  try {
    const response = await fetch(audio ? '/api/audio' : '/api/run', {
      method:'POST', headers, signal:t.controller.signal, body:audio ? body : JSON.stringify(body)
    })
    const r = await response.json()
    if (task !== t) return
    if (audio && response.status === 422 && retrySpeech(t)) return
    if (!response.ok) throw Error(r.error || 'Не удалось обработать команду')
    if (r.status === 'ask') ask(t,r)
    else complete(t,r)
  } catch (e) { fail(t,e) }
}
function submit(text) {
  if (!text || (task && !task.waiting)) return
  if (task) unlock()
  $('#text').value = ''
  send(task || begin(), {text})
}
$('#command').onsubmit = e => {
  e.preventDefault()
  submit($('#text').value.trim())
}
// Keep the panel in place if focus moves from the keyboard to a choice.
$('#text').onfocus = () => {
  if (task?.mic && task.waiting) hud.classList.add('typing')
}
function retrySpeech(t) {
  if (!retryVersions.includes(version) || t !== task || !t.mic || document.hidden) return false
  if (t.ticket) {
    if (!t.waiting) return false
    send(t, {button:'retry'})
  } else {
    if (t.repeatedCommand) return false
    t.repeatedCommand = true
    listen(t)
  }
  return true
}
async function finishRecording(t) {
  if (t !== task || !t.recording) return
  const rec = t.recording
  const ticket = t.ticket
  t.recording = null
  t.opening = true
  status('Готовлю запись…', 'processing')
  try {
    const pcm = await rec.stop()
    if (t !== task || ticket !== t.ticket || (ticket && !t.waiting)) return
    t.opening = false
    return send(t,pcm)
  } catch (e) {
    if (t !== task || ticket !== t.ticket || (ticket && !t.waiting)) return
    t.opening = false
    if (e instanceof NoSpeechError && retrySpeech(t)) return
    fail(t,e)
  }
}
async function listen(t) {
  if (t !== task || t.opening || (t.ticket && !tick(t))) return
  const ticket = t.ticket
  silence(t)
  t.opening = true
  status('Включаю микрофон…', 'opening')
  try {
    if (version !== 'v16' && t.mic && !t.input) t.input = microphoneSession()
    const rec = await startRecording(
      level => {
        if (task !== t) return
        showLevel(Math.sqrt(level))
      },
      () => finishRecording(t),
      message => {
        if (task !== t) return
        // The recorder gives a short status followed by the next step.
        const [title, ...hint] = message.split('. ')
        hudMic.classList.add('hearing')
        $('#prompt').textContent = title
        $('#voiceHint').textContent = ''
        $('#micHint').textContent = hint.join('. ')
      },
      t.input
    )
    if (task !== t || t.ticket !== ticket || (ticket && !t.waiting)) return rec.cancel()
    t.recording = rec
    audioError('')
    status(t.ticket ? 'Слушаю ответ' : t.repeatedCommand ? 'Повторите команду' : 'Слушаю',
           'listening', t.repeatedCommand && !t.ticket ? 'Не расслышал вас' : '')
  } catch (e) {
    if (task !== t || t.ticket !== ticket || (ticket && !t.waiting)) return
    releaseMic(t)
    if (t.waiting) {
      t.opening = false
      status('Выберите ответ', 'waiting')
      audioError(e.message)
    } else fail(t,e)
  } finally { if (t.ticket === ticket) t.opening = false }
}
let exampleIndex=0
$('#mic').onclick = () => {
  if(offline){
    const list=examples[$('#examples').value]
    if(!task)submit(list[exampleIndex++%list.length][1])
    return
  }
  if (task?.recording) return finishRecording(task)
  if (task?.waiting) { unlock(); task.mic = true; listen(task) }
  else if (!task) listen(begin(true))
}
function cancel() {
  if (!task) {
    closeHud()
    stopReading()
    return
  }
  stop()
  feedback('Отменено',false)
}
$('#abort').onclick = cancel
hudMic.onclick = () => $('#mic').click()
$('#hudDismiss').onclick = cancel
$('#dismiss').onclick = () => { closeHud(); stopReading(); $('#feedback').hidden = true }
$('#reset').onclick = () => {
  stop()
  state = initial()
  setSpeed(state.speed)
  $('#text').value = ''
  $('#feedback').hidden = true
  audioError('')
  group = 'comfort'
  $('#examples').value = 'dialog'
  shortcuts()
  panel()
}
window.addEventListener('keydown', e => {
  if (e.key === 'Escape') cancel()
  if (e.code === 'Space' && !e.repeat && !e.target.closest('input,button,select,summary,a,[contenteditable]')) {
    e.preventDefault()
    $('#mic').click()
  }
})
window.addEventListener('pagehide', () => stop())
document.addEventListener('visibilitychange', () => { if (document.hidden) cancel() })
setSpeed(state.speed)
shortcuts()
panel()
$('#stand').inert = false

window.leaveDemo=()=>{stop();fadeChime()}
