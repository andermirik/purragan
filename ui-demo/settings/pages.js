const artwork=ARTDATA
const defaultsHU={hotspot:1,applied:1,connectAuto:true,carName:'Purragan',join:false,phoneNet:0,
 gainAuto:true,dsp:12,dspSaved:-1,processing:0,micBus:0,channel:0,levels:[4,4,0,0],
 displayDock:1,displayRate:1,slots:[true,true,false],current:1,record:false,
 raceScreen:true,raceSound:true,launch:false,isg:0,apsta:false,client:false,zone:0}
Object.assign(icons,{time:'M12 3a9 9 0 1 1 0 18 9 9 0 1 1 0-18M12 7v5l4 2',
 display:'M2 5h20v13H2zM9 21h6M12 18v3',grid:'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
 pencil:'M4 16 17 3l4 4L8 20l-5 1zM14 6l4 4',speed:'M4 18a10 10 0 1 1 16 0M12 14l5-6M5 11h2m5-6v2m5 4h2',
 plug:'M6 3l4 4-4 4-4-4M7 6l3-3M8 16l8-8M14 17l3 3 4-4-3-3z'})
const button=(name,fn,primary=false,disabled=false)=>click(name,fn,'hu-action'+(primary?' hot':''),disabled)
const section=(label,ic,body)=>`<div class="chunk">${sect(label,ic)}${body}</div>`
const lead=(asset,title,desc)=>`<div class="lead"><img alt="" src="${artwork[asset]}"><div><h2>${title}</h2>${note(desc)}</div></div>`
const flow=(...parts)=>'<div class="flow">'+parts.join('')+'</div>'
const group=(...parts)=>'<div class="h-actions">'+parts.join('')+'</div>'
const columns=(a,b)=>'<div class="pair-hu">'+flow(a)+flow(b)+'</div>'
const stateLine=(key,value)=>`<div class="readout"><span>${key}</span><strong>${value}</strong></div>`
const goTo=(p,t)=>'parent.jump('+p+','+t+')'
const updateHU=values=>{Object.assign(st,values);draw()}

const modeNames=['ГУ · 2,4 ГГц','ГУ · 5 ГГц','Точка iPhone']
const zones=['Системный','Москва','Калининград','Екатеринбург','Новосибирск','Владивосток']
const vehicleName='<span class="vehicle-name"></span>'
function editName(){
 dialogHU('Имя машины',
  '<input class="car-input" aria-label="Имя машины" autocomplete="off" spellcheck="false">'+
  note('Так машина будет называться в Wi-Fi и Bluetooth. После смены имени CarPlay может переподключиться.'),
  button('Отмена','dismiss()')+button('Переименовать','commitName()',true),'rename')
 const input=$('.car-input')
 input.value=st.carName
 input.onkeydown=e=>{
  if(e.key==='Enter'&&!e.isComposing)commitName()
  if(e.key!=='Escape')e.stopPropagation()
 }
 input.focus({preventScroll:true})
 input.select()
}
function commitName(){
 const name=$('.car-input').value
 if(name.trim()&&name!==st.carName)updateHU({carName:name})
 else dismiss()
}
function showNames(){
 HU.querySelectorAll('.vehicle-name').forEach(el=>{el.textContent=st.carName;el.title=st.carName})
}
const networks=['iPhone','iPhone 2']
const dockLabels=['Авто','Слева','Снизу'], frameRates=['30 кадр/с','60 кадр/с']
const stylesMic=['Штатная','Эхоподавление','Направленная запись']
const isgModes=['Не менять','Выключено','Включено']
let micTimer
function dismiss(){clearInterval(micTimer);$('.demo-modal')?.remove()}
function dialogHU(title,body,actions='',extra=''){
 dismiss()
 $('main').insertAdjacentHTML('beforeend',`<div class="infopop demo-modal ${extra}"><article role="dialog" aria-label="${title}">
 <div class="between"><h2>${title}</h2>${click('×','dismiss()','x-close').replace('<button','<button aria-label="Закрыть"')}</div>
 ${body}${actions?'<div class="dialog-actions">'+actions+'</div>':''}</article></div>`)
}
function message(title,text){dialogHU(title,note(text),button('Закрыть','dismiss()'))}
function systemPage(n){
 const screens=[
 ['Штатные настройки ISG','На ГУ здесь откроется экран автомобиля с настройками старт-стопа.'],
 ['Wi-Fi на ГУ','Здесь открываются системные настройки Wi-Fi. В макете сеть не меняется.'],
 ['Права и состояние ADB','Отчёт на ГУ показывает доступные права и состояние службы. Данные автомобиля в макете недоступны.'],
 ['Проверка входа ADB','Проверка выполняется только на ГУ. В макете не нужны пароль и ключи.'],
 ['Пароль ADB shell','В макете нет сохранённых данных для удаления.'],
 ['Wi-Fi HAL','На ГУ здесь появится результат проверки поддержки одновременной работы точки доступа и клиента Wi-Fi.'],
 ['Запрос Wi-Fi у iPhone','Здесь появится ответ iPhone на запрос по iAP2. Макет не отправляет запросов.'],
 ['Проверка интернета','На ГУ проверяется доступность GitHub. В макете запрос не отправляется.'],
 ['Старт ADB','Изменение системной настройки доступно на ГУ. В макете служба не запускается.']
 ]
 message(...screens[n])
}
function phoneDialog(){
 dialogHU('Сеть iPhone',networks.map((s,i)=>link(s,st.phoneNet===i?'Выбрано':'Выбрать',`setParam('phoneNet',${i})`)).join('')+
 note('В макете используются примеры сетей. Пароль вводится только на ГУ.'))
}
function applyNet(){
 if(st.join)return updateHU({join:false})
 dialogHU('Применить настройки Wi-Fi?',note('CarPlay может переподключиться. Другие устройства могут потерять связь с точкой ГУ.'),
 button('Отмена','dismiss()')+button('Применить','updateHU({applied:st.hotspot})',true))
}
function network(){
 const phone=st.hotspot===2, name=phone?networks[st.phoneNet]:vehicleName
 const source=section('Источник Wi-Fi','wifi',switcher(modeNames,'hotspot')+note(phone?'ГУ подключится к точке доступа iPhone.':'Машина создаёт сеть для подключения iPhone.'))
 const access=phone?section('Точка доступа iPhone','gear',link('Сеть iPhone и пароль',name,'phoneDialog()')+toggle('Подключаться автоматически','connectAuto')):
 section('Точка доступа ГУ','gear',
  link('Пароль Wi-Fi','Изменить',"message('Пароль Wi-Fi','На ГУ откроется редактор пароля точки доступа. В макете ввод пароля не требуется.')"))
 const status=lead('network',st.join?'CarPlay приостановлен':st.applied===2?'Точка iPhone':'Точка ГУ включена',st.join?'ГУ использует интернет с iPhone.':modeNames[st.applied])+
 stateLine('Сеть',st.applied===2||st.join?networks[st.phoneNet]:vehicleName)+stateLine('Источник',st.applied===2||st.join?'iPhone':'Головное устройство')
 const apply=group(button(st.join?'Вернуться в CarPlay':st.hotspot===st.applied?'Проверить сеть':'Применить',st.join||st.hotspot!==st.applied?'applyNet()':"message('Проверка сети','В макете показан пример подключённой сети. Реальные параметры проверяются на ГУ.')",true))
 return columns(status+apply,source+access)
}
function displayPreview(){
 const bottom=st.displayDock===2
 return `<div class="dash-preview ${bottom?'lower':''}" aria-label="Пример расположения панели приложений">
 <div class="dock"><i>${icon('phone')}</i><i>${icon('music')}</i><i>${icon('talk')}</i>${icon('grid',28)}</div>
 <div class="mini-map"><svg viewBox="0 0 360 270" preserveAspectRatio="xMidYMid slice">
 <rect width="360" height="270" fill="#303941"/><path d="M265-10Q166 68 258 140T293 290" stroke="#264e71" stroke-width="57" fill="none"/>
 <path d="M0 50L120 0 185 50 30 134Z M17 196 89 153 145 236 76 274Z" fill="#304e45"/>
 <path d="M0 90L360 10 M0 132L360 50 M0 172L360 92 M0 219L360 137 M0 270L360 189 M45 0L103 270M126 0L187 270M300 0L360 260" stroke="#505862" stroke-width="8"/>
 <path d="M-5 196 383 107 M63-16 131 286" stroke="#71767e" stroke-width="13"/>
 <path d="M105 168 183 153 164 72 360 27" stroke="#448aff" fill="none" stroke-width="13" stroke-linejoin="round"/>
 <circle cx="105" cy="168" r="26" fill="#487cff" stroke="#fff" stroke-width="3"/><path d="M105 153l12 27-12-5-12 5z" fill="#fff" transform="rotate(74 105 168)"/>
 </svg></div>
 <div class="dash-right"><div>${icon('next',38)}<b>350 м</b></div><div>${icon('music',34)}<span></span><i>II</i></div></div></div>`
}
function chooseDock(n){setParam('displayDock',n)}
function chooseRate(n){setParam('displayRate',n)}
function displayPage(){
 const dock=section('Панель приложений','grid',radio(dockLabels,st.displayDock,'chooseDock'))
 const rate=section('Частота кадров','speed',(radio(frameRates,st.displayRate,'chooseRate'))+note(st.displayRate?'Плавнее прокрутка и анимация.':'Меньше нагрузка на ГУ.'))
 return columns(displayPreview(),dock+rate)
}
function selectSlot(n){
 if(!st.record)return updateHU({current:n})
 const occupied=st.slots[n]
 dialogHU((occupied?'Заменить профиль ':'Записать профиль ')+(n+1)+'?',note(occupied?'Прежнее положение кресла будет заменено текущим.':'В профиль сохранится текущее положение кресла.'),
 button('Отмена','dismiss()')+button(occupied?'Заменить':'Сохранить','writeSlot('+n+')',true))
}
function writeSlot(n){updateHU({slots:st.slots.map((v,i)=>v||i===n),current:n,record:false})}
function vehicle(){
 const seats=`<div class="chunk"><div class="between">${sect(st.record?'Запись положения':'Память кресла водителя','seat')}
 ${click(st.record?'Отмена':icon('pencil',28),"flip('record')",'edit-seat').replace('<button','<button aria-label="'+(st.record?'Отмена':'Запись положения')+'"')}</div>
 <div class="slots">${st.slots.map((v,i)=>click(`<b>${i+1}</b><span>${st.record?v?'Заменить':'Записать':!v?'Свободно':i===st.current?'Выбран':'Вызвать'}</span>`,'selectSlot('+i+')',i===st.current&&!st.record?'on':'',!v&&!st.record)).join('')}</div>
 ${note(st.record?'Выберите профиль для записи текущего положения.':'При выборе профиля кресло сразу начнёт движение.')}</div>`
 const auto=section('Автостарт-стоп · ISG','power',switcher(isgModes,'isg'))
 const raceBlock=section('Super Race','flag',toggle('Свой экран Super Race','raceScreen')+toggle('Звуковой эффект Super Race','raceSound'))
 const launch=section('Super Purr','speed',toggle('Launch Control при входе в Super Purr','launch')+note('Только на закрытой трассе. Если Purragan включит режим, при выходе он запросит выключение.'))
 const drive=`<div class="drive">${raceBlock}<img alt="" src="${artwork.race}"></div>`
 const identity=`<div class="chunk identity"><div class="between">${sect('Имя машины','car')}
 ${click(vehicleName+icon('pencil',27),'editName()','name-action').replace('<button','<button aria-label="Изменить имя машины"')}</div>
 ${note('Имя точки доступа Wi-Fi и имя Bluetooth меняются автоматически.')}</div>`
 return columns(seats+auto+identity,drive+launch)
}
const mixerLabels=['Усиление 1','Усиление 2','Вход 1','Каналы 1 и 2']
const dbs=['0 дБ','+6 дБ','+12 дБ','+18 дБ','+24 дБ','+30 дБ']
const mixerOptions=[dbs,dbs,['ADC1','ADC2','ADC3','ADC4'],['Без подмены','Через ADC2']]
let draftLevels
function mixChange(i){draftLevels[st.channel]=i;mixer()}
function mixChannel(i){st.channel=i;send();mixer()}
function mixSource(i){st.micBus=i;send();mixer()}
function measure(){
 clearInterval(micTimer)
 const m=$('.sample'),end=Date.now()+15000
 micTimer=setInterval(()=>{
  const left=Math.ceil((end-Date.now())/1000)
  m.style.setProperty('--level',left>0?(20+65*Math.random())+'%':'0%')
  m.textContent=left>0?'Пример · '+left+' с':'Демонстрация завершена'
  if(left<=0)clearInterval(micTimer)
 },140)
}
function mixer(first=false){
 if(first)draftLevels=[...st.levels]
 const changed=draftLevels.some((v,i)=>v!==st.levels[i])
 dialogHU('Проверка микрофона',radio(['Основной · MIC','Резервный · VR'],st.micBus,'mixSource')+
 `<div class="measure"><span class="sample">Уровень ГУ · пример</span>${button('Измерить 15 с','measure()')}</div>`+
 radio(mixerLabels,st.channel,'mixChannel')+radio(mixerOptions[st.channel],draftLevels[st.channel],'mixChange')+note('Демонстрация без доступа к микрофону.'),
 button('Вернуть','mixer(true)',false,!changed)+button(changed?'Применить':'Обновить',changed?'updateHU({levels:[...draftLevels]})':'mixer(true)',true),'mixer')
}
function microphone(){
 const active=st.dspSaved>=0,changed=st.dspSaved!==st.dsp
 const auto=section('Bluetooth и помощник','bt',toggle('Автоусиление микрофона','gainAuto')+note('Для тихого голоса добавляет 6 дБ к штатным 24 дБ.'))
 const dsp=section('Общий уровень DSP','wave',
 `<div class="gain"><input aria-label="Общий уровень DSP" type="range" min="0" max="20" style="--pct:${st.dsp*5}%" value="${st.dsp}" oninput="this.nextElementSibling.textContent=this.value;this.style.setProperty('--pct',this.value*5+'%')"  onchange="setParam('dsp',+this.value)"><b>${st.dsp}</b></div>`+
 group(button('Не менять','updateHU({dspSaved:-1})',!active)+button('Вернуть','updateHU({dsp:st.dspSaved})',false,!active||!changed)+button('Сохранить','updateHU({dspSaved:st.dsp})',true,!changed))+
 note('Эксперимент. Сохранённый уровень применяется при запуске ГУ и при подключении Bluetooth.'))
 const voice=section('Обработка голоса','talk',switcher(stylesMic,'processing')+note('Один профиль для Bluetooth и голосового помощника.'))
 const test=section('Проверка','mic',stateLine('Bluetooth','Подключён')+link('Проверить микрофон','Открыть','mixer(true)'))
 return columns(auto+dsp,voice+test)
}
function selectTest(n){updateHU({phoneNet:n,client:true})}
function testNetwork(){
 dialogHU('Сеть для теста',networks.map((s,i)=>link(s,'Выбрать','selectTest('+i+')')).join('')+note('Это примеры. Подключение не выполняется.'))
}
function internet(){
 const access=lead('wifi',st.join?'Интернет с iPhone':'Интернет без CarPlay',st.join?'CarPlay приостановлен. ГУ использует сеть '+networks[st.phoneNet]+'.':'На время подключения к iPhone сеанс CarPlay прервётся.')+
 group(button(st.join?'Переподключиться':'Подключиться к iPhone',st.join?'phoneDialog()':'updateHU({join:true,client:false})',!st.join)+(st.join?button('Вернуться в CarPlay','updateHU({join:false})',true):''))
 const tips=section('Если iPhone не виден','phone',note('Откройте «Режим модема» на iPhone. Включите «Разрешать другим» и оставьте экран открытым.')+note('Если сеть не появилась, включите «Максимальная совместимость».'))
 const test=section('Интернет во время CarPlay','wifi',toggle('Точка доступа и клиент Wi-Fi','apsta').replace("flip('apsta')","updateHU({apsta:!st.apsta,client:false})")+
 note('Эксперимент. Проверяйте на стоянке, соединение CarPlay может прерваться.')+
 link('Поддержка Wi-Fi HAL','Проверить','systemPage(5)')+(st.apsta?link('Запросить Wi-Fi у iPhone','iAP2','systemPage(6)')+link('Выбрать сеть для теста',st.client?networks[st.phoneNet]:'Выбрать','testNetwork()')+
 (st.client?link('Проверить интернет','GitHub','systemPage(7)')+group(button('Завершить тест и отключить Wi-Fi клиента','updateHU({client:false})')):''):''))
 return columns(access+tips,test)
}


function selectZone(){
 dialogHU('Часовой пояс ГУ',zones.map((s,i)=>link(s,i===st.zone?'Выбран':'','setParam(\'zone\','+i+')')).join(''))
}
function diagnostics(){
 const clock=section('Время CarPlay','time',link('Часовой пояс ГУ',zones[st.zone],'selectZone()')+note('При подключении часы ГУ синхронизируются с iPhone.'))
 const audio=check(), wheel=link('Кнопки громкости на руле','Службы Android','popup(2)'), mic=link('Микрофон','Проверить','mixer(true)')
 const net=section('Сеть','wifi',(st.applied===2?link('Сеть iPhone и пароль','Открыть','phoneDialog()'):link('Проверить сеть','Обновить',goTo(4,2)))+
 link('Настройки Wi-Fi на ГУ','Android','systemPage(1)'))
 const adb=section('Доступ к ГУ','plug',link('ADB после перезагрузки','Настроить','systemPage(8)')+link('Права и состояние ADB','Отчёт','systemPage(2)')+link('Проверка входа ADB','Проверить','systemPage(3)')+(st.hasPassword?link('Пароль ADB shell','Забыть','systemPage(4)'):''))
 return columns(section('Звук и управление','sound',audio+wheel+mic)+clock,net+adb)
}
