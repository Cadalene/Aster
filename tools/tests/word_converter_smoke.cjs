// Run with the bundled Node runtime and NODE_PATH set to its node_modules directory.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const { pathToFileURL } = require('node:url');
const { chromium } = require('playwright');
const JSZip = require('jszip');
const root = path.resolve(__dirname, '../..');
const reportDir = path.join(root, 'app/build/reports/word-converter');
const tool = path.join(root, 'tools/word-to-browser/Aster-Word取证转换器.html');
const sample = process.env.ASTER_WORD_SAMPLE || path.resolve(root, '../../../设备取证示例.docx');
const sha = bytes => crypto.createHash('sha256').update(bytes).digest('hex');
const escapeXml = text => text.replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&apos;'})[c]);

async function fixture(png) {
  const zip = new JSZip();
  const p = (text, level, image = false) => `<w:p>${level == null ? '' : `<w:pPr><w:outlineLvl w:val="${level}"/></w:pPr>`}<w:r><w:t>${escapeXml(text)}</w:t>${image ? '<w:drawing><a:blip r:embed="image1"/></w:drawing>' : ''}</w:r></w:p>`;
  zip.file('word/document.xml', `<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main"><w:body>${
    p('防火墙一号',0)+p('日志转发：初始备注',1,true)+p('第二段备注',null)+p('日志外发：追加备注',1,true)+
    p('交换机一号',0)+p('日志转发：<script>throw Error("unsafe")</script>',1,true)
  }</w:body></w:document>`);
  zip.file('word/_rels/document.xml.rels', '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="image1" Target="media/photo.png" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image"/></Relationships>');
  zip.file('word/media/photo.png', png);
  return zip.generateAsync({type:'nodebuffer'});
}
async function waitReady(page) { await page.locator('#busy-overlay').waitFor({state:'hidden'}); }
async function confirmDialog(page) { await page.locator('#confirm-dialog[open]').waitFor(); await page.locator('#confirm-dialog [value="ok"]').click(); await page.locator('#confirm-dialog').waitFor({state:'hidden'}); }
async function tab(page, name) { await page.locator(`nav [data-tab="${name}"]`).click(); }
async function load(page, files) {
  await page.locator('#word-input').setInputFiles(files);
  if (files.name !== '损坏.docx') {
    await page.locator('#word-layout').waitFor();
    assert.equal(await page.locator('#word-layout').inputValue(), 'regular');
    await confirmDialog(page);
  }
  await waitReady(page);
}
async function download(page, action) { const pending = page.waitForEvent('download'); await action(); const d = await pending; return {download:d, bytes:fs.readFileSync(await d.path())}; }
async function packageCheck(bytes, original) {
  const zip = await JSZip.loadAsync(bytes, {checkCRC32:true});
  const js = await zip.file('data.js').async('string');
  assert.ok(js.startsWith('window.EVIDENCE_EXPORT = '));
  const data = JSON.parse(js.replace(/^window.EVIDENCE_EXPORT = /,'').trim().replace(/;$/,''));
  const manifest = JSON.parse(await zip.file('manifest.json').async('string'));
  assert.equal(manifest.format,'dengbao-evidence-project'); assert.equal(manifest.formatVersion,'1.2');
  assert.ok(zip.file('tools.html'), 'All newly created packages must include the full tool');
  assert.match(await zip.file('index.html').async('string'), /href="tools.html"/);
  assert.equal(data.schemaVersion, '1.2'); assert.equal(data.project.name,manifest.project.name);
  assert.deepEqual(data.summary, manifest.summary);
  assert.equal(new Set(data.devices.map(d=>d.name.trim().normalize('NFC').toLowerCase())).size,data.devices.length);
  const items = data.devices.flatMap(d=>d.items), photos=items.flatMap(i=>i.photos);
  assert.equal(items.length,manifest.summary.itemCount); assert.equal(photos.length,manifest.summary.photoCount);
  for(const device of data.devices) assert.equal(new Set(device.items.map(i=>i.name.trim().normalize('NFC').toLowerCase())).size,device.items.length);
  assert.equal(new Set(items.map(i=>i.id)).size,items.length);
  assert.equal(new Set(photos.map(p=>p.id)).size,photos.length);
  assert.equal(new Set(photos.map(p=>p.originalPath)).size,photos.length);
  for(const photo of photos) {
    const bytes=await zip.file(photo.originalPath).async('nodebuffer');
    assert.equal(sha(bytes),photo.sha256); assert.equal(bytes.length,photo.fileSize);
    if(original) assert.deepEqual(bytes,original);
    assert.ok((await zip.file(photo.thumbnailPath).async('nodebuffer')).length>0);
    const record=manifest.photos.find(p=>p.id===photo.id);
    assert.equal(record.sha256,photo.sha256);assert.equal(record.originalPath,photo.originalPath);assert.equal(record.fileSize,photo.fileSize);
  }
  const originals=Object.keys(zip.files).filter(n=>n.startsWith('originals/')&&!zip.files[n].dir);
  assert.equal(originals.length,photos.length);
  return {zip,data,manifest};
}
async function run() {
  fs.mkdirSync(reportDir,{recursive:true});
  const before=fs.readFileSync(sample), sourceZip=await JSZip.loadAsync(before), original=await sourceZip.file('word/media/image1.png').async('nodebuffer');
  const browser=await chromium.launch({channel:process.env.PLAYWRIGHT_CHANNEL || 'chrome',headless:true});
  const errors=[],network=[];
  try {
    const context=await browser.newContext({viewport:{width:1440,height:1000},acceptDownloads:true});
    context.on('request', r=>{if(/^https?:/.test(r.url()))network.push(r.url());});
    const page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));
    await page.goto(pathToFileURL(tool).href);
    await page.screenshot({path:path.join(reportDir,'empty.png')});
    await load(page,sample);
    assert.equal(await page.locator('#document-count').innerText(),'1');
    assert.match(await page.locator('#totals').innerText(),/2 台设备 · 33 个取证项 · 31 张图片/);
    await page.screenshot({path:path.join(reportDir,'import.png')});
    await tab(page,'review');
    assert.equal(await page.locator('.photo-thumb').count(),23);
    await page.screenshot({path:path.join(reportDir,'review.png')});
    await page.locator('[data-review-mode="source"]').click();
    assert.equal(await page.locator('.source-images img').count(),31);
    await page.locator('[data-action="review-doc"]').click();
    await page.locator('#source-pending').check();
    assert.equal(await page.locator('.source-row').count(),0);
    await page.locator('[data-review-mode="devices"]').click();
    const targetDevice=await page.locator('[data-edit="item-device"]').first().locator('option').nth(1).getAttribute('value');
    await page.locator('[data-edit="item-device"]').first().selectOption(targetDevice);
    assert.equal(await page.locator('.photo-thumb').count(),22);
    await page.locator(`[data-device="${targetDevice}"]`).click();
    assert.equal(await page.locator('.photo-thumb').count(),9,'Moving an item also moves its following image paragraphs');
    await page.locator('#undo-button').click();
    assert.equal(await page.locator('.photo-thumb').count(),8);
    await tab(page,'names');
    const rows=page.locator('[data-name-row]');
    const uniqueCount=await rows.count();assert.ok(uniqueCount<33);
    assert.equal(await page.locator('[data-name-row="日志转发"]').count(),1);
    const keyToggle=page.locator('[data-name-key="日志转发"]');
    assert.equal(await keyToggle.isChecked(),false);
    await keyToggle.check();
    await tab(page,'review');
    assert.equal(await page.locator('.item-card:has([data-edit="item-name"][value="日志转发"]) [data-edit="key"]').isChecked(),true);
    await page.locator('[data-device]').first().click();
    const firstLogKey=page.locator('.item-card:has([data-edit="item-name"][value="日志转发"]) [data-edit="key"]');
    assert.equal(await firstLogKey.isChecked(),true);
    await firstLogKey.uncheck();
    await tab(page,'names');
    assert.equal(await keyToggle.evaluate(input=>input.indeterminate),true,'Mixed device settings must show an indeterminate checkbox');
    await keyToggle.check();
    assert.equal(await keyToggle.evaluate(input=>input.indeterminate),false);
    assert.equal(await keyToggle.isChecked(),true);
    await keyToggle.uncheck();
    assert.equal(await keyToggle.isChecked(),false);
    await page.locator('#undo-button').click();
    assert.equal(await keyToggle.isChecked(),true,'Undo restores key screenshot settings for all matching records');
    await page.locator('[data-inline-name="日志外发"]').fill('日志转发');
    await page.locator('[data-inline-name="日志转发"]').last().press('Enter');
    await page.locator('[data-inline-name="设备时间"]').fill('时间同步');
    await page.locator('[data-inline-name="时间同步"]').last().press('Enter');
    await page.evaluate(()=>scrollTo(0,0));
    await page.screenshot({path:path.join(reportDir,'names.png')});
    assert.equal(await page.locator('[data-inline-name="日志外发"]').count(),0);
    assert.equal(await page.locator('[data-inline-name="设备时间"]').count(),0);
    assert.equal(await page.locator('#confirm-dialog[open]').count(),0,'Direct editing requires no Apply button or rename dialog');
    await page.locator('[data-action="undo"]').click();
    assert.equal(await page.locator('[data-name-row="设备时间"]').count(),1);
    assert.equal(await page.locator('[data-name-row="日志外发"]').count(),0,'Each completed edit has its own undo step');
    await page.locator('[data-action="undo"]').click();
    assert.equal(await page.locator('[data-name-row="日志外发"]').count(),1);
    await page.locator('[data-inline-name="日志外发"]').fill('日志转发');
    await page.locator('[data-inline-name="日志转发"]').last().press('Enter');
    await page.locator('[data-inline-name="设备时间"]').fill('时间同步');
    await page.locator('[data-inline-name="时间同步"]').last().press('Enter');
    assert.equal(await keyToggle.evaluate(input=>input.indeterminate),true,'A newly renamed item retains its previous key setting until explicitly unified');
    await keyToggle.check();
    const rules=await download(page,()=>page.locator('[data-action="save-rules"]').click());
    const ruleData=JSON.parse(rules.bytes.toString());assert.equal(ruleData.rules.length,2);
    fs.writeFileSync(path.join(reportDir,'sample-rules.json'),rules.bytes);
    await tab(page,'export');
    await page.locator('#project-name').fill('测试项目 <script>window.BAD=1</script>');
    await page.locator('#project-name').press('Tab');
    await page.locator('#accept-defaults').check();
    await page.locator('[data-action="approve-merges"]').click();await confirmDialog(page);
    await page.locator('[data-action="preview-package"]').click();await waitReady(page);
    const frame=page.frameLocator('#preview-frame');
    await frame.locator('.photo').first().waitFor();
    await frame.locator('.photo').first().click();await frame.locator('#modal-image').evaluate(i=>i.decode());
    await page.locator('[data-action="close-preview"]').click();
    await page.screenshot({path:path.join(reportDir,'export.png')});
    const output=await download(page,()=>page.locator('[data-action="export-package"]').click());await waitReady(page);
    const archive=await packageCheck(output.bytes,original);
    assert.deepEqual(archive.data.summary,{deviceCount:2,itemCount:27,photoCount:25});
    for(const device of archive.data.devices) {
      const log=device.items.find(i=>i.name==='日志转发');
      assert.equal(log.isKeyScreenshot,true,'Bulk key marking must reach every device in the exported ZIP');
      assert.equal(log.wordOrder,log.displayOrder);
      assert.ok(device.items.filter(i=>i.name!=='日志转发').every(i=>!i.isKeyScreenshot),'Unrelated items retain their settings');
    }

    const account=archive.data.devices[1].items.find(i=>i.name==='账号信息');
    assert.equal(account.note,'通过云管理平台单点登录。');
    assert.equal(archive.data.devices[1].items.find(i=>i.name==='SNMP服务').note,'未开启');
    assert.equal(archive.data.devices[1].items.find(i=>i.name==='地址限制').note,'仅允许云管理平台跳转登录。');
    // Round-trip an actual Aster-generated DOCX, including identical headings on different devices.
    const word = await download(page, () => page.locator('[data-action="export-word"]').click());
    const roundTrip = await context.newPage();
    roundTrip.on('pageerror', e => errors.push(e.message));
    await roundTrip.goto(pathToFileURL(tool).href);
    const generated = { name:'Aster.docx', mimeType:'application/vnd.openxmlformats-officedocument.wordprocessingml.document', buffer:word.bytes };
    await roundTrip.locator('#word-input').setInputFiles(generated);
    await roundTrip.locator('#word-layout').waitFor();
    assert.equal(await roundTrip.locator('#word-layout').inputValue(),'aster');
    assert.match(await roundTrip.locator('#word-outline').innerText(),/2 台设备/);
    await roundTrip.locator('#word-layout').selectOption('regular');
    await roundTrip.locator('#word-layout').selectOption('aster');
    await roundTrip.locator('#confirm-dialog button[value="cancel"]').first().click();
    await waitReady(roundTrip);
    assert.equal(await roundTrip.locator('#document-count').innerText(),'0');
    await roundTrip.locator('#word-input').setInputFiles(generated);
    await confirmDialog(roundTrip);
    await waitReady(roundTrip);
    await tab(roundTrip,'review');
    const expected = archive.data.devices.filter(d => d.items.some(i => i.isKeyScreenshot && i.photos.length));
    assert.equal(expected.length,2);
    for (const [index,device] of expected.entries()) {
      await roundTrip.locator('.tree-device').nth(index).click();
      assert.equal(await roundTrip.locator('[data-edit="device-name"]').inputValue(),device.name);
      const key = device.items.filter(i=>i.isKeyScreenshot && i.photos.length);
      assert.deepEqual(await roundTrip.locator('[data-edit="item-name"]').evaluateAll(nodes=>nodes.map(n=>n.value)), key.map(i=>i.name));
      assert.equal(await roundTrip.locator('.photo-thumb').count(), key.flatMap(i=>i.photos).length);
    }
    await tab(roundTrip,'export');
    assert.equal(await roundTrip.locator('#project-name').inputValue(),archive.data.project.name);
    await roundTrip.close();
    fs.writeFileSync(path.join(reportDir,'sample-browser.zip'),output.bytes);
    const unpack=path.join(reportDir,'sample-browser');fs.mkdirSync(unpack,{recursive:true});
    for(const entry of Object.values(archive.zip.files))if(!entry.dir){const dest=path.join(unpack,entry.name);fs.mkdirSync(path.dirname(dest),{recursive:true});fs.writeFileSync(dest,await entry.async('nodebuffer'));}
    const viewer=await context.newPage();viewer.on('pageerror',e=>errors.push(e.message));
    await viewer.goto(pathToFileURL(path.join(unpack,'index.html')).href);
    await viewer.locator('.photo').first().click();await viewer.locator('#modal-image').evaluate(i=>i.decode());
    await viewer.locator('#modal-close').click();await viewer.screenshot({path:path.join(reportDir,'generated-viewer.png')});
    await viewer.close();
    await page.setViewportSize({width:390,height:844});await tab(page,'names');
    assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
    await page.screenshot({path:path.join(reportDir,'mobile.png'),fullPage:true});

    // An independent synthetic document verifies inline images, appended notes, metadata edits, mapping reuse and XSS safety.
    const second=await context.newPage();second.on('pageerror',e=>errors.push(e.message));
    await second.goto(pathToFileURL(tool).href);
    const fixtureBytes=await fixture(original);
    await load(second,{name:'合成.docx',mimeType:'application/vnd.openxmlformats-officedocument.wordprocessingml.document',buffer:fixtureBytes});
    await tab(second,'review');
    const note=second.locator('[data-edit="note"]').first();assert.equal(await note.inputValue(),'初始备注\n\n第二段备注');
    await note.fill('编辑后的完整备注');await note.press('Tab');
    assert.equal(await second.locator('[data-edit="note"]').first().inputValue(),'编辑后的完整备注');
    await second.locator('[data-edit="conclusion"]').first().selectOption('noncompliant');
    await tab(second,'names');
    await second.locator('[data-select-name="日志外发"]').check();
    await second.locator('#unified-name').fill('日志转发');await second.locator('[data-action="unify-selected"]').click();
    assert.equal(await second.locator('[data-inline-name="日志外发"]').count(),0);
    await tab(second,'export');await second.locator('#accept-defaults').check();
    await second.locator('[data-action="approve-merges"]').click();
    assert.match(await second.locator('#confirm-body').innerText(),/合并为“不符合”/);await confirmDialog(second);
    const fixtureOutput=await download(second,()=>second.locator('[data-action="export-package"]').click());await waitReady(second);
    const fixtureArchive=await packageCheck(fixtureOutput.bytes,original);
    assert.deepEqual(fixtureArchive.data.summary,{deviceCount:2,itemCount:2,photoCount:2});
    assert.equal(fixtureArchive.data.devices[0].items[0].note,'编辑后的完整备注\n\n追加备注');
    assert.equal(fixtureArchive.data.devices[0].items[0].isCompliant,false);
    assert.match(fixtureArchive.data.devices[1].items[0].note,/<script>/);
    assert.equal(await second.evaluate(()=>window.BAD),undefined);

    const parserChecks=await second.evaluate(async b64=>{
      const bytes=Uint8Array.from(atob(b64),c=>c.charCodeAt(0));
      const parsed=await AsterWordCore.parseDocx(new File([bytes],'测试.docx'),'parser');
      const item=parsed.doc.blocks.find(b=>b.role==='item');
      const model=AsterWordCore.buildModel([parsed.doc]);
      const before=model.devices.reduce((s,d)=>s+d.items.reduce((n,i)=>n+i.images.length,0),0);
      item.role='device';
      const after=AsterWordCore.buildModel([parsed.doc]);
      let sizeError='';
      try{await AsterWordCore.parseDocx({name:'too-big.docx',size:AsterWordCore.MAX_FILE+1,arrayBuffer(){throw Error('must not allocate');}},'large');}catch(e){sizeError=e.message;}
      return {before,orphan:after.unresolved.some(r=>r.error&&r.error.includes('设备标题带有图片')),
        sizeError,note:AsterWordCore.appendNote('甲\n\n乙\n\n丙','乙')};
    },fixtureBytes.toString('base64'));
    assert.equal(parserChecks.before,3);assert.equal(parserChecks.orphan,true);
    assert.match(parserChecks.sizeError,/200 MiB/);assert.equal(parserChecks.note,'甲\n\n乙\n\n丙');

    // Rejected inputs must preserve the currently loaded work.
    const currentTotals=await second.locator('#totals').innerText();
    await load(second,{name:'损坏.docx',mimeType:'application/octet-stream',buffer:Buffer.from('bad zip')});
    assert.equal(await second.locator('#totals').innerText(),currentTotals);
    assert.match(await second.locator('#status').innerText(),/不是有效/);
    const traversal=new JSZip();traversal.file('../escape',Buffer.from('bad'));
    const traversalResult=await second.evaluate(async b64=>{
      try{AsterWordCore.inspectZip(Uint8Array.from(atob(b64),c=>c.charCodeAt(0)));return '';}catch(e){return e.message;}
    },(await traversal.generateAsync({type:'nodebuffer'})).toString('base64'));
    assert.match(traversalResult,/不安全路径/);
    const rulePage=await context.newPage();await rulePage.goto(pathToFileURL(tool).href);
    await rulePage.locator('#rules-input').setInputFiles({name:'rules.json',mimeType:'application/json',buffer:rules.bytes});
    await load(rulePage,{name:'合成.docx',mimeType:'application/octet-stream',buffer:fixtureBytes});
    await tab(rulePage,'names');assert.equal(await rulePage.locator('[data-name-row="日志外发"]').count(),0);
    assert.deepEqual(fs.readFileSync(sample),before,'The supplied Word must remain byte-for-byte unchanged');
    assert.deepEqual(errors,[]);assert.deepEqual(network,[],'Offline tool and generated viewer must make no network requests');
    console.log('PASS: original DOCX (31 references), two-level and Aster three-level preview, cancel and round trip, notes, unique name list, simultaneous batch rename, mixed key screenshot states, bulk key toggle/clear/undo and ZIP flags, explicit merges, scoped hash dedup, rules reuse, preview, offline ZIP viewing, original byte integrity, malformed ZIP rejection, XSS, mobile layout and zero network requests');
    console.log('Sample export:',path.join(reportDir,'sample-browser.zip'));
  }finally{await browser.close();}
}
run().catch(e=>{console.error(e);process.exitCode=1;});
