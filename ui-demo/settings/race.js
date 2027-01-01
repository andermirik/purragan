const curves=PRESETCURVES,bands=PRESETBANDS,customIndex=race.length-1
icons.flag="M5 22V3m0 1q4-3 8-1t7 0v11q-3 2-7 0t-8 1m5-12v10m5-9v11M5 9q4-3 8-1t7 0"
const raceControl=()=>link("Профиль эквалайзера",race[st.race],"parent.jump(0,5)")
let draft
function discard(){draft=null}
function startEditor(){
 if(!draft)draft={choice:st.race,custom:[...(st.raceCurve||curves[0])]}
 return `<div class="race-editor">
 <header><h1>${icon('flag',35)}Super Race</h1><span>Эквалайзер · 10 полос</span>
 ${click('Отмена','endRace(false)','action')}${click('Сохранить','endRace(true)','action save-profile')}</header>
 <div class="profile-bar"></div>
 <div class="graph-zone"><svg class="curve-svg" viewBox="0 0 1494 374" aria-hidden="true"></svg>
 <div class="handles">${bands.map(([name,hz],i)=>`<input type="range" min="-12" max="12" step=".5" aria-label="${name}, ${hz}" oninput="editBand(${i},+this.value)" onfocus="focusBand(${i})" onpointerdown="focusBand(${i})">`).join('')}</div>
 </div>
 <div class="race-labels">${bands.map(([name])=>`<span>${name}</span>`).join('')}</div>
 <div class="race-footer"><span id="race-note"></span>${click(icon('undo',25)+'Сбросить правки','undoCurve()','action undo-curve')}</div>
 </div>`
}
function endRace(save){
 if(save){
  st.race=draft.choice
  if(st.race===customIndex)st.raceCurve=[...draft.custom]
  send()
 }
 draft=null
 parent.jump(0,5,false)
}
function valuesFor(n){return n===customIndex?draft.custom:curves[Math.max(0,n-1)]}
function chooseRace(n){
 draft.choice=n
 $('.profile-bar').innerHTML=radio(race,n,'chooseRace')
 redrawCurve()
}
function undoCurve(){draft.custom=[...(st.raceCurve||curves[0])];chooseRace(customIndex)}
function editBand(i,value){
 if(draft.choice!==customIndex){
  draft.custom=[...valuesFor(draft.choice)]
  draft.choice=customIndex
  $('.profile-bar').innerHTML=radio(race,customIndex,'chooseRace')
 }
 draft.custom[i]=value
 redrawCurve();focusBand(i)
}
function focusBand(i){
 const level=valuesFor(draft.choice)[i]
 $('#race-note').textContent=bands[i].join(' · ')+' · '+(level>0?'+':'')+String(level).replace('.',',')+' дБ'
}
function redrawCurve(){
 const values=valuesFor(draft.choice),x=i=>76+139*i+69.5,y=n=>187-13*n
 const points=values.map((v,i)=>[x(i),y(v)])
 let path='M76 '+y(values[0])+' H'+x(0)
 for(let i=1;i<points.length;i++){
  const [a,b]=points[i-1],[u,v]=points[i]
  path+=` C${a+56} ${b} ${u-56} ${v} ${u} ${v}`
 }
 path+=' H1466'
 $('.curve-svg').innerHTML=`<defs><linearGradient id="warm" x1="0" y1="0" x2="0" y2="1"><stop stop-color="#ff9957" stop-opacity=".27"/><stop offset="1" stop-color="#ff9957" stop-opacity="0"/></linearGradient></defs>
 ${[12,6,0,-6,-12].map(n=>`<text x="43" y="${y(n)+8}" fill="#b9b8ba" text-anchor="end" font-size="22">${n>0?'+':''}${n}</text><path d="M76 ${y(n)}H1466" stroke="${n?'#36363b':'#55555b'}"/>`).join('')}
 ${points.map(([a])=>`<path d="M${a} 25V349" stroke="#424246" stroke-dasharray="3 5"/>`).join('')}
 <path d="${path} V362H76Z" fill="url(#warm)"/><path d="${path}" stroke="#ffb377" stroke-width="4" fill="none"/>
 ${points.map(([a,b])=>`<circle cx="${a}" cy="${b}" r="14" fill="#fff5ec" stroke="#ffb377" stroke-width="2"/>`).join('')}`
 const handles=document.querySelectorAll('.handles input')
 handles.forEach((s,i)=>{s.value=values[i];s.setAttribute('aria-valuetext',values[i]+' дБ')})
 $('.undo-curve').disabled=draft.choice!==customIndex||draft.custom.every((v,i)=>v===(st.raceCurve||curves[0])[i])
 $('#race-note').textContent=draft.choice===0?'При включении Super Race останется обычный профиль.':draft.choice===customIndex?'Эта кривая действует только в Super Race. Обычный профиль сохранится.':'Перетащите точку, чтобы создать свой профиль для Super Race.'
}
