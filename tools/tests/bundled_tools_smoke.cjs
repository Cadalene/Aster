const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {pathToFileURL} = require('node:url');
const {chromium} = require('playwright');
const JSZip = require('jszip');
const root = path.resolve(__dirname, '../..');
const reports = path.join(root,'app/build/reports/bundled-tools');
const sourceReports = path.join(root,'app/build/reports/word-converter');
const assets = path.join(root,'app/src/main/assets');
const sample = process.env.ASTER_WORD_SAMPLE || path.resolve(root, '../../../设备取证示例.docx');
const sentinel = 'PRIVATE_PROJECT_SENTINEL_20261125';
async function extract(zip, folder) {
  fs.mkdirSync(folder,{recursive:true});
  for(const entry of Object.values(zip.files))if(!entry.dir){
    assert.ok(!entry.name.split('/').includes('..'));
    const file = path.join(folder,entry.name);fs.mkdirSync(path.dirname(file),{recursive:true});fs.writeFileSync(file,await entry.async('nodebuffer'));
  }
}
async function downloaded(page, action) {
  const pending = page.waitForEvent('download');await action();const result = await pending;
  await page.locator('#busy-overlay').waitFor({state:'hidden'});
  return JSZip.loadAsync(fs.readFileSync(await result.path()),{checkCRC32:true});
}
async function run() {
  fs.mkdirSync(reports,{recursive:true});
  const generatedTool = fs.readFileSync(path.join(root,'tools/word-to-browser/Aster-Word取证转换器.html'));
  assert.deepEqual(fs.readFileSync(path.join(assets,'project_tools.html')),generatedTool,'App asset must equal the complete standalone tool');
  const seed = await JSZip.loadAsync(fs.readFileSync(path.join(sourceReports,'sample-browser.zip')),{checkCRC32:true});
  const seedData = JSON.parse((await seed.file('data.js').async('string')).replace(/^window.EVIDENCE_EXPORT = /,'').trim().replace(/;$/,''));
  // Simulate the static files written by Android's exporter using the exact bundled APK assets.
  seed.file('index.html',fs.readFileSync(path.join(assets,'project_viewer.html')));
  seed.file('tools.html',fs.readFileSync(path.join(assets,'project_tools.html')));
  let folder = path.join(reports,'generation0');await extract(seed,folder);
  const browser = await chromium.launch({channel:process.env.PLAYWRIGHT_CHANNEL || 'chrome',headless:true});
  const errors=[],network=[];
  let previousLength=generatedTool.length;
  try {
    const context = await browser.newContext({acceptDownloads:true,viewport:{width:1440,height:1000}});
    context.on('page',p=>p.on('pageerror',error=>errors.push(error.message)));
    context.on('request',request=>{if(/^https?:/.test(request.url()))network.push(request.url());});
    for(let generation=1;generation<=3;generation++) {
      const viewer=await context.newPage();await viewer.goto(pathToFileURL(path.join(folder,'index.html')).href);
      assert.match(await viewer.locator('#project-tools-link').innerText(),/资料工具/);
      await viewer.screenshot({path:path.join(reports,`viewer-generation${generation}.png`)});
      const opened=context.waitForEvent('page');await viewer.locator('#project-tools-link').click();
      const tool=await opened;await tool.waitForLoadState();
      assert.equal(new URL(tool.url()).protocol,'file:');assert.equal(path.basename(new URL(tool.url()).pathname),'tools.html');
      assert.equal(await tool.locator('#word-input').count(),1);
      assert.equal(await tool.locator('#package-directory-input').count(),1);
      // The complete distributed tool remains capable of converting a new Word, not only editing the current project.
      if(generation===1){
        await tool.locator('#word-input').setInputFiles(sample);
        await tool.locator('#word-layout').waitFor();
        await tool.locator('#confirm-dialog [value="ok"]').click();
        await tool.locator('#busy-overlay').waitFor({state:'hidden'});
        assert.match(await tool.locator('#totals').innerText(),/2 台设备 · 33 个取证项 · 31 张图片/);
        await tool.locator('#reset-button').click();await tool.locator('#confirm-dialog [value="ok"]').click();
        await tool.locator('#confirm-dialog').waitFor({state:'hidden'});
      }
      await tool.locator('#package-directory-input').setInputFiles(folder);
      await tool.locator('#busy-overlay').waitFor({state:'hidden'});
      await tool.locator('[data-inline-name]').first().waitFor();
      const item=tool.locator('[data-inline-name="日志转发"]');
      const nextName=`日志转发-第${generation}轮`;
      const current = generation===1 ? item : tool.locator(`[data-inline-name="日志转发-第${generation-1}轮"]`);
      await current.fill(nextName);await tool.locator(`[data-inline-name="${nextName}"]`).press('Enter');
      assert.equal(await tool.locator(`[data-inline-name="${nextName}"]`).count(),1);
      assert.equal(await tool.locator('[data-action="undo"]').isEnabled(),true);
      await tool.locator(`[data-name-key="${nextName}"]`).setChecked(generation%2===1);
      await tool.locator('nav [data-tab="export"]').click();
      await tool.locator('#project-name').fill(`${sentinel}_${generation}`);await tool.locator('#project-name').press('Tab');
      // Embedded preview is for the project; the tool link is offered in the actual extracted browser package.
      await tool.locator('[data-action="preview-package"]').click();await tool.locator('#busy-overlay').waitFor({state:'hidden'});
      assert.equal(await tool.frameLocator('#preview-frame').locator('#project-tools-link').count(),0);
      await tool.locator('[data-action="close-preview"]').click();
      const output=await downloaded(tool,()=>tool.locator('[data-action="export-package"]').click());
      assert.ok(output.file('tools.html'));
      const html=await output.file('tools.html').async('string');
      assert.ok(html.includes('package-directory-input')&&html.includes('word-input')&&html.includes('data-inline-name'));
      assert.ok(!html.includes(sentinel),'Redistributed tools must not contain private project data');
      assert.ok(!html.includes('blob:file:')&&!html.includes('blob:null'),'Redistributed tools must not contain session object URLs');
      assert.ok(Buffer.byteLength(html)<previousLength+2048,'Repeated redistribution must not recursively embed a tool inside itself');
      previousLength=Buffer.byteLength(html);
      const data=JSON.parse((await output.file('data.js').async('string')).replace(/^window.EVIDENCE_EXPORT = /,'').trim().replace(/;$/,''));
      assert.deepEqual(data.summary,seedData.summary);
      for(const device of data.devices){
        const renamed=device.items.find(i=>i.name===nextName);assert.ok(renamed);assert.equal(renamed.isKeyScreenshot,generation%2===1);
        for(const photo of device.items.flatMap(i=>i.photos))assert.deepEqual(await output.file(photo.originalPath).async('nodebuffer'),await seed.file(photo.originalPath).async('nodebuffer'));
      }
      const bytes=await output.generateAsync({type:'nodebuffer',compression:'DEFLATE'});
      fs.writeFileSync(path.join(reports,`generation${generation}.zip`),bytes);
      folder=path.join(reports,`generation${generation}`);await extract(output,folder);
      await tool.close();await viewer.close();
    }
    assert.deepEqual(errors,[]);assert.deepEqual(network,[]);
    console.log('PASS: exact Android assets, file:// viewer entry, full Word and directory tools, edits/undo/key flags, three generations of redistribution, unchanged images, no private data/session URLs, bounded size and zero network requests');
    console.log('Redistributed tool size:',previousLength,'bytes');
  }finally{await browser.close();}
}
run().catch(error=>{console.error(error);process.exitCode=1;});
