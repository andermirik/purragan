// The virtual cabin exists only in this tab. The only model input to apply() is final.
export const zones={driver:'Водитель',passenger:'Пассажир',rear_left:'Сзади слева',rear_right:'Сзади справа'}
export const slots=[1,2,3]
export function initial(){
  return {wheel:false,driver:false,passenger:false,rear_left:false,rear_right:false,
    climate:22,isg:false,engine:85,position:50,tilt:18,active:1,
    presets:[{position:50,tilt:18},{position:68,tilt:22},{position:35,tilt:14}]}
}
// Same range as the UNI-V prototype, shared by voice and manual controls.
export const climateRange=[16,30]
const signed=n=>n>0?'+'+n:String(n)
const mode=on=>on?'вкл.':'выкл.'
export function label(call){
  const {name,arguments:a}=call
  switch(name){
    case 'wheel':return 'Обогрев руля · '+mode(a.state==='on')
    case 'seat':return zones[a.zone]+' · обогрев '+mode(a.state==='on')
    case 'climate':return 'Климат · '+(a.delta===undefined?a.degrees:signed(a.delta))+' °C'
    case 'bass':return 'Бас · '+signed(a.delta)+' (только архив v6)'
    case 'isg':return 'Старт-стоп · '+mode(a.state==='on')
    case 'save':return 'Запись в профиль '+a.profile
    case 'recall':return 'Выбор профиля '+a.profile
    case 'status':return 'Запрос · '+({engine:'температура двигателя',wheel:'обогрев руля',isg:'старт-стоп',climate:'климат'})[a.item]
    case 'chat':return 'ChatGPT Voice · имитация запуска'
    default:throw Error('Неизвестный вызов')
  }
}
export function describe(calls){
  if(calls===null)return 'Ошибка формата'
  return calls.length?calls.map(label).join('  ·  '):'Без вызова'
}
export function apply(state,calls){
  if(!calls?.length)return {state,changes:[],message:describe(calls)}
  const next={...state,presets:state.presets.slice()}
  const changes=[],lines=[]
  for(const call of calls){
    const {name,arguments:a}=call
    let field=name,message=label(call)
    switch(name){
      case 'seat':case 'wheel':case 'isg':
        if(name==='seat'){
          if(!Object.hasOwn(zones,a.zone))throw Error('Неизвестное место')
          field=a.zone
        }
        next[field]=a.state==='on'
        break
      case 'climate':{
        const [min,max]=climateRange
        const target=a.degrees??next.climate+a.delta
        if(!Number.isFinite(target))throw Error('Не удалось определить температуру')
        if(a.degrees!==undefined && (target<min||target>max))throw Error(`Укажите температуру от ${min} до ${max} °C`)
        next.climate=Math.max(min,Math.min(max,target))
        message='Климат · '+next.climate+' °C'
        if(target!==next.climate)message+=' (предел)'
        break
      }
      case 'recall':case 'save':
        if(!slots.includes(a.profile))throw Error('Неизвестный профиль')
        if(name==='recall')Object.assign(next,next.presets[a.profile-1])
        else next.presets[a.profile-1]={position:next.position,tilt:next.tilt}
        next.active=a.profile;field='memory';break
      case 'status':
        field=a.item
        message={engine:'Двигатель · '+next.engine+' °C',climate:'Климат · '+next.climate+' °C',
                 isg:'Старт-стоп · '+mode(next.isg),wheel:'Обогрев руля · '+mode(next.wheel)}[a.item]
        break
      case 'chat':break
      default:throw Error('Команда недоступна на стенде')
    }
    changes.push(field)
    lines.push(message)
  }
  const allSeats=Object.keys(zones).every(zone=>changes.includes(zone))
  const group=allSeats && calls.every(c=>['seat','wheel'].includes(c.name) &&
    c.arguments.state===calls[0].arguments.state)
  const message=group ? (changes.includes('wheel')?'Все обогревы':'Обогрев всех сидений')+
    ' · '+mode(calls[0].arguments.state==='on') : lines.join('  /  ')
  return {state:next,changes,message}
}
