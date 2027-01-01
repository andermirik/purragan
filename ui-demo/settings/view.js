const at=(n,body,cls='')=>`<div data-at="${n}" class="${cls}">${body}</div>`


const eq=()=>`<div class="eq" data-at="0" aria-label="Эквалайзер Purragan, 10 полос">
<div class="eq-panel ${st.hidePlot?'hideplot':''}"><div class="eq-tabs"></div>
<div role="img" aria-label="График эквалайзера" class="eq-plot"></div>
<div class="eq-foot"><div class="eq-key">EQINPUT До обработки EQFORECAST Прогноз после обработки</div>
<div class="eq-note">10 полос включены · На каждый день</div>
${click(st.hidePlot?'Показать спектр':'Скрыть спектр',"flip('hidePlot')")}${click('Отменить','','',true)}</div></div></div>`

const note=descLine

let topic=0,isEditor=false
const pages={2:diagnostics,4:network,5:microphone,6:displayPage,7:vehicle,8:internet}
function show(p,t,state,editor){
 page=p;topic=t;st=state;isEditor=editor
 if(!editor)discard()
 paint(true)
}
function send(){parent.sync(st)}
function draw(){paint(false);send()}
function paint(jump){
 clearInterval(micTimer)
 const prev=jump?0:($('.scroll,.pair-hu .flow')?.scrollTop||0)
 const rail='<aside>'+click(icon('back',33)+'Purragan','parent.directory()','back')+nav.map(([title,img],i)=>{
  const id=parent.railFor.indexOf(i)
  return (i===6?'<div class="rule"></div>':'')+click(img+title,goTo(id,0),'link '+(id===page?'chosen':''))
 }).join('')+'</aside>'
 if(isEditor){
  HU.innerHTML=rail+'<main class="new">'+startEditor()+'</main>'
  chooseRace(draft.choice);return
 }
 if(page===3){
  HU.innerHTML=rail+'<main class="new updates">'+updates()+'</main>'
  return
 }
 if(page in pages){
  const title=nav[parent.railFor[page]][0]
  const header=page===7?'':`<header><h1>${title}</h1></header>`
  HU.innerHTML=rail+`<main class="new extra page-${page}">${header}${pages[page]()}</main>`
  showNames()
  const left=$('.pair-hu .flow')
  left.scrollTop=jump&&page===7&&topic===4?left.scrollHeight:prev
  return
 }
 HU.innerHTML=rail+'<main><div class="scroll">'+(page?'':eq())+at(page?0:1,settings(),'new')+'</div></main>'
 const sc=$('.scroll')
 if(page===0){
  sc.scrollTop=jump&&topic?sc.scrollHeight:prev
  sc.onscroll=()=>{
   const next=sc.scrollTop<sc.clientHeight*0.68?0:topic||1
   if(next!==topic){topic=next;parent.tracked(next)}
  }
 }
}
window.addEventListener('keydown',e=>{
 if(e.key==='Escape'&&isEditor)endRace(false)
 else if(e.key==='Escape'&&$('.infopop'))draw()
 else parent.keys(e)
})
reset()
Object.assign(st,defaultsHU)
parent.ready(st)

function moveLevel(event){
 const target=event.target
 if(!target.matches('.meters input:enabled')||event.changedTouches.length!==1)return
 event.preventDefault()
 const box=target.getBoundingClientRect()
 const edge=target.closest('.fader')?33:0
 const position=(box.bottom-edge-event.changedTouches[0].clientY)/(box.height-2*edge)
 const previous=target.value
 target.value=Number(target.min)+position*(target.max-target.min)
 if(previous!==target.value)target.dispatchEvent(new Event('input',{bubbles:true}))
 if(event.type==='touchend')target.dispatchEvent(new Event('change',{bubbles:true}))
}
for(const type of ['touchstart','touchmove','touchend'])HU.addEventListener(type,moveLevel,{passive:false})
