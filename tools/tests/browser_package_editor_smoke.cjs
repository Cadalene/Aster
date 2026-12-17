const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');
const JSZip = require('jszip');
const sharp = require('sharp');
const root = path.resolve(__dirname,'../..');
const reports = path.join(root,'app/build/reports/word-converter');
const tool = path.join(root,'tools/word-to-browser/Aster-Word取证转换器.html');
const digest = bytes => crypto.createHash('sha256').update(bytes).digest('hex');
async function buildFixture() {
  const sample = await JSZip.loadAsync(fs.readFileSync(path.join(reports,'sample-browser.zip')));
  const data = JSON.parse((await sample.file('data.js').async('string')).replace(/^window.EVIDENCE_EXPORT = /,'').trim().replace(/;$/,''));
  data.project.id=501;data.project.createdAt=1600000000123;data.project.name='既有取证项目';
  let photoNo=5000;
  const files=new Map();
  for(const [d,device] of data.devices.entries()) {
    device.id=(d+1)*11;device.createdAt=1600000000200+d;device.requiresEvidence=d===0;device.extraDeviceField='保留字段';
    for(const [i,item] of device.items.entries()) {
      item.id+=100; item.displayOrder=i*2;item.wordOrder=item.isKeyScreenshot && d===0?7:null;
      if(i===1 && d===1) { item.isKeyScreenshot=true; item.wordOrder=null; }
      item.verificationMethod='核查方式\n保留 <内容>';item.updatedAt=1610000000000+i;
      item.isTemporary=false;item.excludedFromProgress=i===2;
      if(i===1){item.isNotApplicable=true;item.isCompliant=true;item.isRecorded=true;}
      if(i===2){item.isNotApplicable=false;item.isCompliant=false;}
      for(const [j,photo] of item.photos.entries()) {
        const bytes=await sample.file(photo.originalPath).async('nodebuffer');
        photo.id=++photoNo;photo.createdAt=1620000000000+j;photo.sortOrder=j*3;
        photo.originalPath=`originals/设备${device.id}/photo${photo.id}.png`;photo.browserPath=photo.originalPath;
        photo.thumbnailPath=`thumbnails/${photo.id}.jpg`;
        files.set(photo.originalPath,bytes);files.set(photo.thumbnailPath,await sharp(bytes).jpeg().toBuffer());
      }
    }
  }
  // Keep an unsupported original and a separate standard JPEG browser copy, as Aster does for HEIC.
  const photo=data.devices[0].items[0].photos[0];const png=files.get(photo.originalPath);files.delete(photo.originalPath);
  photo.originalPath=`originals/设备${data.devices[0].id}/original.heic`;
  photo.browserPath='previews/original.jpg';photo.mimeType='image/heic';
  const heic=Buffer.from('opaque HEIC original bytes must stay unchanged');
  photo.fileSize=heic.length;photo.sha256=digest(heic);
  files.set(photo.originalPath,heic);files.set(photo.browserPath,await sharp(png).jpeg().toBuffer());
  const manifest={format:'dengbao-evidence-project',formatVersion:'1.2',exportedAt:new Date(data.exportedAt).toISOString(),
    project:{...data.project,createdAt:new Date(data.project.createdAt).toISOString()},summary:data.summary,
    photos:data.devices.flatMap(d=>d.items.flatMap(i=>i.photos.map(p=>({...p}))))};
  files.set('data.js',Buffer.from('window.EVIDENCE_EXPORT = '+JSON.stringify(data)+';\n'));
  files.set('manifest.json',Buffer.from(JSON.stringify(manifest)));
  // This is untrusted input HTML. The editor must always use its own bundled viewer.
  files.set('index.html',Buffer.from('<script>window.INPUT_HTML_EXECUTED=true;fetch("https://untrusted.invalid")</script>'));
  const folder=path.join(reports,'directory-source');fs.rmSync(folder,{recursive:true,force:true});fs.mkdirSync(folder,{recursive:true});
  for(const [name,bytes] of files){const dest=path.join(folder,name);fs.mkdirSync(path.dirname(dest),{recursive:true});fs.writeFileSync(dest,bytes);}
  return {folder,data,files};
}
async function confirm(page){await page.locator('#confirm-dialog[open]').waitFor();await page.locator('#confirm-dialog [value="ok"]').click();await page.locator('#confirm-dialog').waitFor({state:'hidden'});}
async function tab(page,name){await page.locator(`nav [data-tab="${name}"]`).click();}
async function load(page,folder){await page.locator('#package-directory-input').setInputFiles(folder);await page.locator('#busy-overlay').waitFor({state:'hidden'});}
async function run(){
  const source=await buildFixture();
  const browser=await chromium.launch({channel:process.env.PLAYWRIGHT_CHANNEL||'chrome',headless:true});
  const errors=[],requests=[];
  try{
    const context=await browser.newContext({acceptDownloads:true,viewport:{width:1440,height:1000}});
    context.on('request',r=>{if(/^https?:/.test(r.url()))requests.push(r.url());});
    const page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));
    await page.goto(pathToFileURL(tool).href);await load(page,source.folder);
    await page.locator('[data-inline-name="日志转发"]').waitFor();
    assert.match(await page.locator('#status').innerText(),/PC 浏览包已载入/);
    assert.equal(await page.locator('th').filter({hasText:'修改后的名称'}).count(),0);
    assert.equal(await page.locator('[data-action="apply-names"]').count(),0);
    assert.equal(await page.evaluate(()=>window.INPUT_HTML_EXECUTED),undefined);
    const log=page.locator('[data-inline-name="日志转发"]');
    await log.focus();await log.fill('');
    assert.equal(await log.getAttribute('aria-invalid'),'true');
    await log.pressSequentially('日志转发统一',{delay:15});
    assert.equal(await page.evaluate(()=>document.activeElement.value),'日志转发统一','Typing must keep focus');
    assert.equal(await page.locator('[data-inline-name="日志转发统一"]').evaluate(i=>i.selectionStart),6);
    await page.locator('[data-inline-name="日志转发统一"]').press('Enter');
    assert.equal(await page.locator('[data-inline-name="日志转发"]').count(),0);
    assert.equal(await page.locator('[data-inline-name="日志转发统一"]').count(),1);
    // One undo restores the complete name, not a single keystroke.
    await page.locator('[data-action="undo"]').click();
    assert.equal(await page.locator('[data-inline-name="日志转发"]').count(),1);
    assert.equal(await page.locator('[data-inline-name="日志转发统一"]').count(),0);
    // Simulate composition without replacing the active DOM input or its selection.
    await log.focus();
    await log.evaluate(input=>{
      const before=input;input.dispatchEvent(new CompositionEvent('compositionstart',{bubbles:true}));
      input.value='日志转发统一';input.setSelectionRange(3,3);
      input.dispatchEvent(new InputEvent('input',{bubbles:true,isComposing:true}));
      if(document.activeElement!==before)throw Error('IME focus lost');
      input.dispatchEvent(new CompositionEvent('compositionend',{bubbles:true,data:'统一'}));
    });
    assert.equal(await page.locator('[data-inline-name="日志转发统一"]').evaluate(i=>i.selectionStart),3);
    await page.locator('[data-inline-name="日志转发统一"]').press('Enter');
    const system=page.locator('[data-inline-name="系统信息"]');
    await system.fill('日志转发统一');
    assert.equal(await page.locator('[data-inline-name="日志转发统一"]').count(),2,'The active input remains stable until the edit finishes');
    await page.locator('h1').click();
    await page.waitForFunction(()=>document.querySelectorAll('[data-inline-name="日志转发统一"]').length===1);
    await page.locator('[data-action="undo"]').click();
    assert.equal(await page.locator('[data-inline-name="系统信息"]').count(),1,'Undo restores only the renamed records after regrouping');
    await page.locator('[data-name-key="日志转发统一"]').uncheck();
    await page.evaluate(()=>scrollTo(0,0));
    await page.screenshot({path:path.join(reports,'directory-names.png')});
    await tab(page,'review');
    const edited=page.locator('.item-card:has([data-edit="item-name"][value="日志转发统一"])');
    assert.equal(await edited.count(),1);
    assert.equal(await edited.locator('[data-edit="key"]').isChecked(),false);
    // Verify existing HEIC browser copy is used in review.
    await page.locator('.photo-thumb').first().click();await page.locator('#large-image').evaluate(i=>i.decode());
    await page.locator('[data-action="close-image"]').click();
    await tab(page,'export');
    assert.equal(await page.locator('#project-name').inputValue(),source.data.project.name);
    await page.locator('[data-action="preview-package"]').click();await page.locator('#busy-overlay').waitFor({state:'hidden'});
    await page.frameLocator('#preview-frame').locator('.photo').first().click();
    await page.frameLocator('#preview-frame').locator('#modal-image').evaluate(i=>i.decode());
    await page.locator('[data-action="close-preview"]').click();
    const pending=page.waitForEvent('download');await page.locator('[data-action="export-package"]').click();
    const downloaded=await pending;const bytes=fs.readFileSync(await downloaded.path());await page.locator('#busy-overlay').waitFor({state:'hidden'});
    const zip=await JSZip.loadAsync(bytes,{checkCRC32:true});
    const result=JSON.parse((await zip.file('data.js').async('string')).replace(/^window.EVIDENCE_EXPORT = /,'').trim().replace(/;$/,''));
    assert.deepEqual(result.project,source.data.project,'Project ID and creation date remain intact');
    for(const originalDevice of source.data.devices){
      const device=result.devices.find(d=>d.id===originalDevice.id);
      for(const field of ['name','typeName','createdAt','requiresEvidence','extraDeviceField'])assert.deepEqual(device[field],originalDevice[field],field);
      for(const originalItem of originalDevice.items){
        const item=device.items.find(i=>i.id===originalItem.id);assert.ok(item);
        for(const field of ['note','isCompliant','isNotApplicable','excludedFromProgress','isTemporary','verificationMethod','displayOrder','wordOrder'])assert.deepEqual(item[field],originalItem[field],`item ${item.id} ${field}`);
        if(originalItem.name==='日志转发'){
          assert.equal(item.name,'日志转发统一');assert.equal(item.isKeyScreenshot,false);
          assert.ok(item.updatedAt>originalItem.updatedAt);
        }else{assert.equal(item.name,originalItem.name);assert.equal(item.isKeyScreenshot,originalItem.isKeyScreenshot);assert.equal(item.updatedAt,originalItem.updatedAt);}
        assert.deepEqual(item.photos,originalItem.photos,'Photo IDs, ordering, paths and dates preserved');
        for(const photo of item.photos){
          assert.deepEqual(await zip.file(photo.originalPath).async('nodebuffer'),source.files.get(photo.originalPath));
          assert.deepEqual(await zip.file(photo.thumbnailPath).async('nodebuffer'),source.files.get(photo.thumbnailPath));
          if(photo.browserPath!==photo.originalPath)assert.deepEqual(await zip.file(photo.browserPath).async('nodebuffer'),source.files.get(photo.browserPath));
        }
      }
    }
    assert.deepEqual(result.summary,source.data.summary);
    const outManifest=JSON.parse(await zip.file('manifest.json').async('string'));
    assert.equal(outManifest.project.createdAt,new Date(source.data.project.createdAt).toISOString());
    assert.doesNotMatch(await zip.file('index.html').async('string'),/INPUT_HTML_EXECUTED/);
    fs.writeFileSync(path.join(reports,'directory-edited.zip'),bytes);
    // Reject a damaged or incomplete directory without replacing the existing edit.
    const beforeTotals=await page.locator('#totals').innerText();
    const originalPath=source.data.devices[0].items[0].photos[0].originalPath;
    fs.writeFileSync(path.join(source.folder,originalPath),'corrupted');
    await page.locator('#package-directory-input').setInputFiles(source.folder);await confirm(page);
    await page.locator('#busy-overlay').waitFor({state:'hidden'});
    await page.waitForFunction(()=>document.querySelector('#status').textContent.includes('完整性校验失败'));
    assert.match(await page.locator('#status').innerText(),/完整性校验失败/);
    assert.equal(await page.locator('#totals').innerText(),beforeTotals);
    await tab(page,'names');assert.equal(await page.locator('[data-inline-name="日志转发统一"]').count(),1);
    fs.writeFileSync(path.join(source.folder,originalPath),source.files.get(originalPath));
    const manifestPath=path.join(source.folder,'manifest.json'),manifestBytes=fs.readFileSync(manifestPath);fs.unlinkSync(manifestPath);
    await page.locator('#package-directory-input').setInputFiles(source.folder);await confirm(page);await page.locator('#busy-overlay').waitFor({state:'hidden'});
    await page.waitForFunction(()=>document.querySelector('#status').textContent.includes('缺少 manifest.json'));
    assert.match(await page.locator('#status').innerText(),/缺少 manifest.json/);
    assert.equal(await page.locator('[data-inline-name="日志转发统一"]').count(),1);fs.writeFileSync(manifestPath,manifestBytes);
    // Text in data.js must never be evaluated.
    const scriptPath=path.join(source.folder,'data.js'),dataBytes=fs.readFileSync(scriptPath);
    fs.writeFileSync(scriptPath,'window.EVIDENCE_EXPORT = {}; window.EXECUTED=true;');
    await page.locator('#package-directory-input').setInputFiles(source.folder);await confirm(page);await page.locator('#busy-overlay').waitFor({state:'hidden'});
    await page.waitForFunction(()=>document.querySelector('#status').textContent.includes('JSON'));
    assert.match(await page.locator('#status').innerText(),/JSON/);assert.equal(await page.evaluate(()=>window.EXECUTED),undefined);
    fs.writeFileSync(scriptPath,dataBytes);
    for(const [name,data] of source.files)assert.deepEqual(fs.readFileSync(path.join(source.folder,name)),data,'Input directory unchanged by editor');
    await page.setViewportSize({width:390,height:844});await tab(page,'names');
    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
    assert.deepEqual(errors,[]);assert.deepEqual(requests,[]);
    console.log('PASS: direct single-column name editing, live sync, IME/caret preservation, grouped undo, directory import, metadata and IDs, exact photo/thumbnail/browser-copy bytes, source directory unchanged, preview, new ZIP, corrupt/incomplete/script rejection, mobile and offline behavior');
  }finally{await browser.close();}
}
run().catch(error=>{console.error(error);process.exitCode=1;});
