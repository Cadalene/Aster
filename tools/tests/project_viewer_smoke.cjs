const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');
const sharp = require('sharp');

const root = path.resolve(__dirname, '../..');
const reportDir = path.join(root, 'app/build/reports/pc-viewer');

async function run() {
  fs.mkdirSync(reportDir, { recursive: true });
  const photos = await Promise.all(['#2e43a8', '#2d8a57'].map(async (background, index) => {
    const bitmap = await sharp({ create: { width: 1600, height: 1200, channels: 3, background } })
      .composite([{ input: { create: { width: 400, height: 300, channels: 3, background: '#fffdf8' } }, left: 80, top: 80 }])
      .png().toBuffer();
    const uri = `data:image/png;base64,${bitmap.toString('base64')}`;
    return index === 0
      ? { id: index + 1, sortOrder: index, originalPath: 'originals/test.heic', browserPath: uri, thumbnailPath: uri }
      : { id: index + 1, sortOrder: index, originalPath: uri, thumbnailPath: uri };
  }));
  const data = {
    project: { name: 'PC Viewer Test', createdAt: Date.now() },
    exportedAt: Date.now(),
    devices: [{
      id: 1, name: 'Firewall 01', typeName: 'Firewall', createdAt: Date.now(),
      recordedCount: 3, totalCount: 4, missingKeyScreenshotCount: 0,
      items: [
        { id: 1, name: 'Policy', displayOrder: 0, isRecorded: true, isCompliant: true, isKeyScreenshot: true, photos },
        { id: 2, name: 'Empty', displayOrder: 1, isRecorded: false, isCompliant: true, photos: [] },
        { id: 3, name: 'Failed', displayOrder: 2, isRecorded: false, isCompliant: false, note: '', photos: [] },
        { id: 4, name: 'Not applicable', displayOrder: 3, isRecorded: true, isCompliant: true, isNotApplicable: true, photos: [] },
      ],
    }],
  };
  data.devices.push({
    id: 2, name: 'Switch 01', typeName: 'Switch', createdAt: Date.now(),
    recordedCount: 0, totalCount: 0, missingKeyScreenshotCount: 0, items: [],
  });
  const html = fs.readFileSync(path.join(root, 'app/src/main/assets/project_viewer.html'), 'utf8')
    .replace('<script src="data.js"></script>', `<script>window.EVIDENCE_EXPORT = ${JSON.stringify(data)};</script>`);
  const browser = await chromium.launch({ headless: true, channel: process.env.PLAYWRIGHT_CHANNEL || 'msedge' });
  try {
    const errors = [];
    const page = await browser.newPage({ viewport: { width: 1440, height: 900 } });
    page.on('pageerror', error => errors.push(error.message));
    await page.setContent(html);
    assert.equal(await page.title(), data.project.name);
    assert.equal(await page.locator('#project-tools-link').getAttribute('href'), 'tools.html');
    assert.equal(await page.locator('#project-tools-link').innerText(), '资料工具');
    const workspaceTop = await page.locator('.workspace').evaluate(element => element.getBoundingClientRect().top);
    assert.ok(workspaceTop <= 120, `Desktop header used ${workspaceTop}px`);
    assert.ok((await page.locator('.photo').first().boundingBox()).y < 300, 'Photos should be visible near the top');
    assert.equal(await page.locator('#type-picker').getAttribute('open'), null);
    await page.locator('#type-picker summary').click();
    await page.locator('[data-type-filter="Firewall"]').check();
    await page.locator('[data-type-filter="Switch"]').check();
    assert.match(await page.locator('#type-picker summary').innerText(), /已选 2/);
    assert.equal(await page.evaluate(() => document.activeElement.dataset.typeFilter), 'Switch');
    assert.notEqual(await page.locator('#type-picker').getAttribute('open'), null, 'Keep the panel open for multiple selections');
    assert.equal(await page.locator('.workspace').evaluate(element => element.getBoundingClientRect().top), workspaceTop, 'The filter panel must not push photos down');
    await page.locator('[data-type-filter="Switch"]').uncheck();
    await page.locator('[data-type-filter="Firewall"]').uncheck();
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#type-picker').getAttribute('open'), null);
    assert.equal(await page.locator('#type-picker summary').evaluate(element => element === document.activeElement), true);
    await page.locator('#project-info summary').click();
    assert.match(await page.locator('.project-info-panel').innerText(), /创建于/);
    await page.locator('#search').click();
    assert.equal(await page.locator('#project-info').getAttribute('open'), null);
    assert.equal(await page.locator('.item-section .badge').filter({ hasText: '关键截图' }).count(), 0);
    assert.equal(await page.locator('#modal-download').count(), 0);
    await page.locator('.photo').first().click();
    await page.locator('#modal-image').evaluate(image => image.decode());
    assert.equal(await page.locator('#modal-image').getAttribute('src'), photos[0].browserPath);
    const transform = () => page.locator('#modal-image').evaluate(image => {
      const matrix = new DOMMatrixReadOnly(getComputedStyle(image).transform);
      return { scale: matrix.a, x: matrix.e, y: matrix.f };
    });
    const viewport = await page.locator('#modal-viewport').boundingBox();
    const center = { x: viewport.x + viewport.width / 2, y: viewport.y + viewport.height / 2 };
    await page.mouse.move(center.x, center.y);
    for (let index = 0; index < 8; index++) await page.mouse.wheel(0, -120);
    await page.waitForFunction(() => new DOMMatrixReadOnly(getComputedStyle(document.getElementById('modal-image')).transform).a > 2);
    await page.mouse.down();
    await page.mouse.move(center.x + 100, center.y + 60, { steps: 5 });
    const dragged = await transform();
    assert.ok(Math.abs(dragged.x - 100) < 1, `Horizontal drag was ${dragged.x}px`);
    assert.ok(Math.abs(dragged.y - 60) < 1, `Vertical drag was ${dragged.y}px`);
    await page.mouse.move(center.x + 5000, center.y, { steps: 5 });
    await page.mouse.up();
    const clamped = await transform();
    const maxX = await page.locator('#modal-image').evaluate(image => {
      const scale = new DOMMatrixReadOnly(getComputedStyle(image).transform).a;
      return Math.max(0, (image.offsetWidth * scale - document.getElementById('modal-viewport').clientWidth) / 2);
    });
    assert.ok(Math.abs(clamped.x - maxX) < 1, `Drag edge was ${clamped.x}px; expected ${maxX}px`);
    await page.mouse.move(center.x, center.y);
    await page.screenshot({ path: path.join(reportDir, 'desktop-zoomed.png') });
    await page.keyboard.press('ArrowRight');
    assert.deepEqual(await transform(), { scale: 1, x: 0, y: 0 });
    assert.ok((await page.locator('#modal-caption').innerText()).includes('2'));
    await page.keyboard.press('ArrowLeft');
    assert.ok((await page.locator('#modal-caption').innerText()).includes('1'));
    for (let index = 0; index < 8; index++) await page.mouse.wheel(0, -120);
    await page.waitForFunction(() => new DOMMatrixReadOnly(getComputedStyle(document.getElementById('modal-image')).transform).a > 2);
    for (let index = 0; index < 20; index++) await page.mouse.wheel(0, 120);
    await page.waitForFunction(() => new DOMMatrixReadOnly(getComputedStyle(document.getElementById('modal-image')).transform).a === 1);
    assert.deepEqual(await transform(), { scale: 1, x: 0, y: 0 });
    await page.locator('#modal-close').click();
    assert.equal(await page.locator('#photo-modal').isVisible(), false);
    await page.locator('.photo').first().click();
    assert.deepEqual(await transform(), { scale: 1, x: 0, y: 0 });
    await page.keyboard.press('Escape');
    await page.screenshot({ path: path.join(reportDir, 'desktop-records.png') });
    await page.locator('#compliance').selectOption('compliant');
    assert.deepEqual(await page.locator('.item-title').allTextContents(), ['Policy']);
    await page.locator('#compliance').selectOption('noncompliant');
    assert.deepEqual(await page.locator('.item-title').allTextContents(), ['Failed']);
    await page.locator('#compliance').selectOption('notApplicable');
    assert.deepEqual(await page.locator('.item-title').allTextContents(), ['Not applicable']);
    await page.locator('#compliance').selectOption('all');
    assert.deepEqual(await page.locator('.item-title').allTextContents(), ['Policy', 'Empty', 'Failed', 'Not applicable']);
    await page.locator('#type-picker summary').click();
    await page.locator('[data-type-filter="Firewall"]').check();
    await page.locator('#search').click();
    assert.equal(await page.locator('.item-title').count(), 4);
    await page.locator('#compliance').selectOption('compliant');
    assert.deepEqual(await page.locator('.item-title').allTextContents(), ['Policy']);
    await page.locator('[data-mode="item"]').click();
    assert.equal(await page.locator('.item-title').filter({ hasText: 'Empty' }).count(), 0);
    await page.locator('[data-mode="device"]').click();
    await page.setViewportSize({ width: 1366, height: 768 });
    assert.ok((await page.locator('.content').boundingBox()).height >= 620, 'Keep enough preview space on a laptop');
    await page.setViewportSize({ width: 390, height: 844 });
    assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false);
    await page.locator('#type-picker summary').click();
    const filterBox = await page.locator('#type-filters').boundingBox();
    assert.ok(filterBox.x >= 0 && filterBox.x + filterBox.width <= 390, 'Mobile filters must fit the viewport');
    await page.keyboard.press('Escape');
    await page.locator('.photo').first().click();
    await page.locator('#modal-image').evaluate(image => image.decode());
    await page.screenshot({ path: path.join(reportDir, 'mobile-photo.png') });
    const closeBox = await page.locator('#modal-close').boundingBox();
    assert.ok(closeBox.x >= 0 && closeBox.x + closeBox.width <= 390 && closeBox.y + closeBox.height <= 844);
    const mobileViewport = await page.locator('#modal-viewport').boundingBox();
    assert.ok(mobileViewport.x >= 0 && mobileViewport.x + mobileViewport.width <= 390);
    await page.locator('#modal-close').click();
    const { pathToFileURL } = require('node:url');
    const relative = 'originals/Linux/服务器#01/图#1%.png';
    const target = path.join(reportDir,relative);
    fs.mkdirSync(path.dirname(target),{recursive:true});
    fs.writeFileSync(target,Buffer.from(photos[0].thumbnailPath.split(',')[1],'base64'));
    photos[0].browserPath = relative;
    photos[1].originalPath = 'originals/missing#2.png';
    const testHtml = fs.readFileSync(path.join(root,'app/src/main/assets/project_viewer.html'),'utf8')
      .replace('<script src="data.js"></script>', '<script>window.EVIDENCE_EXPORT = '+JSON.stringify(data)+';</script>');
    const testPath = path.join(reportDir,'hash-path.html');
    fs.writeFileSync(testPath,testHtml);
    await page.goto(pathToFileURL(testPath).href);
    await page.locator('.photo').first().click();
    await page.locator('#modal-image').evaluate(img=>img.decode());
    assert.equal(await page.locator('#modal-image').getAttribute('src'),relative.split('/').map(encodeURIComponent).join('/'));
    await page.keyboard.press('ArrowRight');
    await page.waitForFunction(()=>document.querySelector('#modal-caption').textContent.includes('缩略图'));
    await page.keyboard.press('Escape');
    await page.locator('[data-device-id="2"]').click();
    assert.doesNotMatch(await page.locator('#content').innerText(),/关键截图完整/);
    assert.deepEqual(errors, []);
    console.log('PASS: compact header, overlay type filtering and multi-select, project information, laptop preview space, blank defaults excluded from compliance, unrecorded failures included, # paths and thumbnail fallback, badges, removed download, wheel zoom, 1:1 drag, bounds, keyboard navigation, reset, responsive controls, no JS errors');
  } finally {
    await browser.close();
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
