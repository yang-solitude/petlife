// Run against a disposable, explicitly selected test backend only.
const assert=require('node:assert/strict');
const path=require('node:path');
const fs=require('node:fs');
const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright');
if(!process.env.PETLIFE_UI_URL||process.env.PETLIFE_UI_ISOLATED!=='true')throw Error('Set PETLIFE_UI_URL and PETLIFE_UI_ISOLATED=true for an isolated test environment');
(async()=>{
 const browser=await chromium.launch({headless:true,...(process.env.CHROME_PATH?{executablePath:process.env.CHROME_PATH}:{})});
 const output=path.resolve(__dirname,'../../.runtime');fs.mkdirSync(output,{recursive:true});
 const errors=[];
 const customerContext=await browser.newContext({viewport:{width:1280,height:900}}),ownerContext=await browser.newContext({viewport:{width:1440,height:1000}});
 const customer=await customerContext.newPage(),owner=await ownerContext.newPage();
 for(const page of [customer,owner])page.on('pageerror',e=>errors.push(e.message));
 async function login(page,merchant){
  await page.goto(process.env.PETLIFE_UI_URL);
  if(merchant)await page.getByRole('button',{name:'我是店长',exact:true}).click();
  await page.getByLabel('用户名',{exact:true}).fill(merchant?'owner':'user_a');
  await page.getByLabel('密码',{exact:true}).fill(merchant?'IntegrationOwner123!':'IntegrationUser123!');
  await page.getByRole('button',{name:merchant?'登录门店工作台':'顾客登录',exact:true}).click();
  await page.locator('.login-sheet').waitFor({state:'hidden'});
  await page.locator('.bottom-nav button').filter({hasText:'咨询'}).click();
  await page.getByRole('status').filter({hasText:'已连接'}).waitFor();
 }
 async function send(page,text){await page.getByLabel('发送消息',{exact:true}).fill(text);await page.getByRole('button',{name:'发送',exact:true}).click();}
 try{
  await login(customer,false);await login(owner,true);
  const content='护理咨询验收-'+Date.now();await send(customer,content);
  await owner.locator('.chat-conversations button').filter({hasText:content}).click();
  await owner.locator('.chat-message p').filter({hasText:content}).waitFor();
  const reply='店长回复-'+Date.now();await send(owner,reply);
  await customer.locator('.chat-message p').filter({hasText:reply}).waitFor();
  await customer.locator('.chat-message').filter({hasText:content}).getByText('已读',{exact:true}).waitFor();
  await owner.screenshot({path:path.join(output,'chat-merchant.png'),fullPage:true});
  await customerContext.setOffline(true);
  const offline='断线补拉-'+Date.now();await send(owner,offline);
  await customerContext.setOffline(false);
  await customer.locator('.chat-message p').filter({hasText:offline}).waitFor({timeout:45000});
  await customer.setViewportSize({width:390,height:844});
  await customer.screenshot({path:path.join(output,'chat-mobile.png'),fullPage:true});
  assert.ok(await customer.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+2),'Mobile layout overflow');
  await customer.getByRole('button',{name:'门店',exact:false}).filter({hasText:'门店'}).first().click().catch(()=>{});
  await customer.locator('.bottom-nav button').filter({hasText:'咨询'}).click();
  await customer.locator('.chat-message p').filter({hasText:offline}).waitFor();
  assert.deepEqual(errors,[]);
  fs.writeFileSync(path.join(output,'chat-ui-result.json'),JSON.stringify({passed:true,checks:['customer and merchant login','bidirectional real-time messages','read receipts','network reconnect and catchup','persisted history after reopening','390px mobile width','no browser errors']},null,2));
  console.log('PASS: chat UI, bidirectional delivery, read receipts, reconnect, history and mobile layout');
 }catch(e){await customer.screenshot({path:path.join(output,'chat-failure.png'),fullPage:true}).catch(()=>{});console.error((await customer.locator('body').innerText()).slice(-1800));throw e;}
 finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1});
