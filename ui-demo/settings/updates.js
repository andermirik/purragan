const releases=VERSIONS, sizes=[288000792,8241376], upNames=['Приложение','Голосовой пакет','История версий']
const upImages=['LOGOAPP','LOGOMIC','LOGOUP']
const sizeMB=n=>(n/1e6).toFixed(2).replace('.',',')+' МБ'
const upBtn=(s,fn,muted=false,disabled=false)=>click(s,fn,'up-btn'+(muted?' secondary':''),disabled)
const version=()=>st.upgrade?(st.from||releases[1][0]):releases[0][0]
function progressTick(percent){
 st.progress=percent
 const bar=$('progress')
 if(bar)bar.value=percent
 const status=$('.up-state.busy')
 if(status)status.textContent='Загрузка · '+percent+'%'
}
function upAction(op){
 const content={
  about:['Голосовой пакет · v33','Русский язык. Распознавание речи, обработка команд и озвучивание ответов работают на ГУ. Полная загрузка занимает '+sizeMB(sizes[0])+'. Для удаления пакета выключите помощника.','К помощнику'],
  remove:['Удалить голосовой пакет?','Для повторного включения помощника потребуется снова скачать '+sizeMB(sizes[0])+'.','Удалить'],
  pack:[st.pack===1?'Докачать голосовой пакет?':'Скачать голосовой пакет?',sizeMB(sizes[st.pack===1?1:0])+' по Wi-Fi. Точка доступа iPhone расходует мобильный трафик.',st.pack===1?'Докачать':'Скачать'],
  apk:['Скачать Purragan '+releases[0][0]+'?','Перед установкой приложение проверит файл и подпись. Голосовой пакет останется на месте.','Скачать'],
  install:['Установить Purragan '+releases[0][0]+'?','В этом макете установка имитируется.','Установить'],
  offline:['Нет Wi-Fi','Включите режим модема на iPhone. При подключении CarPlay временно отключится.','Повторить проверку'],
  locked:['Помощник включён','Чтобы удалить голосовой пакет, сначала выключите помощника.','К помощнику']
 }[op]
 $('.infopop')?.remove()
 $('main').insertAdjacentHTML('beforeend',`<div class="infopop up-confirm"><article><h2>${content[0]}</h2><p>${content[1]}</p><div class="end">${upBtn('Отмена','draw()',true)}${upBtn(content[2],op==='locked'||op==='about'?'parent.jump(1,0)':"parent.runUpdate('"+(op==='offline'?'check':op)+"')")}</div></article></div>`)
}
function upCard(i){
 const app=i===0,working=st.busy===(app?'apk':'pack'),pack=st.pack||0
 const title=app?'Purragan':'Голосовой пакет'
 const subtitle=app?'Версия '+version():'Русский язык · v33'
 let status=app?(st.upgrade?(st.verified?'Готово к установке':'Доступна '+releases[0][0]):st.offline?'Установлено':'Последняя версия'):['Установлен','Нужна докачка','Не установлен'][pack]
 let detail=app?'Остров помощника стал крупнее. В составных командах у каждого действия своя иконка.':pack===0?'Команды и голосовые ответы работают без интернета.':pack===1?'Осталось скачать только новые файлы. Установленные части сохранятся.':'Для распознавания команд и ответов без интернета. Загружается отдельно от APK.'
 let primary=app?(st.upgrade?st.verified?'Установить':'Скачать обновление':'Что нового'):pack?(pack===1?'Докачать':'Скачать')+' · '+sizeMB(sizes[pack===1?1:0]):st.enabled?'О пакете':'Удалить пакет'
 let op=app?(st.upgrade?st.verified?'install':'apk':'history'):pack?'pack':st.enabled?'about':'remove'
 if(st.offline&&app){detail='Нет Wi-Fi. Показаны сохранённые сведения о приложении.';primary='Нет Wi-Fi';op='offline'}
 if(working){primary='Остановить';status='Загрузка · '+st.progress+'%';detail=`<progress value="${st.progress}" max="100"></progress>`}
 const offer=st.upgrade&&app&&!st.offline
 if(offer&&!working)detail=changeSummary()
 const action=working?"parent.runUpdate('stop')":op==='history'?'parent.jump(3,2)':"upAction('"+op+"')"
 const disabled=!!st.busy&&!working
 const art=`<img alt="" src="data:image/png;base64,${upImages[i]}">`
 const tools=(pack===1&&!app&&!working?upBtn('Удалить части',"upAction('remove')",true,disabled):'')+upBtn(primary,action,(!app&&!pack)||(app&&!st.upgrade),disabled)+(offer&&!working?upBtn('Что нового','parent.viewNotes(true)',true,disabled):'')
 const label=`<div class="up-label"><h2>${title}</h2><p>${subtitle}</p></div>`
 const meta=`<div class="up-state ${working?"busy":""}">${!working&&(app?!st.upgrade&&!st.offline:!pack)?icon('ok',30):''}${status}</div><div class="up-text">${detail}</div><div class="up-buttons">${tools}</div>`
 return `<article class="up-card${offer?' offer':''}"><div class="up-intro">${art}${label}</div><div class="up-info">${meta}</div></article>`
}
function upHistory(){
 return `<div class="up-history" data-up="2">${releases.map(([id,n],i)=>`<details ${i===0?'open':''}><summary>Purragan ${id}${id===version()?'<small>Установлена</small>':''}</summary><p>${n}</p></details>`).join('')}</div>`
}
function updates(){
 if(parent.notesOpen&&st.upgrade)return releaseRange()
 const check=upBtn(icon('refresh',25)+(st.busy==='check'?'Проверяем…':st.checked&&!st.offline?'Проверено':'Проверить'),"parent.runUpdate('check')",true,!!st.busy)
 const head=`<header><h1>Обновления</h1>${topic===2?upBtn(icon('back',24)+'К обзору','parent.jump(3,0)',true):''}${check}</header>`
 if(topic!==2)return head+`<div class="up-double">${upCard(0)}${upCard(1)}</div><div class="up-more">${link('История версий','Все изменения','parent.jump(3,2)')}</div>`
 const content=topic===2?upHistory():upCard(topic)
 return head+'<div class="up-wide">'+content+'</div>'
}


const highlights={
 '1.15.45':['Составные команды','Если одно действие недоступно, помощник выполнит остальные независимые действия и покажет, что удалось сделать.'],
 '1.15.46':['ChatGPT и звонки в CarPlay','Удержание микрофона запускает ChatGPT. Кнопками на руле можно принять и завершить звонок. CarPlay подключается быстрее при готовом IPv4.'],
 '1.15.47':['Новый остров помощника','Остров стал на треть крупнее. У каждого действия своя иконка и подпись. Окна, вентилятор и температура показывают результат команды.']
}
function changes(){
 const stop=releases.findIndex(([id])=>id===version())
 return stop>0?releases.slice(0,stop).reverse():[]
}
function changeSummary(){
 const incoming=changes()
 if(incoming.length===1)return highlights[incoming[0][0]]?.[1]||incoming[0][1].split('\n')[0]
 return incoming.length===2?'Запуск ChatGPT с руля, управление звонками и новый остров помощника.':'Составные команды, звонки в CarPlay, запуск ChatGPT с руля и новый остров помощника.'
}
function openRelease(row){
 const list=row.parentNode
 for(const item of list.querySelectorAll('details'))if(item!==row)item.open=false
 requestAnimationFrame(()=>{
   const offset=row.getBoundingClientRect().top-list.getBoundingClientRect().top
   if(row.open)list.scrollTop+=offset
 })
}
function releaseRange(){
 const entries=changes()
 const action=st.verified?upBtn('Установить '+releases[0][0],"upAction('install')"):upBtn('Скачать обновление',"upAction('apk')")
 return `<header class="range-head">${click(icon('back',35),"parent.viewNotes(false)",'back-notes').replace('<button','<button aria-label="Назад"')}<h1>Что нового</h1><div class="range-versions">${version()}${icon('next',25)}<strong>${releases[0][0]}</strong></div>${action}</header>
 <div class="release-range">${entries.map(([id,text],index)=>{
 const [title,brief]=highlights[id]||['Изменения в приложении',text.split('\n')[0].replace(/^•\s*/, '')]
 const points=text.split('\n').map(s=>s.trim().replace(/^•\s*/,'')).filter(Boolean)
 return `<details class="release-entry"><summary onclick="openRelease(this.parentNode)"><span class="release-id">${id}</span><div class="release-body"><h2>${title}</h2><p>${brief}</p></div>${icon('down',30)}</summary><ul>${points.map(s=>'<li>'+s+'</li>').join('')}</ul></details>`
 }).join('')}</div>`
}
