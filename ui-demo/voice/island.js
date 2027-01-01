// SVG artwork for the voice overlay. Variants are numbered left to right, then down.
import {climateRange} from './sim.js'

export const families = {
  'Комфорт': {wheel:'Обогрев руля',seat:'Подогрев сиденья',ventilation:'Вентиляция сиденья',recall:'Память сиденья',window:'Окно'},
  'Климат': {windshield:'Обогрев лобового',rear_glass:'Обогрев заднего',defog:'Обдув стекла',climate:'Температура',delta:'Изменение температуры',ac:'Кондиционер',fan:'Вентилятор',fan_delta:'Скорость вентилятора',direction:'Поток воздуха',hvac:'Климат',auto:'Авторежим',recirc:'Рециркуляция'},
  'Машина': {trunk:'Багажник',spoiler:'Спойлер',shade:'Шторка крыши',roof:'Люк',engine:'Температура двигателя',range:'Запас хода',camera:'Круговой обзор',carplay:'CarPlay'},
  'Помощник': {mic:'Микрофон',audio:'Озвучивание',info:'Ошибка',close:'Закрытие',check:'Готово'}
}
export const names = Object.assign({},...Object.values(families))
export const choice = key => parent.readIcon(key)
export const choose = (key,n) => parent.saveIcon(key,n)

const p = d => '<path d="'+d+'"/>'
const ink = (d,opacity=1) => '<path d="'+d+'" stroke="none" fill="currentColor" opacity="'+opacity+'"/>'
const circle = (x,y,r,fill='none') => '<circle cx="'+x+'" cy="'+y+'" r="'+r+'" fill="'+fill+'"/>'
const dot = (x,y,r) => circle(x,y,r,'currentColor')
const box = (x,y,w,h,r) => '<rect x="'+x+'" y="'+y+'" width="'+w+'" height="'+h+'" rx="'+r+'"/>'
const g = (transform,body) => '<g transform="'+transform+'">'+body+'</g>'
const at = (x,y,s,body) => g('translate('+x+' '+y+') scale('+s+')',body)
const repeat = (count,fn) => Array.from({length:count},(_,i)=>fn(i)).join('')
const spin = (count,body) => repeat(count,i=>g('rotate('+360*i/count+' 24 24)',body))
const arrow = p('M-3 -2 0 -5 3 -2M0 -5V5')
const badge = ink('M-5 -3 0 1 5 -3 0 5Z')

function wheel(row,col,off) {
  // Flat upper and lower rim, thumb grips and the two swept switch panels.
  const rim = [
    'M15 6H33C39 6 45 15 45 23S39 42 32 42H16C9 42 3 31 3 23S9 6 15 6Z',
    'M11 8Q24 1 37 8C50 18 45 36 32 42H16C3 36-2 18 11 8Z',
    'M15 5H33Q43 8 45 21L42 33Q38 41 31 42H17Q10 41 6 33L3 21Q5 8 15 5Z',
    'M24 4a20 20 0 1 0 .01 0Z'
  ][row]
  const hub = [
    ink('M4 20 13 21 17 19H31L35 21 44 20 40 27H33L29 32H19L15 27H8Z',.26)+
      p('M5 24H15L20 31H28L33 24H43M17 20H31M20 31 17 41M28 31 31 41')+at(24,25,.82,badge),
    ink('M4 20 15 22 17 19H31L33 22 44 20 41 26 33 27 27 34H21L15 27 7 26Z')+
      '<path stroke="#271e18" stroke-width="2.1" d="M20 23 24 28 28 23"/>'+p('M24 34V42'),
    circle(24,24,7)+p('M4 22H17M31 22H44M18 28 12 38M30 28 36 38')+at(24,24,.75,badge),
    p('M4 21H13Q18 21 19 29L22 41M44 21H35Q30 21 29 29L26 41M7 27H13M35 27H41')+at(24,23,.9,badge)
  ][col]
  const ring='<path stroke-width="3.7" d="'+rim+'"/>'
  if(row===1) {
    // The thin silver switch trims converge on the central V.
    const trim=p('M5 22H14L18 26H8ZM43 22H34L30 26H40Z')
    return ring+trim+[
      ink('M14 19H34L31 28 24 38 17 28Z',.28)+p('M18 20H30M18 27 24 36 30 27')+at(24,24,.87,badge),
      circle(24,24,7)+at(24,24,.8,badge)+p('M21 31 18 41M27 31 30 41'),
      p('M14 22 24 32 34 22M20 22 24 26 28 22M11 35 17 39H31L37 35'),
      p('M16 20H32L28 30H20ZM21 30V41M27 30V41')
    ][col]
  }
  if(row===2) return ring+hub+ink('M4 20 9 15 9 30 5 27ZM44 20 39 15 39 30 43 27Z')
  if(!off && ((row===0 && col===0) || row===3)) {
    const openRim = row===0
      ? '<path stroke-width="3.7" d="M37 7.3C41.5 10 45 17 45 23C45 31 39 42 32 42H16C9 42 3 31 3 23C3 17 6.5 10 11 7.3"/>'
      : p('M11 10A20 20 0 1 0 37 10')
    return openRim+at(24,9,.78,heat(col,3))+hub
  }
  return ring+hub
}

function heat(col,level=3,before=0) {
  const shape = ['M0 8C5 2-5-2 0-8','M0 8C4 3-4 0 0-7M-2.5-4 0-8 3-4',
    'M-2 7Q-2 3 0 1T2-7','M0 8V-8M-3-5 0-8 3-5'][col]
  return repeat(3,i=>'<g class="heat-line '+(i<level?'lit'+(i>=before?' rise':''):'')+'" opacity="'+(i<level?1:.18)+'">'+at((i-1)*7,0,1,p(shape))+'</g>')
}
function rotor(row,col) {
  const blade = [
    'M20 18C9 7 24 0 29 5S25 10 27 17Z',
    'M19 18C14 14 16 6 25 4Q36 3 30 10L26 18Z',
    'M20 18Q16 5 31 4L26 17Z',
    'M19 19Q11 5 26 4Q34 5 29 11L27 17Z'
  ][col]
  return spin([4,3,5,6][row],col===3?p(blade):ink(blade))+circle(24,24,3.8)
}
const chairs = [
  'M6 4Q12 1 14 6L15 12 6 13 4 7Q3 5 6 4ZM6 18 14 17 20 32 38 30Q44 30 43 38H17Q12 38 11 34Z',
  'M7 4H12Q14 4 15 7L16 11H7L5 6ZM6 16H13Q17 16 17 22L20 31H37Q42 31 42 38H15Q12 38 11 35L9 26Z',
  'M6 4H13L15 12 13 16 19 32 38 30Q44 31 42 38H16Q11 38 10 33L4 9Z',
  'M5 6 13 3 15 11 7 13ZM7 18 14 16Q18 23 17 27Q17 33 24 32L37 30Q44 29 43 37L18 39Q13 39 11 33Z'
]
function seat(key,row,col,o) {
  const base = (row===2?ink(chairs[row],.24):'')+p(chairs[row])+p(['M17 43H38','M17 43H23M30 43H37','M16 43H41','M18 44 37 42'][row])
  if(key==='recall') return base+[
    p('M23 23V10L31 19 39 10V23'),circle(32,16,10)+p('M32 10V16L37 19'),
    p('M22 22 32 7 42 22ZM27 26H37'),p('M24 23V8H40V23L32 18Z')
  ][col]
  if(key==='ventilation') return base+at(18,1,.6,'<g class="seat-fan">'+rotor(col,row)+'</g>')
  return base+at(31,17,1,heat(col,o.level,o.before))
}

let clipID=0
function pane(row,col,{percent=25,before=percent,zone}) {
  const rear=zone?.startsWith('rear_') ?? false
  const right=zone==='passenger'||zone==='rear_right'
  const reflect=body=>g('translate(76 0) scale(-1 1)',body)
  const one=body=>rear!==right?reflect(body):body
  const side=body=>right?reflect(body):body
  const line=(d,width=2.75,opacity=1)=>'<path d="'+d+'" stroke-width="'+width+'" opacity="'+opacity+'"/>'
  const cut='island-pane-'+ ++clipID
  const rising=percent<before||(percent===before&&percent===0)
  const indicator=(x,y,d)=>'<g class="window-direction" transform="translate('+x+' '+y+') scale(1 '+(rising?-1:1)+')">'+d+'</g>'
  const inset=d=>'<path d="'+d+'" stroke="#15171a" stroke-width="6"/>'+p(d)
  // Each aperture owns its top and sill. The fill measures vertical travel,
  // so even a short pane in a full door uses the requested opening.
  function slide(frame,top,sill,tint,detail='',edge=2) {
    const unit=(sill-top)/100
    const travel=before===percent?'':' class="travel" style="--from:'+((before-percent)*unit)+'px"'
    const film=ink('M0 0H76V48H0Z',tint)+detail+(edge&&percent>0?ink('M0 0H76V'+edge+'H0Z'):'')
    return '<defs><clipPath id="'+cut+'">'+p(frame)+'</clipPath></defs>'+
      '<g clip-path="url(#'+cut+')"><g class="glass" transform="translate(0 '+(top+percent*unit)+')"><g'+travel+'>'+
      film+'</g></g></g>'
  }
  const coupe='M5 40Q3 40 5 36L25 14Q34 4 48 4H68Q71 4 71 7V40Z'
  const shine=ink('M44 0H52L26 40H18Z',.38)
  const chevron=p('M-6-3 0 3 6-3')
  switch(row*4+col+1) {
    case 1: // Tinted glass
      return one(slide(coupe,4,40,.64,shine)+line(coupe,2.4))
    case 2: { // Frameless
      const frame='M4 39Q27 5 50 5H70V39Z'
      return one(slide(frame,5,39,.88,ink('M0 1 71 24V38H0Z',.72),0)+
        '<path d="M4 39Q27 5 50 5H70" stroke-dasharray="2 5" stroke-width="2" opacity=".58"/>'+
        line('M4 39H70',2))
    }
    case 3: { // Etched outline
      const frame='M6 38 24 11Q28 6 36 6H68L63 38Z'
      return one(slide(frame,6,38,.22,line('M43 5 33 20',2))+p(frame))
    }
    case 4: { // Pixel art
      const frame='M6 40V30H12V24H18V18H24V12H30V6H66V40Z'
      return one(slide(frame,6,40,.78,ink('M30 4H36V10H30ZM24 10H30V16H24Z'),4)+
        '<path d="'+frame+'" stroke-width="4" style="stroke-linejoin:miter"/>')
    }
    case 5: { // Complete door with a recessed handle
      const frame='M12 25 26 9Q30 5 37 5H62V25Z'
      return one(slide(frame,5,25,.45)+p(frame)+
        ink('M10 25H64V40Q64 44 60 44H19L10 36ZM47 30V33H58V30Z')+
        ink('M6 20H15V25H7Q3 24 6 20Z'))
    }
    case 6: { // Side glazing with a B-pillar
      const front='M3 34 21 17Q26 13 38 13L35 34Z'
      const back='M42 13Q56 13 73 28L70 32 40 34Z'
      const active=rear?back:front
      return side(ink(rear?front:back,.22)+slide(active,13,34,.76)+line(active,2))
    }
    case 7: { // Door in perspective
      const frame='M16 24 30 9 60 4V24Z'
      return one(slide(frame,4,24,.5)+p(frame)+
        p('M16 24V37L60 44V24M16 37 10 33V23L24 8')+
        ink('M46 29H56V32H46Z'))
    }
    case 8: { // Whole liftback
      const front='M22 24Q30 14 41 14L40 24Z'
      const back='M45 14Q54 15 63 23L44 24Z'
      const active=rear?back:front
      return side(slide(active,14,24,.97,'',1)+ink(rear?front:back,.2)+
        line('M9 34 3 33 5 26 17 23Q29 11 41 11Q52 10 69 21L73 23V33L67 34M21 34H55',2.4)+
        circle(15,34,4.6)+circle(61,34,4.6))
    }
    case 9: { // Window switch
      const frame='M10 41 24 23Q28 18 36 18H65V41Z'
      return one(slide(frame,18,41,.37)+p(frame))+indicator(38,9,chevron)
    }
    case 10: { // Circular level gauge
      const frame='M38 5a19 19 0 1 0 0 38a19 19 0 1 0 0-38Z'
      return slide(frame,5,43,.36)+p(frame)+indicator(38,24,inset('M0-9V9M-6 3 0 9 6 3'))
    }
    case 11: { // Rocker with inset glass
      const frame='M19 11H57V36H19Z'
      return box(13,4,50,39,9)+slide(frame,11,36,.48)+
        indicator(38,23,inset('M-6-6 0-1 6-6M-6 2 0 7 6 2'))
    }
    case 12: { // Door and travel gauge
      const frame='M4 39V34L23 11Q28 6 36 6H51V39Z'
      const pane=slide(frame,6,39,.44)+p(frame)
      return (rear!==right?g('translate(55 0) scale(-1 1)',pane):pane)+
        line('M65 6V39',3,.34)+dot(65,6+percent*.33,4.6)
    }
    case 13: { // Soft rectangular surround
      const frame='M26 5H50Q56 5 56 12V36Q56 43 50 43H26Q20 43 20 36V12Q20 5 26 5Z'
      return slide(frame,5,43,.55,shine)+p(frame)+line('M16 12V36M60 12V36',2,.45)
    }
    case 14: { // Graduated glass
      const frame='M8 40 29 5H66V40Z'
      return one(slide(frame,5,40,.32)+p('M8 40H66V5H29L8 40')+
        line('M57 14H66M52 22H66M57 31H66',2))
    }
    case 15: { // Cutaway at the belt line
      const frame='M9 31V25Q24 6 37 6H65V31Z'
      return one(slide(frame,6,31,.65)+line('M9 25Q24 6 37 6H65V31',2,.68)+
        p('M4 32H72')+ink('M6 37H70L64 43H12Z',.34)+p('M49 40H59'))
    }
    case 16: { // Fixed quarter light
      const frame='M26 39 36 8Q39 6 45 6H70L65 39Z'
      return one(ink('M4 39 30 12 21 39Z')+slide(frame,6,39,.62)+p(frame))
    }
  }
}

// UNI-V climate panel, manual p. 74, button E. Air enters from below the glass.
function demist(row,col) {
  const frame=[
    'M10 35 3 13Q24 1 45 13L38 35',
    'M3 12Q24 3 45 12L39 35H9Z',
    'M3 14Q24 -2 45 14L39 35Q24 30 9 35Z',
    'M3 12Q24 0 45 12L39 34H9Z'
  ][row]
  const jets=[
    ink('M-1.5 0V-18H-4L0-25 4-18H1.5V0Z'),
    p('M0 0V-24M-3.2-20 0-24 3.2-20'),
    p('M0 0C5-8-4-10 0-19')+ink('M-4-17 0-25 4-17Z'),
    p('M0 0V-17M-3-19 0-23 3-19')
  ][col]
  const streams=repeat(3,i=>at(24+(i-1)*9,i===1?41:43,1,
    g('rotate('+(row===2?(i-1)*4:0)+')',jets)))
  const edge=row===0?ink('M10 34Q24 30 38 34V36Q24 32 10 36Z',.48):''
  return (row===3?ink(frame,.2):'')+p(frame)+edge+streams
}

function screen(key,row,col) {
  const shape=(key==='rear_glass'?[
    'M5 9H43V39H5Z','M9 8H39L45 39H3Z','M6 38V12Q6 8 10 8H38Q42 8 42 12V38Z','M4 38 7 11Q24 6 41 11L44 38Z'
  ]:[
    'M3 11Q24 1 45 11L38 39Q24 35 10 39Z','M3 13Q24-3 45 13L37 39Q24 33 11 39Z',
    'M4 10Q24 3 44 10L39 39H9Z','M3 12Q24 0 45 12L37 38H11Z'
  ])[row]
  return (row===2?ink(shape,.18):'')+p(shape)+at(24,23,1,heat(col))
}

export const isTemperature = key => key==='climate'||key==='delta'||key==='engine'
// SprintTelemetry.TEMP decodes codes 0..254 as round(code * .75 - 48).
export const coolantRange=[-48,143]
// Preview only. Stock WarnInfoManager clears warning 34 below 120 °C.
// The cluster raises it separately via IP_WARNING_MESSAGE_NUM.
const coolantRed=120
export function temperatureLevel(key,degrees) {
  const [min,max]=key==='engine'?[coolantRange[0],coolantRed]:climateRange
  return degrees==null ? .5 : Math.max(0,Math.min(1,(degrees-min)/(max-min)))
}

function temp(key,row,col,{degrees,before=degrees}) {
  const body=[
    'M19 29V9a5 5 0 0 1 10 0V29a9 9 0 1 1-10 0Z',
    'M18 28V11a6 6 0 1 1 12 0V28a9 9 0 1 1-12 0Z',
    'M20 26V8a4 4 0 1 1 8 0V26a10 10 0 1 1-8 0Z',
    'M18 30V9Q18 4 24 4T30 9V30Q38 44 24 44T18 30Z'
  ][row]
  const cy=[36.5,34.7,35.2,36][row]
  const full=col===1||col===2
  const bottom=full?cy-2:cy-5
  const top=full?4:9
  const shell=[p(body),p(body),ink(body,.28),ink(body,.18)+p(body)][col]
  const liquid=full?ink(body):dot(24,cy,2.5)+p('M24 7V'+cy)
  const moving=before!==degrees
  const from=moving?'--from-level:'+temperatureLevel(key,before)+';':''
  const tube=shell+'<g class="mercury" style="--bottom:'+bottom+'px;--travel:'+(bottom-top)+'px">'+liquid+'</g>'
  const drawing=key==='engine'?at(4.32,-1,.82,tube)+p('M4 42Q9 38 14 42T24 42T34 42T44 42'):tube
  return '<g class="thermometer'+(moving?' moving':'')+'" style="'+from+'--temp-level:'+temperatureLevel(key,degrees)+'">'+drawing+'</g>'
}

// UNI-V manual, p. 74. Match the four outlets in the climate panel, including
// the windshield + feet position. The selected style never changes the mode.
export const outlets = {face:'В лицо',feet:'В ноги',feet_face:'В лицо и ноги',feet_glass:'В ноги и на стекло'}

function outletIcon(row,col,mode='face') {
  const passenger = [
    dot(38,9,3.8)+ink('M33 18Q34 14 39 16Q42 17 40 21L34 34Q33 36 29 36L17 34 9 42Q6 45 4 41Q3 39 6 36L14 28Q15 27 18 27L28 29Z'),
    circle(38,9,4)+p('M37 18 31 33 16 31 6 41M42 20 35 38H22'),
    dot(37,8,3.5)+'<path stroke-width="6" d="M37 17 30 32 16 30 6 40"/>',
    dot(38,8,3.4)+ink('M35 15H42L34 35 15 33 5 43 2 40 14 27 29 29Z')+p('M41 28 37 39H20')
  ][row]
  const pointer=[ink('M-7-2H0V-5L7 0 0 5V2H-7Z'),
    p('M-6 0H6M2-4 6 0 2 4'),ink('M-6-5 5 0-6 5Z'),p('M-5-4-1 0-5 4M2-4 6 0 2 4')][col]
  const face=mode==='face'||mode==='feet_face'
  const feet=mode!=='face'
  const glass=mode==='feet_glass'
  return passenger+(face?at(21,14,1,pointer):'')+
    (feet?at(7,glass?22:21,.86,g('rotate(90)',pointer)):'')+
    (glass?at(5,1,.54,p('M3 11Q24 1 45 11L38 35Q24 31 10 35Z')+at(24,25,1,heat(3))):'')
}

// Rounded, wide AUTO lettering from the head unit, no start/stop "A".
function automatic(row,col) {
  const letters=[
    ink('M0 21 9 0H17L26 21H20L18 17H8L6 21ZM10 12H16L13 5Z')+
      ink('M26 0H32V13Q32 16 35 16H40Q43 16 43 13V0H49V14Q49 21 42 21H33Q26 21 26 14ZM51 0H73V5H65V21H59V5H51Z')+
      ink('M81 0H92Q99 0 99 7V14Q99 21 92 21H81Q74 21 74 14V7Q74 0 81 0ZM82 5Q80 5 80 7V14Q80 16 82 16H91Q93 16 93 14V7Q93 5 91 5Z'),
    p('M2 20 12 1 22 20M6 14H18M28 1V12Q28 20 37 20T46 12V1M52 1H72M62 1V20')+box(78,1,19,19,6),
    p('M2 20 10 1H15L23 20M6 14H19M29 1V15L33 20H43L47 15V1M53 1H72M62 1V20')+box(78,1,19,19,9),
    p('M2 20 11 1H15L24 20M6 14H20M29 1V16Q29 20 33 20H44Q48 20 48 16V1M53 1H73M63 1V20')+box(78,1,19,19,3)
  ][col]
  const word='<g fill-rule="evenodd" stroke-width="'+[0,4.2,4,5][col]+'">'+letters+'</g>'
  return [at(2,17,.64,word),box(2,9,64,30,7)+at(7,18,.54,word),
    at(5,11,.59,word)+p('M17 33H51'),at(5,27,.59,word)+at(23,1,.46,rotor(0,0))][row]
}

// Profile traced in the coordinate system of the 940px side plate on p. 3
// of the UNI-V manual. Wheel centres, belt line and glazing stay registered
// when the hatch opens. Mirror once to point the nose to the left.
const nose='M313 105C374 96 486 98 528 116Q565 131 660 182Q805 198 875 231L868 268 877 329Q855 342 811 343'
const sill='C817 213 657 207 658 339L302 336C304 208 139 211 140 326L83 311 60 290 68 268 59 251 78 232 67 187'
const fastback='L73 177 128 160Q243 116 313 105Z'
const opening='L119 181 174 172 227 144Q260 119 313 105Z'
const glass='M195 163C254 122 355 111 467 120Q517 124 626 197C493 185 299 188 195 163Z'
const pillar='M398 115 412 196H433L419 115Z'
const lights='M785 221 865 233 856 248 827 245ZM76 190 112 218 88 215Z'
const crease='M306 307 411 294 646 319Z'
const rimHoles='M189 309a33 33 0 1 0 66 0a33 33 0 1 0-66 0ZM704 309a33 33 0 1 0 66 0a33 33 0 1 0-66 0Z'
function profile(row,open,offset) {
  const panel=nose+sill+(open?opening:fastback)
  const wheels='M163 309a59 59 0 1 0 118 0a59 59 0 1 0-118 0ZM678 309a59 59 0 1 0 118 0a59 59 0 1 0-118 0Z'
  const detail=[
    ink(panel+glass+lights+crease)+ink(pillar),
    ink(panel+glass+lights)+ink(pillar+'M291 122 261 181H279L310 122Z'),
    ink(panel,.18)+'<path stroke-width="20" d="'+panel+'"/><path stroke-width="14" d="'+glass+'M416 124 425 180"/>',
    ink(panel+glass+lights+crease)
  ][row]
  const hubs=row===1?circle(222,309,12,'currentColor')+circle(737,309,12,'currentColor'):''
  return g('translate(84 '+offset+') scale(-.094 .094)',
    '<g fill-rule="evenodd">'+detail+ink(wheels+rimHoles)+hubs+'</g>')
}

function liftback(row,col,open) {
  const car=profile(row,open,5)
  if(!open) return car
  // The roof hinge stays at (54.6,14.9), level with the closed roof.
  const strut='<path stroke-width="1.35" d="M63 11 68 21"/>'
  const hatch=[
    ink('M54 14Q63 7 73 7L77 10 72 10Q64 10 56 16Z')+strut,
    ink('M54 14Q64 6 76 8L77 10Q66 9 56 16Z'),
    p('M55 15Q64 8 73 8L76 10')+strut,
    ink('M54 14 67 7H75L77 10H68L56 16Z')
  ][col]
  return '<g opacity=".84">'+car+'</g>'+hatch
}

// Keep the factory air-loop symbol inside a single open cabin.
function circulation(row,col,off) {
  const outline=[
    'M3 31 4 25Q5 21 22 19L32 12C40 7 52 9 61 13L75 19 76 31Q76 34 68 34C66 42 55 42 54 35H25C24 42 13 42 12 35L5 34Z',
    'M3 33 4 24 11 21 22 19Q35 8 45 9Q56 9 69 16L76 18 75 33 68 34Q61 46 54 35H25Q19 46 12 35Z',
    'M4 33V25Q5 21 22 18Q38 5 54 10L74 17Q77 18 76 24V32L68 34C65 42 57 42 54 35H25C22 42 14 42 12 35Z',
    'M3 32 5 23 23 19 35 11Q43 8 54 10L76 18V33L67 35Q62 44 55 35H25Q18 45 12 35Z'
  ][row]
  const inside=[
    p('M49 15C28 15 25 34 51 24')+ink('M45 20 57 22 49 31Z'),
    p('M33 25Q29 16 42 16H48Q57 16 53 24Q52 27 44 27H37')+ink('M40 22 31 27 40 32Z'),
    p('M36 17H48a5 5 0 0 1 0 10H36')+ink('M38 22 30 27 38 32Z'),
    p('M51 18Q41 12 33 22Q29 32 50 25')+ink('M44 21 56 22 49 31Z')
  ][col]
  const outside=[
    p('M19 4Q20 21 38 24')+ink('M36 18 45 26 33 29Z'),
    p('M24 4Q25 23 44 23')+ink('M42 17 51 23 42 29Z'),
    p('M16 5 35 22')+ink('M36 15 42 28 29 24Z'),
    p('M18 5Q25 24 43 24')+ink('M42 18 52 24 42 30Z')
  ][col]
  const air=off?outside:at(3,2,.92,inside)
  return '<path stroke-width="3.1" d="'+outline+'"/><g stroke-width="4">'+air+'</g>'
}

// Straight rear view. On the UNI-V the spoiler ends at the hatch seams,
// roughly 2/3 of the body width. Its tips sit just above the light bar.
function rearSpoiler(row,col,off) {
  const simple=row===2
  const roof=p(simple?'M14 21 21 10Q23 7 28 7H52Q57 7 59 10L66 21':'M9 21 14 16 18 6C20 1 60 1 62 6L66 16 71 21')
  const bumper=[
    p('M9 21Q4 24 4 31L5 42 9 46H71L75 42 76 31Q76 24 71 21M8 39 10 34H21L24 33H56L59 34H70L72 39')+
      circle(15,40.5,2.35)+circle(65,40.5,2.35),
    p('M9 21Q4 24 4 31V41L8 44H72L76 41V31Q76 24 71 21M9 38 12 33H68L71 38')+
      ink('M11 39H20V42H11ZM60 39H69V42H60Z'),
    p('M9 22 5 28V40L11 43H69L75 40V28L71 22ZM11 38 22 36H58L69 38'),
    p('M9 21Q4 24 4 31L5 42 9 46H71L75 42 76 31Q76 24 71 21')+
      ink('M6 39 10 32H21L25 30H55L59 32H70L74 39 67 35H13Z')
  ][row]
  const hatch=p('M16 25 17 28H63L64 25')
  const car=simple?'<g opacity=".58">'+roof+bumper+'</g>':
    '<g opacity=".60" stroke-width="2.2">'+roof+bumper+'<g stroke-width="1.5">'+hatch+'</g></g>'
  const lamps=simple?
    ink('M7 30 12 25 21 27H35V30H18L10 32ZM73 30 68 25 59 27H45V30H62L70 32Z')+at(40,29,.85,badge):
    ink('M8 25 12 20H15V24ZM72 25 68 20H65V24ZM16 20H36V22H23L16 24ZM64 20H44V22H57L64 24Z',off ? .9 : .64)+at(40,21,.75,badge)
  if(off) return car+lamps+(simple?'':ink('M15 18Q40 14 65 18Z',.75))
  const blade=[
    'M16 12H64V15H16Z',
    'M16 12H64L62 15H18Z',
    'M16 14 19 12H61L64 14V15H16Z',
    'M17 11H63L64 12V14L63 15H17L16 14V12Z'
  ][col]
  const links=ink('M26 13H29L28 18H25ZM54 13H51L52 18H55Z',.65)
  const spoiler=links+ink(blade)
  return car+lamps+(simple?at(0,4,1,spoiler):spoiler)
}

export const isFan = key => key==='fan'||key==='fan_delta'

function airflow(key,row,col,o) {
  if(key==='ac') {
    const branch=['M24 4V24M19 8 24 13 29 8','M24 5V24M18 10 24 16 30 10M21 4 24 7 27 4',
      'M24 4V24M19 9 24 14 29 9M24 18 29 15','M24 4V24M20 10 24 6 28 10M20 14 24 18 28 14'][col]
    return spin([6,4,8,5][row],p(branch))+(row===1?spin(4,p('M28 20 36 12')):'')
  }
  if(key==='direction') return outletIcon(row,col,o.mode)
  if(isFan(key)) {
    const blades=rotor(row,col)
    if(o.off||!o.level) return blades
    return '<g class="climate-fan" style="--fan-level:'+o.level+'">'+blades+'</g>'
  }
  if(key==='hvac') return [box(3,5,42,38,10),circle(24,24,21),box(3,7,42,34,4),p('M4 14V6H44V14M4 34V42H44V34')][row]+at(7,7,.71,rotor(col,row))
  return automatic(row,col)
}

function body(key,row,col,o) {
  if(key==='spoiler') return rearSpoiler(row,col,o.off)
  if(key==='trunk') return liftback(row,col,!o.off)
  if(key==='recirc') return circulation(row,col,o.off)
  if(key==='roof'&&o.off) return p('M4 31Q24 23 44 31M13 21H35')
  if(key==='roof')return p(['M4 30Q24 24 44 30','M4 30 11 27H38L44 30','M4 29H44M8 29V35M40 29V35','M4 34 10 28H38L44 34'][row])+
    p(['M10 26 37 11V23','M10 26 39 15 35 23','M10 26 38 13 40 17 21 25','M12 25 35 10M34 17V22'][col])
  const frame=[box(8,4,32,40,8),box(6,5,36,38,4),p('M10 44 7 12Q7 4 15 4H33Q41 4 41 12L38 44Z'),box(5,6,38,36,12)][row]
  return frame+ink('M10 10H38V20H10Z',.28)+p(['M9 19H39M20 15H28','M9 20H39M9 14H39','M10 16H17L20 20H28L31 16H38','M10 20H38M14 15H34M18 10H30'][col])+at(24,31,1,o.off?g('rotate(180)',arrow):arrow)
}

function display(key,row,col) {
  if(key==='camera') return [
    p('M4 16H13L17 10H31L35 16H44V39H4Z'),box(4,9,40,30,9),
    p('M4 18 10 12H38L44 18V32L38 38H10L4 32Z'),circle(24,25,19)
  ][row]+[circle(24,25,9)+dot(37,21,1),circle(24,25,10)+circle(24,25,4),
    circle(24,25,8)+p('M10 22V28M38 22V28'),circle(24,25,10)+p('M19 25Q19 20 24 20')][col]
  if(key==='carplay') return [
    box(4,8,40,32,7),box(5,5,38,38,10),circle(24,24,20),box(3,10,42,28,4)+p('M17 43H31')
  ][row]+[ink('M19 14 34 24 19 34Z'),p('M18 15 32 24 18 33Z'),
    p('M17 18A10 10 0 1 0 31 17M21 19 29 24 21 29Z'),ink('M23 15 35 24 23 33Z')+p('M15 17V31')][col]
  return [box(7,6,22,36,3),p('M6 42V10L11 5H24L29 10V42'),box(6,5,23,37,6),p('M8 42V6H27V42')][row]+
    p('M3 42H32M29 23Q35 23 35 29V32a4 4 0 0 0 8 0V16L36 8')+
    [box(13,12,10,8,1),p('M12 19Q18 7 24 19M18 19 21 15'),p('M12 13H23M12 19H20'),ink('M12 12H24V22H12Z')][col]
}

function assistant(key,row,col) {
  if(key==='mic') {
    const cap=[box(17,4,14,25,7),box(16,5,16,24,5),ink('M16 12a8 8 0 1 1 16 0V21a8 8 0 1 1-16 0Z'),
      box(17,4,14,25,7)+p('M17 13H22M17 19H22M27 13H31M27 19H31')][row]
    return cap+p(['M11 21a13 13 0 0 0 26 0M24 34V43M18 43H30','M10 17V21a14 14 0 0 0 28 0V17M24 35V43',
      'M11 25Q24 47 37 25M24 36V43M16 43H32','M10 21Q10 35 24 35T38 21M20 43H28M24 35V43'][col])
  }
  if(key==='audio'){
    const speaker=['M5 18H13L24 9V39L13 30H5Z','M4 17 10 17 22 7V41L10 31H4Z',
      'M5 18 23 9V39L5 30Z','M6 19H12L24 8V40L12 29H6Z'][row]
    return (row===1?ink(speaker):p(speaker))+p(['M31 17Q37 24 31 31M37 11Q48 24 37 37',
      'M31 20V28M37 14V34M43 19V29','M32 24H43M31 16 39 10M31 32 39 38','M32 13Q45 24 32 35'][col])
  }
  const frame=['',circle(24,24,20),box(5,5,38,38,11),ink('M24 3A21 21 0 1 1 23.99 3',.24)][row]
  const mark={
    close:[p('M10 10 38 38M38 10 10 38'),ink('M9 13 13 9 24 20 35 9 39 13 28 24 39 35 35 39 24 28 13 39 9 35 20 24Z'),
      p('M9 12 39 36M39 12 9 36'),p('M13 8 35 40M35 8 13 40')],
    check:[p('M6 24 18 36 42 12'),p('M6 27 19 35 41 12'),ink('M3 23 8 18 19 30 39 9 44 14 19 39Z'),p('M6 22 17 34Q30 18 42 13')],
    info:[dot(24,11,1.7)+p('M19 20H24V37M19 37H29'),dot(24,36,1.6)+p('M24 10V27'),
      p('M24 21V36')+dot(24,12,2),ink('M20 9H28L26 28H22Z')+dot(24,36,1.5)]
  }[key][col]
  return frame+g('translate(24 24) scale('+(row ? .64 : .91)+') translate(-24 -24)',mark)
}

export function glyph(key,o={}) {
  if(!Object.hasOwn(names,key)) key='check'
  const n=(o.n??choice(key))-1, row=Math.floor(n/4), col=n%4
  let drawing
  switch(key) {
    case 'wheel': drawing=wheel(row,col,o.off); break
    case 'seat': case 'ventilation': case 'recall': drawing=seat(key,row,col,o); break
    case 'window': drawing=pane(row,col,o); break
    case 'defog': drawing=demist(row,col); break
    case 'windshield': case 'rear_glass': drawing=screen(key,row,col); break
    case 'engine': case 'delta': case 'climate': drawing=temp(key,row,col,o); break
    case 'ac': case 'auto': case 'direction': case 'fan': case 'fan_delta': case 'hvac': drawing=airflow(key,row,col,o); break
    case 'trunk': case 'recirc': case 'roof': case 'shade': case 'spoiler': drawing=body(key,row,col,o); break
    case 'camera': case 'carplay': case 'range': drawing=display(key,row,col); break
    default: drawing=assistant(key,row,col)
  }
  const width=({window:76,spoiler:80,trunk:80,recirc:80,auto:68})[key]||48
  const type=key==='window'?' pane':key==='seat'||key==='ventilation'?' chair':''
  return '<svg aria-hidden="true" class="icon island-glyph'+type+'" data-symbol="'+key+'" data-variant="'+(n+1)+'" viewBox="0 0 '+width+' 48">'+drawing+'</svg>'
}
