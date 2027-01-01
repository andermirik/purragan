// Run with Playwright available in Node. File mode blocks all network access.
const {chromium}=require('playwright')
const {pathToFileURL}=require('node:url')
const assert=require('node:assert/strict')
const path=require('node:path')
const live=process.argv.includes('--live')
const clip=process.env.MIC_SAMPLE
const entry=live?'http://127.0.0.1:8778/demo':pathToFileURL(path.join(__dirname,'Purragan.html')).href
;(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROME,headless:true,
  args:clip?['--use-fake-ui-for-media-stream','--use-fake-device-for-media-stream','--use-file-for-fake-audio-capture='+path.resolve(clip)+'%noloop']:[]})
 try{
  const ctx=await browser.newContext({offline:!live,serviceWorkers:'block',viewport:{width:1360,height:856}})
  const errors=[]
  await ctx.route('**/*',route=>{
   const r=route.request()
   if(r.url()===entry&&r.method()==='GET')return route.continue()
   if(live&&new URL(r.url()).origin===new URL(entry).origin&&
      ['GET /api/health','POST /api/run',...(clip?['POST /api/audio','POST /api/vad']:[])].includes(r.method()+' '+new URL(r.url()).pathname))return route.continue()
   errors.push('Unexpected request '+r.method())
   return route.abort()
  })
  const p=await ctx.newPage()
  p.setDefaultTimeout(3500)
  p.on('pageerror',err=>{errors.push(err.message.slice(0,120));console.log(errors.at(-1),err.stack.split('\n')[1]?.slice(0,115))})
  p.on('console',m=>{if(m.type()==='error')console.log(m.text().slice(0,160))})
  await p.goto(entry)
  const tab=id=>p.locator('[data-tab="'+id+'"]').click()
  const shot=async label=>{
   if(process.env.SHOTS){
    await p.mouse.move(2,2)
    await p.waitForTimeout(240)
    await p.screenshot({path:path.join(process.env.SHOTS,label+'.png')})
   }
  }
  const hu=p.frameLocator('iframe[name="settingsView"]')
  const go=i=>hu.locator('.link').nth(i).click()
  await hu.locator('.slots').waitFor()
  await shot('Demo')
  assert.equal(await hu.locator('aside .link').count(),9)
  for(const i of [0,1,2,3,4,5,6,7,8]){
   await go(i)
   const clips=await hu.locator('.chooser, .flow, button').evaluateAll(nodes=>nodes.filter(n=>n.scrollWidth>n.clientWidth+4).map(n=>n.innerText.slice(0,20)))
   if(clips.length)console.log('overflow',i,clips)
  }
  await go(4)
  await hu.getByText('Снизу',{exact:true}).click()
  assert.equal(await hu.locator('.dash-preview.lower').count(),1)
  await go(7)
  await hu.getByText('Что нового',{exact:true}).click()
  await go(3)
  await shot('DemoFaders')
  assert.equal(await hu.locator('.fader .vert input').count(),3)
  await tab('icons')
  const icons=p.frameLocator('#icons')
  await icons.locator('#options button').first().waitFor()
  await shot('DemoIcons')
  assert.equal(await icons.locator('#options button').count(),16)
  const families=await icons.locator('aside a').count()
  for(let i=0;i<families;i++){
   await icons.locator('aside a').nth(i).click()
   assert.equal(await icons.locator('#options [data-variant]').count(),16)
  }
  console.log('icon families',families)
  await icons.locator('a[href="#window"]').click()
  await icons.locator('#options button').nth(3).click()
  assert.equal(await p.evaluate(()=>readIcon('window')),4)
  await tab('assistant')
  const a=p.frameLocator('#assistant')
  await a.locator('[data-quick="warm-pair"]').click()
  await a.locator('#hudResult').waitFor()
  await shot('DemoVoice')
  await a.locator('#hudDismiss').click()
  await a.locator('[data-quick="quarter"]').click()
  await a.locator('[data-choice="driver"]').click()
  await a.locator('#hudResult').waitFor()
  assert.match(await a.locator('#hudMessage').innerText(),/25%/)
  assert.equal(await a.locator('#hudIcon [data-symbol="window"]').getAttribute('data-variant'),'4')
  if(!live){
   const phrases=new Set()
   for(const group of ['dialog','comfort','climate','body']){
    await a.locator('#examples').selectOption(group)
    const buttons=a.locator('[data-quick]')
    for(let i=0;i<await buttons.count();i++){
     const item=buttons.nth(i)
     phrases.add((await item.textContent()).trim())
     await item.evaluate(b=>b.click())
     if(await a.locator('#question').isVisible())await a.locator('[data-choice]').first().evaluate(b=>b.click())
     assert.ok(await a.locator('#hudResult').isVisible())
     assert.notEqual(await a.locator('#timing').textContent(),'Стенд')
     await a.locator('#hudDismiss').evaluate(b=>b.click())
    }
   }
   assert.deepEqual(phrases,new Set(Object.keys(require('./voice/examples.json'))))
   console.log('quick tests',phrases.size)
  }
  if(live){
   await a.locator('#text').fill('Согрей руль')
   await a.locator('#text').press('Enter')
   await a.locator('#hudResult').waitFor()
   assert.match(await a.locator('#hudMessage').innerText(),/руля/)
  }
  if(clip&&live){
   await a.locator('#hudDismiss').click()
   const result=p.waitForResponse('**/api/audio',{timeout:10000})
   const reply=p.waitForResponse('**/api/run',{timeout:11500})
   await a.locator('#mic').click()
   const body=await (await result).json()
   assert.deepEqual(body.calls,[{name:'status',arguments:{item:'engine'}}])
   assert.ok((await (await reply).json()).pcm.length>0)
   await a.locator('#mic').click()
   await a.locator('#mic.recording').waitFor()
   await tab('icons')
   assert.equal(await a.locator('#mic.recording').count(),0)
   console.log('OK test audio, engine, speech, mic cancel')
  }
  await tab('settings')
  await go(1)
  await p.locator('#shortcut').click()
  await shot('DemoSound')
  await hu.getByText('Профиль эквалайзера',{exact:true}).click()
  await hu.locator('.race-editor').waitFor()
  assert.deepEqual(errors,[])
  console.log('OK',live?'v33':'offline')
 }finally{await browser.close()}
})().catch(err=>{console.error(err.stack.slice(0,600));process.exitCode=1})
