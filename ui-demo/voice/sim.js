// Synthetic state belongs to this tab. The only commit point is apply().
import {initial as cabin, zones, apply as applyCabin, label} from './cabin.js'

// The contract test compares these with tools7.py for the 281 panel.
export const climateRange=[18,32]
export const fanMax=8
export const seatMax=zone=>['rear_left','rear_right'].includes(zone)?2:3
const positions = () => Object.fromEntries(Object.keys(zones).map(z => [z,0]))
const names = {wheel:'Обогрев руля',windshield:'Электрообогрев лобового',rear_glass:'Обогрев заднего стекла',
  recirc:'Рециркуляция',hvac:'Климат',auto:'AUTO климата',ac:'Кондиционер',defog:'Обдув лобового'}
const elements = {roof:'Люк',shade:'Шторка',trunk:'Багажник',spoiler:'Спойлер'}
const modes = {open:'открытие',close:'закрытие',tilt:'проветривание',up:'выдвинут',down:'убран'}
const directions = {feet:'в ноги',face:'в лицо',feet_face:'в ноги и лицо',feet_glass:'в ноги и на лобовое'}
const groups = {front:['driver','passenger'],rear:['rear_left','rear_right'],all:Object.keys(zones)}
const where = {...zones,front:'Спереди',rear:'Сзади',all:'Все'}
export function initial(){
  return {...cabin(),speed:null,range:340,windows:positions(),levels:positions(),
    roof:'close',shade:'close',trunk:'close',spoiler:'down',screen:'home',
    fan:3,direction:'face',ventilation:0,windshield:false,rear_glass:false,
    recirc:false,hvac:true,auto:false,ac:false,defog:false}
}
function display({name,arguments:a}){
  if(Object.hasOwn(names,name))return names[name]+' · '+(a.state==='on'?'вкл.':'выкл.')
  if(Object.hasOwn(elements,name))return elements[name]+' · '+modes[a.state]
  switch(name){
    case 'window':return 'Окна · '+where[a.zone]+' · открытие '+a.percent+'%'
    case 'carplay':return 'Открыт CarPlay'
    case 'camera':return 'Круговой обзор 360°'
    case 'status':return a.item==='engine'?'Температура двигателя':'Запас хода'
    case 'delta':return label({name:'climate',arguments:a})
    case 'fan':return 'Вентилятор · '+a.level
    case 'fan_delta':return 'Изменение скорости вентилятора · '+(a.delta>0?'+':'')+a.delta
    case 'direction':return 'Обдув · '+directions[a.mode]
    case 'seat':case 'ventilation':
      return (name==='seat'?zones[a.zone]+' · подогрев':'Вентиляция кресла водителя')+' · '+({on:'вкл.',off:'выкл.'}[a.state]??a.state)
    case 'climate':case 'recall':return label({name,arguments:a})
    default:throw Error('Команда вне набора v7')
  }
}
export function describe(calls){
  if(calls===null)return 'Ошибка формата'
  return calls?.length?calls.map(display).join(' / '):'Без вызова'
}
export function apply(state,calls,stationary){
  const reject = message => ({state,changes:[],blocked:true,message})
  if(!calls?.length)return {state,changes:[],message:describe(calls),blocked:false}
  // No coercion or rounding. In particular null, false and "0" are not zero speed.
  if(calls.some(c=>c.name==='trunk' && c.arguments.state==='open') &&
    (stationary!==true || state.speed!==0)){
    return reject('Багажник не открыт. Нужна подтверждённая остановка в течение всей команды. Повторите запрос на стоянке.')
  }
  let next={...state,windows:{...state.windows},levels:{...state.levels}}
  const changes=[],lines=[]
  for(const call of calls){
    const {name,arguments:a}=call
    let field=name,message=display(call)
    if(Object.hasOwn(names,name)){
      next[field]=a.state==='on'
    }else if(Object.hasOwn(elements,name)){
      if(!(name==='spoiler'?['up','down']:name==='roof'?['open','close','tilt']:['open','close']).includes(a.state))
        return reject('Неизвестное положение')
      next[field]=a.state
    }else switch(name){
      case 'window':{
        const targets=groups[a.zone]??[a.zone]
        if(!Number.isInteger(a.percent)||a.percent<0||a.percent>100||
          !targets.every(z=>Object.hasOwn(zones,z)))return reject('Проверьте окно и степень открытия')
        for(const z of targets)next.windows[z]=a.percent
        field='windows'
        break
      }
      case 'carplay':case 'camera':field='screen';next.screen=name;break
      case 'status':{
        const value=next[a.item]
        if(!Number.isFinite(value)||(a.item==='range' && value<0))return reject('Показание недоступно')
        lines.push(message+' · '+value+(a.item==='engine'?' °C':' км'))
        continue
      }
      case 'seat':case 'ventilation':{
        const seats=name==='seat'
        const prev=seats?next.levels[a.zone]:next.ventilation
        const level=a.state==='off'?0:a.state==='on'?prev||1:Number(a.state)
        if(!Number.isInteger(level)||level<0||level>(seats?seatMax(a.zone):3)||
          (seats&&!Object.hasOwn(zones,a.zone)))return reject('Проверьте место и ступень')
        if(seats){
          next.levels[a.zone]=level
          next[a.zone]=level>0
          field='levels'
        }else next.ventilation=level
        break
      }
      case 'direction':
        if(!Object.hasOwn(directions,a.mode))return reject('Неизвестное направление обдува')
        next.direction=a.mode
        break
      case 'fan':case 'fan_delta':
        field='fan'
        if(name==='fan' ? !Number.isInteger(a.level)||a.level<1||a.level>fanMax :
            !Number.isInteger(a.delta)||!a.delta||Math.abs(a.delta)>=fanMax)return reject('Проверьте ступень вентилятора')
        next.fan=name==='fan'?a.level:Math.max(1,Math.min(fanMax,next.fan+a.delta))
        message='Вентилятор · '+next.fan
        break
      case 'climate':case 'delta':{
        field='climate'
        const [min,max]=climateRange
        const value=name==='climate'?a.degrees:a.delta
        if(!Number.isFinite(value)||!Number.isInteger(2*value)||
           (name==='climate'?value<min||value>max:!value||Math.abs(value)>max-min||!Number.isFinite(next.climate)))
          return reject('Проверьте температуру и шаг 0,5 °C')
        const target=name==='climate'?value:next.climate+value
        next.climate=Math.max(min,Math.min(max,target))
        message='Климат · '+next.climate+' °C'+(next.climate!==target?' (предел)':'')
        break
      }
      case 'recall':{
        field='active'
        const result=applyCabin(next,[call])
        next=result.state
        message=result.message
        break
      }
      default:return reject('Команда недоступна')
    }
    changes.push(field)
    lines.push(message)
  }
  return {state:changes.length?next:state,changes,message:lines.join(' / '),blocked:false}
}
