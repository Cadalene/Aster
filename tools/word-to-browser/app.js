(function () {
  'use strict';
  const C = AsterWordCore, X = AsterWordExporter;
  const $ = selector => document.querySelector(selector);
  const esc = value => String(value ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
  const byId = id => state.docs.flatMap(d => d.blocks).find(b => b.id === id);
  const allBlocks = () => state.docs.flatMap(d => d.blocks);
  let state = { projectName: '', docs: [], approvedMerges: [], rules: [] };
  const assets = new Map(), history = [];
  let tab = 'import', reviewMode = 'devices', selectedDevice = null, selectedDoc = null, sourceOnlyPending = false;
  let nameQuery = '', unifiedName = '', selectedNames = new Set(), openNameDetails = new Set(), nameEdit = null, nameRenderTimer, pendingDevice = null;
  let imageGallery = { ids: [], index: 0, title: 'Word 内嵌图片' };
  let revision = 0, savedRevision = -1, busy = false, toastTimer, lastResult = '';
  let acceptDefaults = false, acceptWarnings = false;
  const model = () => C.buildModel(state.docs);
  const titleMap = { import: '导入文档', review: '核对与编辑', names: '统一取证项名称', export: '预览与导出' };
  const label = c => ({ compliant: '符合', noncompliant: '不符合', notApplicable: '不适用' })[c];
  function releaseAsset(asset) {
    for (const url of [asset.url, asset.thumbUrl, asset.browserUrl]) if (url) URL.revokeObjectURL(url);
  }
  function pruneAssets() {
    const retained = new Set();
    for (const snapshot of [state, ...history]) for (const doc of snapshot.docs) {
      for (const block of doc.blocks) for (const id of block.images) retained.add(id);
    }
    for (const [id, asset] of assets) if (!retained.has(id)) {
      releaseAsset(asset);
      assets.delete(id);
    }
  }
  function showImageAt(index) {
    if (!imageGallery.ids.length) return;
    imageGallery.index = (index + imageGallery.ids.length) % imageGallery.ids.length;
    const asset = assets.get(imageGallery.ids[imageGallery.index]);
    if (!asset) return;
    $('#image-dialog-title').textContent = imageGallery.title || 'Word 内嵌图片';
    $('#large-image').src = asset.browserUrl || asset.url;
    const total = imageGallery.ids.length;
    $('#image-nav').hidden = total <= 1;
    $('#image-counter').textContent = `${imageGallery.index + 1} / ${total}`;
  }
  function openPhotoDialog(photoId, trigger) {
    let ids = [];
    let index = 0;
    if (trigger?.dataset.photoGroup) {
      ids = trigger.dataset.photoGroup.split(',').filter(id => assets.has(id));
      index = Math.max(0, ids.indexOf(photoId));
    } else {
      const strip = trigger?.closest('.photo-strip, .source-images, .name-device-thumbs');
      if (strip) {
        const buttons = [...strip.querySelectorAll('[data-photo]')].filter(b => assets.has(b.dataset.photo));
        ids = buttons.map(b => b.dataset.photo);
        index = Math.max(0, buttons.indexOf(trigger));
      } else if (assets.has(photoId)) {
        ids = [photoId];
      }
    }
    if (!ids.length) return;
    imageGallery = { ids, index, title: trigger?.dataset.photoTitle || 'Word 内嵌图片' };
    showImageAt(index);
    $('#image-dialog').showModal();
  }
  function resetImageDialog() {
    $('#large-image').removeAttribute('src');
    $('#image-dialog-title').textContent = 'Word 内嵌图片';
    $('#image-nav').hidden = true;
    $('#image-counter').textContent = '';
    imageGallery = { ids: [], index: 0, title: 'Word 内嵌图片' };
  }
  function toast(message) {
    $('#toast').textContent = message; $('#toast').hidden = false;
    clearTimeout(toastTimer); toastTimer = setTimeout(() => { $('#toast').hidden = true; }, 5000);
    $('#status').textContent = message;
  }
  function mutate(fn, keepMerges = false, paint = true, keepWarnings = keepMerges) {
    finishNameEdit(false);
    const discarded = pushUndo();
    if (!keepMerges) state.approvedMerges = [];
    fn(); revision++; lastResult = '';
    if (discarded) pruneAssets();
    if (!keepWarnings) acceptWarnings = false;
    if (paint) render();
    else $('#undo-button').disabled = !history.length;
  }
  function pushUndo() { history.push(structuredClone(state)); return history.length > 25 && history.shift(); }
  function rememberRename(block, from, to, rules) {
    rules.set(C.normalize(block.originalName || from), { from: block.originalName || from, to });
    rules.set(C.normalize(from), { from, to });
    block.name = to;
  }
  function beginNameEdit(input) {
    if (nameEdit?.input === input) return;
    finishNameEdit(false);
    const group = C.uniqueNames(model()).find(g => g.key === input.dataset.inlineName);
    if (group) nameEdit = { input, ids: group.records.map(r => r.item.key), from: group.name, lastValid: group.name, changed: false };
  }
  function updateInlineName(input) {
    beginNameEdit(input);
    const edit = nameEdit;
    if (!edit) return;
    const name = C.cleanName(input.value);
    input.setAttribute('aria-invalid', String(!name || name.length > 200));
    if (!name || name.length > 200 || edit.lastValid === name) return;
    if (!edit.changed) { if (pushUndo()) pruneAssets(); edit.changed = true; }
    const rules = new Map(state.rules.map(r => [C.normalize(r.from), r]));
    edit.ids.forEach(id => { const block = byId(id); if (block) rememberRename(block, edit.from, name, rules); });
    state.rules = [...rules.values()].filter(r => r.from !== r.to);
    if (selectedNames.delete(C.normalize(edit.lastValid))) selectedNames.add(C.normalize(name));
    if (openNameDetails.delete(C.normalize(edit.lastValid))) openNameDetails.add(C.normalize(name));
    edit.lastValid = name; state.approvedMerges = []; revision++; lastResult = ''; acceptWarnings = false;
    const row = input.closest('[data-name-row]');
    row.dataset.nameRow = C.normalize(name); input.dataset.inlineName = C.normalize(name);
    const details = row.querySelector('[data-details-key]'); if (details) details.dataset.detailsKey = C.normalize(name);
    const checkbox = row.querySelector('[data-name-key]'); if (checkbox) checkbox.dataset.nameKey = C.normalize(name);
    const selection = row.querySelector('[data-select-name]'); if (selection) selection.dataset.selectName = C.normalize(name);
    const groups = C.uniqueNames(model());
    if ($('#name-count')) {
      const visible = document.querySelectorAll('[data-name-row]').length;
      $('#name-count').textContent = `${groups.length} 个唯一名称 · 当前显示 ${visible} 个`;
    }
    document.querySelectorAll('#undo-button,[data-action="undo"]').forEach(b => { b.disabled = false; });
    $('#status').textContent = `“${name}”已同步至 ${edit.ids.length} 处记录；输入完成后自动汇总同名行。`;
  }
  function finishNameEdit(paint = true) {
    clearTimeout(nameRenderTimer);
    if (!nameEdit) return;
    const edit = nameEdit; nameEdit = null;
    edit.input.value = edit.lastValid;
    edit.input.removeAttribute('aria-invalid');
    if (paint) render();
  }
  function undo() {
    finishNameEdit(false);
    if (!history.length || busy) return;
    state = history.pop(); pruneAssets(); revision++; selectedNames.clear(); lastResult = ''; render(); toast('已撤销上一步修改');
  }
  function confirm(title, html, ok = '确认应用') {
    $('#confirm-title').textContent = title;
    $('#confirm-body').innerHTML = html;
    $('#confirm-dialog [value="ok"]').textContent = ok;
    return new Promise(resolve => {
      const dialog = $('#confirm-dialog'); dialog.returnValue = '';
      dialog.addEventListener('close', () => resolve(dialog.returnValue === 'ok'), { once: true }); dialog.showModal();
    });
  }
  async function withBusy(message, fn) {
    if (busy) return;
    busy = true; $('#busy-overlay').hidden = false; $('#busy-message').textContent = message; $('#busy-progress').value = 0;
    try { await fn((value, text) => { $('#busy-progress').value = value; $('#busy-message').textContent = text || message; }); }
    catch (error) { console.error(error); toast(error.message || '操作失败，请检查文件后重试'); }
    finally { busy = false; $('#busy-overlay').hidden = true; }
  }
  function download(blob, name) {
    const uri = URL.createObjectURL(blob), a = document.createElement('a'); a.href = uri; a.download = name;
    document.body.append(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(uri), 60000);
  }
  const icon = {
    upload: '<svg class="ico ico-lg" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/><path d="M12 18v-6"/><path d="m9 15 3-3 3 3"/></svg>',
    plus: '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" aria-hidden="true"><line x1="12" y1="5" x2="12" y2="19"/><line x1="5" y1="12" x2="19" y2="12"/></svg>',
    folder: '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"/></svg>',
    arrow: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><line x1="5" y1="12" x2="19" y2="12"/><polyline points="12 5 19 12 12 19"/></svg>',
    info: '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="10"/><line x1="12" y1="16" x2="12" y2="12"/><line x1="12" y1="8" x2="12.01" y2="8"/></svg>',
    alert: '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>',
    device: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="2" y="3" width="20" height="14" rx="2"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/></svg>',
    doc: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/><line x1="16" y1="13" x2="8" y2="13"/><line x1="16" y1="17" x2="8" y2="17"/></svg>',
    search: '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/></svg>',
    undo: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 14L4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 5.5 5.5v0a5.5 5.5 0 0 1-5.5 5.5H11"/></svg>',
    check: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><polyline points="20 6 9 17 4 12"/></svg>',
    external: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"/><polyline points="15 3 21 3 21 9"/><line x1="10" y1="14" x2="21" y2="3"/></svg>',
    download: '<svg class="ico" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="7 10 12 15 17 10"/><line x1="12" y1="15" x2="12" y2="3"/></svg>',
    importRule: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4"/><polyline points="17 8 12 3 7 8"/><line x1="12" y1="3" x2="12" y2="15"/></svg>',
    saveRule: '<svg class="ico ico-sm" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M19 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h11l5 5v11a2 2 0 0 1-2 2z"/><polyline points="17 21 17 13 7 13 7 21"/><polyline points="7 3 7 8 15 8"/></svg>'
  };
  function intro(eyebrow, title, description, actions = '') {
    return `<div class="page-intro"><div><div class="eyebrow">${eyebrow}</div><h1>${title}</h1><p class="lead">${description}</p></div>${actions}</div>`;
  }
  function counts(m) { return { devices: m.devices.length, items: m.devices.reduce((s, d) => s + d.items.length, 0), photos: m.devices.reduce((s, d) => s + d.items.reduce((n, i) => n + i.images.length, 0), 0) }; }
  function empty() { return `<div class="panel empty-state"><div class="empty-icon">${icon.upload}</div>选择 Word 文档或导入 / 合并 PC 浏览包开始整理。<div class="empty-actions"><button class="button primary" data-action="choose-word">${icon.plus}<span>选择 Word 文件</span></button><button class="button secondary" data-action="choose-package-zip">${icon.folder}<span>导入/合并浏览包 (.zip)</span></button><button class="button secondary" data-action="choose-package">${icon.folder}<span>导入浏览包目录</span></button></div></div>`; }
  function render() {
    const prevTree = $('.tree-panel'), treeScroll = prevTree ? prevTree.scrollTop : 0;
    const prevTable = $('.table-scroll'), tableScroll = prevTable ? prevTable.scrollLeft : 0;
    if (pendingDevice && tab === 'review' && reviewMode === 'devices') { selectedDevice = pendingDevice; pendingDevice = null; }
    const m = model(), n = counts(m);
    $('#current-title').textContent = titleMap[tab]; $('#document-count').textContent = state.docs.length;
    const pendingBadge = $('#pending-count');
    if (pendingBadge) { pendingBadge.textContent = m.unresolved.length; pendingBadge.hidden = !m.unresolved.length; }
    $('#undo-button').disabled = !history.length; $('#reset-button').disabled = !state.docs.length;
    $('#totals').textContent = `${n.devices} 台设备 · ${n.items} 个取证项 · ${n.photos} 张图片`;
    document.querySelectorAll('[data-tab]').forEach(b => b.classList.toggle('active', b.dataset.tab === tab));
    $('#workspace').innerHTML = tab === 'import' ? renderImport(m) : !state.docs.length ? empty() : tab === 'review' ? renderReview(m) : tab === 'names' ? renderNames(m) : renderExport(m);
    document.querySelectorAll('[data-name-key]').forEach(input => { input.indeterminate = input.dataset.mixed === 'true'; });
    const nextTree = $('.tree-panel');
    if (nextTree && tab === 'review' && reviewMode === 'devices') nextTree.scrollTop = treeScroll;
    const nextTable = $('.table-scroll');
    if (nextTable && tab === 'names') nextTable.scrollLeft = tableScroll;
  }
  function renderImport(m) {
    return intro('LOCAL DOCUMENT CONVERTER', '整理取证资料与浏览包', '可从 Word 转换，也可导入并合并多个 PC 浏览包（.zip 或目录），整理后生成新浏览包或直接导出关键截图 Word。', state.docs.length ? `<button class="button primary" data-tab="review"><span>继续核对</span>${icon.arrow}</button>` : '') +
      `<div class="import-grid"><div><div class="drop-zone" id="drop-zone"><div class="upload-symbol">${icon.upload}</div><h2>选择或拖入 Word / PC 浏览包 (.zip)</h2><p>支持批量导入多份 Word，或一次多选 / 追加合并多个 PC 浏览包。</p><div class="drop-actions"><button class="button primary" data-action="choose-word">${icon.plus}<span>选择 .docx 文件</span></button><button class="button secondary" data-action="choose-package-zip">${icon.folder}<span>导入/合并浏览包 (.zip)</span></button><button class="button secondary" data-action="choose-package">${icon.folder}<span>导入/追加浏览包目录</span></button></div><div class="drop-chips"><span class="drop-chip">支持 .docx / 浏览包 .zip 批量拖入</span><span class="drop-chip">多包合并自动重排编号避免冲突</span><span class="drop-chip">支持直接导出关键截图 Word</span></div></div>
      ${state.docs.length ? `<section class="panel section-gap"><div class="panel-title"><h3>已载入的资料</h3><span class="tag blue">${state.docs.length} 份</span></div><ul class="file-list">${state.docs.map(doc => {
        const ds = m.devices.filter(d => d.docId === doc.id), pending = m.unresolved.filter(r => r.doc.id === doc.id).length;
        return `<li class="file-row"><span class="file-icon ${doc.kind === 'browser' ? 'pkg' : ''}">${doc.kind === 'browser' ? '浏览包' : 'DOCX'}</span><div class="file-main"><strong>${esc(doc.name)}</strong><p>${(doc.size / 1024).toFixed(1)} KiB · ${ds.length} 台设备 · ${doc.blocks.reduce((s, b) => s + b.images.length, 0)} 处图片引用</p></div><span class="tag ${pending ? 'orange' : 'green'}">${pending ? `${pending} 处待核对` : '已识别'}</span><button class="button secondary small" data-action="source-doc" data-id="${esc(doc.id)}">查看</button><button class="button secondary small" data-action="remove-doc" data-id="${esc(doc.id)}">移除</button></li>`;
      }).join('')}</ul></section>` : ''}</div><aside class="panel how-it-works"><div class="how-header"><h3>从资料到交付成果</h3><span>3 STEPS</span></div><div class="how-timeline"><div class="how-step"><span class="how-number">01</span><div><h3>导入 Word 或合并浏览包</h3><p>自动提取设备、取证项与图片，或合并多份 PC 浏览包到同一项目。</p></div></div><div class="how-step"><span class="how-number">02</span><div><h3>核对设备与统一名称</h3><p>集中改名与标记关键截图，同名设备一键合并或改名区分。</p></div></div><div class="how-step"><span class="how-number">03</span><div><h3>导出浏览包或 Word</h3><p>生成兼容 Aster 1.11 的标准 ZIP，也可直接导出关键截图 .docx。</p></div></div></div></aside></div><div class="info-line">${icon.info}<span>原文档及浏览包目录保持不变。Word 图片保留内嵌字节；已有浏览包保留原图与日期，合并编辑后另存为新文件。</span></div>`;
  }
  function renderDeviceDetail(m, device) {
    return `<div class="device-fields"><div class="device-form"><label><span class="field-label">设备名称（项目内唯一）</span><input class="input" data-edit="device-name" data-id="${esc(device.key)}" value="${esc(device.name)}"></label><label><span class="field-label">设备类型</span><input class="input" list="device-types" data-edit="device-type" data-id="${esc(device.key)}" value="${esc(device.typeName)}"></label></div><datalist id="device-types">${['态势感知','防火墙','交换机','服务器','探针','漏洞扫描','堡垒机','未分类设备'].map(t => `<option value="${t}">`).join('')}</datalist></div>${device.items.length ? device.items.map((item, index) => renderItem(m, device, item, index)).join('') : '<div class="empty-state">此设备下没有取证项。请在原文核对中调整段落归属。</div>'}`;
  }
  function selectDevice(key) {
    const m = model();
    const device = m.devices.find(d => d.key === key);
    if (!device) return;
    selectedDevice = device.key;
    const panel = $('#device-detail'), buttons = document.querySelectorAll('.tree-device');
    if (panel && buttons.length) {
      buttons.forEach(b => b.classList.toggle('active', b.dataset.device === selectedDevice));
      panel.innerHTML = renderDeviceDetail(m, device);
      const rect = panel.getBoundingClientRect();
      if (rect.top < 78) window.scrollTo({ top: Math.max(0, window.scrollY + rect.top - 82) });
      return;
    }
    render();
  }
  function renderReview(m) {
    const modeButtons = `<div class="switcher"><button data-review-mode="devices" class="${reviewMode === 'devices' ? 'active' : ''}">${icon.device}<span>设备视图</span></button><button data-review-mode="source" class="${reviewMode === 'source' ? 'active' : ''}">${icon.doc}<span>原文核对</span></button></div>`;
    let content = intro('REVIEW & ORGANIZE', '核对设备与取证项', '可以调整设备类型、名称与取证项归属。无法确定的段落请在原文核对中确认。', modeButtons);
    if (m.unresolved.length) content += `<div class="notice">${icon.alert}<div class="notice-body"><strong>${m.unresolved.length} 处待核对</strong> · 标题归属不明确，或存在尚未归入取证项的内容。</div><button class="button secondary small" data-action="pending-source"><span>查看待核对内容</span>${icon.arrow}</button></div>`;
    if (m.duplicateDevices.length) content += `<div class="notice error">${icon.alert}<div class="notice-body">项目中存在 ${m.duplicateDevices.length} 组同名设备。仅同名且同类型的设备可合并，剩余重名设备需改名后导出。<ul>${m.duplicateDevices.map(group => `<li>${esc(group[0].name)}：${group.map(d => esc(d.typeName)).join('、')}</li>`).join('')}</ul></div>${m.mergeableDevices.length ? '<button class="button secondary small" data-action="merge-duplicate-devices">合并同名同类型设备</button>' : ''}</div>`;
    if (reviewMode === 'source') return content + renderSource(m);
    if (!m.devices.some(d => d.key === selectedDevice)) selectedDevice = m.devices[0]?.key;
    const device = m.devices.find(d => d.key === selectedDevice);
    const tree = `<aside class="panel tree-panel"><div class="tree-title"><span>设备列表</span><span class="tag blue">${m.devices.length}</span></div>${state.docs.map(doc => {
      const ds = m.devices.filter(d => d.docId === doc.id);
      return ds.length ? `<div class="tree-doc">${esc(doc.name)}</div>${ds.map(d => `<button class="tree-device ${selectedDevice === d.key ? 'active' : ''}" data-device="${esc(d.key)}">${esc(d.name)}<small>${esc(d.typeName)} · ${d.items.length} 个取证项</small></button>`).join('')}` : '';
    }).join('')}</aside>`;
    if (!device) return content + `<div class="notice">${icon.alert}<div class="notice-body">尚未指定设备。请在原文核对中把对应段落设为“设备标题”。</div></div>`;
    return content + `<div class="review-layout">${tree}<section class="panel" id="device-detail">${renderDeviceDetail(m, device)}</section></div>`;
  }
  function renderItem(m, device, item, index) {
    const collision = m.collisions.find(c => c.items.some(i => i.key === item.key));
    const noteRows = item.note ? Math.min(8, Math.max(2, item.note.split('\n').length)) : 1;
    return `<article class="item-card" data-item-card="${esc(item.key)}" data-conclusion="${esc(item.conclusion)}"><div class="item-header"><span class="item-number">${String(index + 1).padStart(2, '0')}</span><input class="input" aria-label="取证项名称" data-edit="item-name" data-id="${esc(item.key)}" value="${esc(item.name)}">${collision ? `<span class="tag ${state.approvedMerges.includes(collision.key) ? 'blue' : 'orange'}">${state.approvedMerges.includes(collision.key) ? '待导出时合并' : '同设备重名'}</span>` : ''}</div><div class="item-meta"><label>归属 <select data-edit="item-device" data-id="${esc(item.key)}">${m.devices.map(d => `<option value="${esc(d.key)}" ${d.key === device.key ? 'selected' : ''}>${esc(d.name)}</option>`).join('')}</select></label><label class="conclusion-pill">结论 <select data-edit="conclusion" data-id="${esc(item.key)}">${conclusionOptions(item.conclusion)}</select></label><label class="key-pill"><input type="checkbox" data-edit="key" data-id="${esc(item.key)}" ${item.isKeyScreenshot ? 'checked' : ''}>关键截图项</label><span class="tag">${item.images.length} 张图片</span></div><div class="note-editor"><textarea rows="${noteRows}" placeholder="文字备注（选填）" aria-label="文字备注" data-edit="note" data-id="${esc(item.key)}">${esc(item.note)}</textarea></div>${item.images.length ? `<div class="photo-strip">${item.images.map((id, i) => photoButton(id, i + 1)).join('')}</div>` : '<p class="muted note-editor">此项没有图片，文字备注仍会保留。</p>'}<button class="source-link" data-action="source-block" data-id="${esc(item.key)}"><span>查看对应原文 · 第 ${item.blocks[0].sourceIndex} 段</span>${icon.external}</button></article>`;
  }
  function photoButton(id, index) {
    const asset = assets.get(id);
    return asset ? `<button class="photo-thumb" data-photo="${esc(id)}" title="查看完整内嵌图片"><img src="${esc(asset.browserUrl || asset.url)}" alt="第 ${index} 张取证图片" loading="lazy"><span>${String(index).padStart(2, '0')}</span><em class="photo-zoom" aria-hidden="true">查看大图</em></button>` : '<div class="photo-thumb">图片缺失</div>';
  }
  function conclusionOptions(current) { return ['compliant','noncompliant','notApplicable'].map(c => `<option value="${c}" ${c === current ? 'selected' : ''}>${label(c)}</option>`).join(''); }
  function renderSource(m) {
    if (!state.docs.some(d => d.id === selectedDoc)) selectedDoc = state.docs[0]?.id;
    const doc = state.docs.find(d => d.id === selectedDoc);
    const errors = new Map(m.unresolved.filter(r => r.error).map(r => [r.block.id, r.error]));
    const pending = new Set(m.unresolved.map(r => r.block.id));
    const rows = doc.blocks.filter(b => !sourceOnlyPending || pending.has(b.id));
    return `<section class="panel"><div class="panel-title source-toolbar"><select id="source-doc-select" aria-label="选择原文">${state.docs.map(d => `<option value="${esc(d.id)}" ${d.id === doc.id ? 'selected' : ''}>${esc(d.name)}</option>`).join('')}</select><label class="pending-toggle"><input type="checkbox" id="source-pending" ${sourceOnlyPending ? 'checked' : ''}><span>只看待核对</span></label><span class="spacer"></span><button class="button secondary small" data-action="review-doc" data-id="${esc(doc.id)}">${icon.check}<span>确认本文件识别结果</span></button></div>${doc.warnings.map(w => `<div class="notice" style="margin:14px 20px 0">${icon.alert}<div class="notice-body">${esc(w)}</div></div>`).join('')}${rows.length ? rows.map(b => `<div class="source-row ${pending.has(b.id) ? 'flagged' : ''}" id="source-${esc(b.id)}"><span class="source-index">${String(b.sourceIndex).padStart(2, '0')}</span><select aria-label="第${b.sourceIndex}段角色" data-edit="role" data-id="${esc(b.id)}">${[['device','设备标题'],['item','取证项标题'],['note','备注文字'],['attachment','附属图片'],['ignore','忽略此段']].map(([role, name]) => `<option value="${role}" ${b.role === role ? 'selected' : ''}>${name}</option>`).join('')}</select><div><div class="source-text">${esc(b.text || (b.sourceIndex === 0 ? '（文件名作为默认设备）' : '（图片段落）'))}</div>${b.images.length ? `<div class="source-images">${b.images.map(id => `<button data-photo="${esc(id)}"><img src="${esc(assets.get(id)?.browserUrl || assets.get(id)?.url)}" alt="此段内嵌图片"></button>`).join('')}</div>` : ''}${b.reason ? `<div class="source-reason">${esc(b.reason)}</div>` : ''}${b.issues.map(e => `<div class="source-reason">${esc(e)}</div>`).join('')}${errors.has(b.id) ? `<div class="source-reason">${esc(errors.get(b.id))}</div>` : ''}</div><div class="row-actions">${pending.has(b.id) && !errors.has(b.id) && !b.issues.length ? `<button class="button secondary small" data-action="review-block" data-id="${esc(b.id)}">确认</button>` : ''}${b.role === 'device' && b.images.length ? `<button class="button secondary small" data-action="split-images" data-id="${esc(b.id)}">拆出图片</button>` : ''}</div></div>`).join('') : '<div class="empty-state">此文件没有待核对内容。</div>'}</section>`;
  }
  function renderNameKey(group) {
    const count = group.records.filter(r => r.item.isKeyScreenshot).length;
    const all = count === group.records.length, mixed = count > 0 && !all;
    return `<td class="name-key-cell"><label class="name-key-toggle" title="${mixed ? '部分记录已设为关键截图项，点击统一开启' : '同步设置所有设备中的同名取证项'}"><input type="checkbox" data-name-key="${esc(group.key)}" data-mixed="${mixed}" aria-label="${esc(group.name)}是否为关键截图项" ${all ? 'checked' : ''}><span>${mixed ? '部分' : all ? '是' : '否'}</span></label>${mixed ? `<span class="name-key-summary">${count}/${group.records.length} 处已设</span>` : ''}</td>`;
  }
  function renderNameDevices(group) {
    return `<div class="name-device-list">${group.records.map(r => {
      const docName = state.docs.find(d => d.id === r.item.docId)?.name || '';
      const title = `${r.device.name} · ${r.item.name}`;
      const thumbs = r.item.images.map((id, idx) => {
        const asset = assets.get(id);
        return asset
          ? `<button type="button" class="name-thumb" data-photo="${esc(id)}" data-photo-title="${esc(title)}" title="查看第 ${idx + 1} 张完整内嵌图片"><img src="${esc(asset.browserUrl || asset.url)}" alt="${esc(r.device.name)} 第 ${idx + 1} 张图片" loading="lazy"><span>${String(idx + 1).padStart(2, '0')}</span></button>`
          : '<span class="tag">图片缺失</span>';
      }).join('');
      return `<div class="name-device-item"><div class="name-device-head"><strong>${esc(r.device.name)}</strong><span class="name-device-doc">${esc(docName)}</span><span class="spacer"></span><span class="tag ${r.item.images.length ? 'blue' : ''}">${r.item.images.length ? `${r.item.images.length} 张图片` : '无图片'}</span>${r.item.images.length ? `<button type="button" class="button secondary small" data-photo="${esc(r.item.images[0])}" data-photo-title="${esc(title)}" data-photo-group="${esc(r.item.images.join(','))}">查看大图</button>` : ''}<button type="button" class="text-button" data-jump-device="${esc(r.device.key)}">定位设备 →</button></div>${thumbs ? `<div class="name-device-thumbs">${thumbs}</div>` : ''}</div>`;
    }).join('')}</div>`;
  }
  function renderNames(m) {
    const groups = C.uniqueNames(m), filtered = groups.filter(g => g.name.toLowerCase().includes(nameQuery.toLowerCase()));
    return intro('BATCH NAME EDITOR', '统一取证项名称', '名称直接编辑，即时同步所有同名记录。回车或移开光标后自动汇总同名行，输入过程保留光标。', `<div class="rules-actions"><button class="button secondary" data-action="choose-package-zip">${icon.folder}<span>合并浏览包 (.zip)</span></button><button class="button secondary" data-action="choose-package">${icon.folder}<span>导入/追加浏览包目录</span></button><button class="button secondary" data-action="import-rules">${icon.importRule}<span>导入名称规则</span></button><button class="button secondary" data-action="save-rules">${icon.saveRule}<span>保存名称规则</span></button></div>`) +
      `<div class="toolbar"><span class="search-wrap">${icon.search}<input id="name-search" class="input search-input" type="search" placeholder="搜索取证项名称…" value="${esc(nameQuery)}" aria-label="搜索取证项名称"></span><span class="tag" id="name-count">${groups.length} 个唯一名称 · 当前显示 ${filtered.length} 个</span><span class="spacer"></span><button class="button secondary" data-action="undo" ${history.length ? '' : 'disabled'}>${icon.undo}<span>撤销上一步</span></button></div><div class="bulk-bar ${selectedNames.size ? 'has-selection' : ''}"><span>已勾选 ${selectedNames.size} 个名称</span><input class="input" id="unified-name" placeholder="将勾选名称统一为…" value="${esc(unifiedName)}" aria-label="统一后的名称"><button class="button ${selectedNames.size ? 'primary' : 'secondary'} small" data-action="unify-selected">统一所选名称</button></div><section class="panel table-scroll"><table class="name-table"><thead><tr><th><input type="checkbox" id="select-visible-names" aria-label="选择当前显示的名称" ${filtered.length && filtered.every(g => selectedNames.has(g.key)) ? 'checked' : ''}></th><th>取证项名称（直接编辑）</th><th class="name-key-cell">关键截图项</th><th>影响范围</th></tr></thead><tbody>${filtered.map(g => `<tr data-name-row="${esc(g.key)}"><td><input type="checkbox" data-select-name="${esc(g.key)}" aria-label="选择${esc(g.name)}" ${selectedNames.has(g.key) ? 'checked' : ''}></td><td><input class="input name-editor" data-inline-name="${esc(g.key)}" aria-label="取证项名称：${esc(g.name)}" value="${esc(g.name)}" maxlength="200"><details data-details-key="${esc(g.key)}" ${openNameDetails.has(g.key) ? 'open' : ''}><summary>查看涉及设备 (${g.records.length})</summary>${renderNameDevices(g)}</details></td>${renderNameKey(g)}<td class="impact">${g.devices.size} 台设备<br>${g.records.length} 处记录 · ${g.photos} 张图片</td></tr>`).join('') || '<tr><td colspan="4" class="empty-state">没有匹配的取证项</td></tr>'}</tbody></table></section><div class="info-line">${icon.info}<span>名称和关键截图修改立即生效，可逐步撤销。同设备若改成同名，原记录保留，导出前需确认合并；“部分”表示各处关键截图设置不同。支持导入多份 PC 浏览包 (.zip) 或目录进行合并编辑，原文件保持不变。</span></div>`;
  }
  function keyScreenshotStats(m) {
    let devices = 0, items = 0, photos = 0;
    for (const d of m.devices) {
      const grouped = new Map();
      for (const item of d.items) {
        const key = C.normalize(item.name);
        if (!grouped.has(key)) grouped.set(key, []);
        grouped.get(key).push(item);
      }
      let devItems = 0;
      for (const group of grouped.values()) {
        if (!group.some(i => i.isKeyScreenshot)) continue;
        const count = group.length > 1
          ? new Set(group.flatMap(i => i.images.map(id => assets.get(id)?.sha256 || id))).size
          : group[0].images.length;
        if (count > 0) { devItems++; items++; photos += count; }
      }
      if (devItems > 0) devices++;
    }
    return { devices, items, photos };
  }
  function renderExport(m) {
    const n = counts(m), approvals = new Set(state.approvedMerges), remaining = m.collisions.filter(c => !approvals.has(c.key));
    const hardErrors = m.unresolved.filter(r => r.error).length;
    const keyStats = keyScreenshotStats(m);
    const checks = [[!m.unresolved.length, '设备与图片归属', m.unresolved.length ? `${m.unresolved.length} 处需核对（${hardErrors} 处未归属）` : '已完成'],
      [!m.duplicateDevices.length, '设备名称唯一', m.duplicateDevices.length ? `${m.duplicateDevices.length} 组同名设备` : '通过'],
      [!remaining.length, '同设备内取证项唯一', remaining.length ? `${remaining.length} 组需确认合并` : '通过'],
      [!m.warnings.length || acceptWarnings, '文档解析提示', m.warnings.length ? `${m.warnings.length} 条，请核对下方说明` : '无遗漏提示']];
    return intro('PREVIEW & EXPORT', '导出浏览包与关键截图 Word', '可生成兼容 Aster 2.0.0 的 1.2 格式 PC 浏览包 ZIP，也可直接导出排版好的关键截图 Word (.docx)。') +
      `${lastResult ? `<div class="result-banner">${icon.check}<span>${esc(lastResult)}</span></div>` : ''}<div class="stats-grid">${[[n.devices,'台设备'],[n.items,'处取证记录'],[C.uniqueNames(m).length,'个唯一名称'],[n.photos,'处图片引用']].map(([v, t]) => `<div class="stat"><strong>${v}</strong><span>${t}</span></div>`).join('')}</div><div class="export-grid"><section class="panel panel-pad"><label class="export-project"><span class="field-label">项目名称</span><input class="input" id="project-name" placeholder="填写项目名称" value="${esc(state.projectName)}"></label><ul class="checks">${checks.map(([ok,t,s]) => `<li><span class="check-icon ${ok ? '' : 'bad'}">${ok ? icon.check : '!'}</span><span>${t}</span><span class="spacer"></span><span class="tag ${ok ? 'green' : 'orange'}">${s}</span></li>`).join('')}</ul><div class="toolbar"><button class="button secondary small" data-tab="review">返回核对</button>${m.mergeableDevices.length ? '<button class="button secondary small" data-action="merge-duplicate-devices">合并同名同类型设备</button>' : ''}${remaining.length ? '<button class="button secondary small" data-action="approve-merges">检查同设备重名项</button>' : ''}</div>${m.warnings.length ? `<div class="notice">${icon.alert}<div class="notice-body">${m.warnings.map(w => `<div>${esc(w)}</div>`).join('')}<label class="check-label" style="margin-top:10px"><input type="checkbox" id="accept-warnings" ${acceptWarnings ? 'checked' : ''}><span>我已核对以上提示，接受当前提取范围。</span></label></div></div>` : ''}<div class="batch-conclusion-box"><div class="toolbar" style="margin-bottom:0"><span class="muted">批量设置符合程度</span><select id="all-conclusion" aria-label="批量符合程度">${conclusionOptions('compliant')}</select><button class="button secondary small" data-action="set-all-conclusions">应用到全部项</button></div></div><div class="confirm-box"><label class="check-label"><input id="accept-defaults" type="checkbox" ${acceptDefaults ? 'checked' : ''}><span>我已核对符合程度。${state.docs.some(d => d.kind === 'browser') ? '单项沿用当前结论。同设备同名项按“不符合 → 符合 → 不适用”的顺序合并。' : 'Word 项默认“符合”，不从截图或备注推断结论；可返回设备视图逐项修改。'}</span></label></div><div class="export-notes">${state.docs.some(d => d.kind === 'browser') ? '原浏览包的图像字节、项目创建日期和照片日期保留；多浏览包合并时会自动重排跨包冲突编号，编辑结果写入新 ZIP。' : '浏览包保存 Word 内嵌的完整图像。照片记录和项目创建日期使用本次转换时间，不代表原始拍摄时间。'}导入手机时，建议先用测试项目验证归属。</div></section><aside class="panel export-action"><div class="eyebrow">ASTER BROWSER PACKAGE</div><h2>生成项目浏览包</h2><p>预览与 Aster 相同的浏览页面；图片可放大，支持按设备或取证项查看，并自带完整资料工具。</p><button class="button secondary" data-action="preview-package"><span>预览 PC 浏览效果</span>${icon.external}</button><button class="button primary" data-action="export-package">${icon.download}<span>下载浏览包 ZIP</span></button><div class="export-divider"></div><div class="export-word-box"><div class="eyebrow">KEY SCREENSHOT WORD</div><h3>直接导出关键截图 Word</h3><div class="export-key-pill"><span>${keyStats.devices} 台设备</span><span>·</span><span>${keyStats.items} 个关键截图项</span><span>·</span><span>${keyStats.photos} 张图片</span></div><button class="button secondary" data-action="export-word">${icon.download}<span>直接导出 Word</span></button><button class="button secondary" data-action="export-word-template">${icon.folder}<span>选择模板并导出</span></button><p>只导出含图片的关键截图项。单页 .docx 模板会作为封面，截图内容从第二页开始。多页模板的截图内容从模板后的新页开始。</p></div></aside></div>`;
  }
  function options() {
    const browserDocs = state.docs.filter(d => d.kind === 'browser');
    const projectMeta = browserDocs.length
      ? { ...browserDocs[0].sourceProject, createdAt: Math.min(...browserDocs.map(d => d.sourceProject.createdAt)) }
      : undefined;
    return { projectMeta, isMergedPackage: browserDocs.length > 1, projectName: state.projectName, approvedMerges: state.approvedMerges, acceptWarnings, sourceNames: state.docs.map(d => d.name) };
  }
  function validateBeforeExport() {
    if (!acceptDefaults) throw Error('请先核对并勾选符合程度确认'); if (!state.projectName.trim()) throw Error('请填写项目名称'); }
  function validateBeforeWordExport() {
    if (!state.projectName.trim()) throw Error('请填写项目名称'); }
  async function downloadWord(wordTemplate) {
    validateBeforeWordExport();
    await withBusy('正在生成关键截图 Word', async progress => {
      const result = await X.exportWord(model(), assets, { ...options(), wordTemplate }, progress);
      const now = new Date();
      const date = `${now.getFullYear()}${String(now.getMonth()+1).padStart(2,'0')}${String(now.getDate()).padStart(2,'0')}_${String(now.getHours()).padStart(2,'0')}${String(now.getMinutes()).padStart(2,'0')}${String(now.getSeconds()).padStart(2,'0')}`;
      download(new Blob([result.bytes], { type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document' }), `${C.safeSegment(state.projectName)}_关键设备截图_${date}.docx`);
      lastResult = `关键截图 Word 已生成：${result.summary.deviceCount} 台设备、${result.summary.itemCount} 个关键截图项、${result.summary.photoCount} 张图片。`;
      render();
      toast('关键截图 Word (.docx) 已生成，请查看浏览器下载列表。');
    });
  }
  async function previewWordLayout(doc) {
    const aster = C.asterLayout(doc);
    const confirmation = confirm('预览 Word 取证层级',
      `<p>${esc(doc.name)}</p><label>标题结构 <select id="word-layout" class="input">
      ${aster ? '<option value="aster">Aster 三级 · 项目 → 设备 → 取证项</option>' : ''}
      <option value="regular">常规两级 · 设备 → 取证项</option></select></label>
      <div id="word-outline"></div>`, '确认导入');
    const select = $('#word-layout');
    const selected = () => select.value === 'aster' ? aster : doc;
    function refresh() {
      const current = selected(), m = C.buildModel([current]), totals = counts(m);
      $('#word-outline').innerHTML = `<p>${current.projectName ? '项目：' + esc(current.projectName) + ' · ' : ''}${totals.devices} 台设备 · ${totals.items} 个取证项 · ${totals.photos} 张图片</p>` +
        current.warnings.map(w => `<p class="danger">${esc(w)}</p>`).join('') +
        m.devices.map(d => `<details><summary>${esc(d.name)} · ${d.items.length} 项</summary>
          <ul>${d.items.map(i => `<li>${esc(i.name)}（${i.images.length} 张）</li>`).join('')}</ul></details>`).join('');
    }
    select.addEventListener('change', refresh);
    refresh();
    const accepted = await confirmation;
    $('#confirm-body').replaceChildren();
    return accepted ? selected() : null;
  }
  async function loadWords(files) {
    if (!files.length) return;
    const replace = state.docs.some(d => d.kind === 'browser');
    if (replace && !(await confirm('开始新的 Word 转换', '<p>当前正在编辑 PC 浏览包。载入 Word 将开启新的工作区，请先导出需要保留的编辑结果。</p>', '载入 Word'))) return;
    await withBusy('正在读取 Word 文档', async progress => {
      if (files.reduce((s, f) => s + f.size, (replace ? 0 : state.docs.reduce((s, d) => s + d.size, 0))) > 400 * 1024 * 1024) throw Error('工作区文件合计超过 400 MiB，请分批转换');
      const parsed = [], newAssets = new Map();
      for (let i = 0; i < files.length; i++) {
        const id = `doc${crypto.randomUUID().replace(/-/g, '')}`;
        progress(Math.round(i / files.length * 100), `正在校验 ${files[i].name}`);
        const result = await C.parseDocx(files[i], id, value => progress(Math.round((i + value) / files.length * 100), `正在识别 ${files[i].name}`), 'regular');
        result.doc = await previewWordLayout(result.doc);
        if (!result.doc) return;
        const rules = new Map(state.rules.map(r => [C.normalize(r.from), r.to]));
        for (const b of result.doc.blocks) if (b.role === 'item' && rules.has(C.normalize(b.name))) b.name = rules.get(C.normalize(b.name));
        parsed.push(result.doc); result.assets.forEach((asset, key) => newAssets.set(key, asset));
      }
      for (const asset of newAssets.values()) { asset.url = URL.createObjectURL(new Blob([asset.bytes], { type: asset.mimeType })); assets.set(asset.id, asset); }
      mutate(() => {
        if (replace) { state.docs = []; state.projectName = ''; acceptDefaults = false; unifiedName = ''; openNameDetails.clear(); }
        state.docs.push(...parsed);
        if (!state.projectName) state.projectName = parsed[0].projectName || parsed[0].name.replace(/\.docx$/i, '');
      });
      toast(`已载入 ${parsed.length} 份文档。请继续核对设备与图片归属。`);
    });
  }
  function collisionDescription(m) {
    return `<ul class="collision-list">${m.collisions.map(c => {
      const hashes = c.items.flatMap(i => i.images.map(id => assets.get(id).sha256));
      const duplicates = hashes.length - new Set(hashes).size;
      return `<li><strong>${esc(c.device.name)} / ${esc(c.name)}</strong><br>${c.items.length} 处记录合为一项，备注以空行追加，图片按原顺序保留${duplicates ? `，跳过 ${duplicates} 张同项相同图片` : ''}。${new Set(c.items.map(i => i.conclusion)).size > 1 ? `<br><span class="danger">结论按“不符合 → 符合 → 不适用”的顺序合并为“${label(X.mergeConclusion(c.items))}”。</span>` : ''}</li>`;
    }).join('')}</ul>`;
  }
  async function ingestPackages(loaders, busyLabel) {
    if (!loaders.length) return;
    const hasBrowser = state.docs.some(d => d.kind === 'browser');
    const hasWord = state.docs.some(d => !d.kind || d.kind === 'word');
    if (hasWord && !(await confirm('载入 PC 浏览包', '<p>当前工作区正在整理 Word 文档。载入 PC 浏览包将开启新的工作区；请先导出需要保留的编辑结果。</p>', '替换并载入'))) return;
    if (!hasWord && hasBrowser && !(await confirm('追加合并 PC 浏览包', `<p>当前工作区已有 ${state.docs.length} 个 PC 浏览包。是否将新选择的 ${loaders.length} 个浏览包合并到当前项目？</p><p>原有名称修改、结论与关键截图标记将保留，导出时会自动重排跨包冲突编号。</p>`, '合并到当前项目'))) return;
    await withBusy(busyLabel, async progress => {
      const existingSize = hasBrowser ? state.docs.reduce((s, d) => s + d.size, 0) : 0;
      const incomingSize = loaders.reduce((s, l) => s + (l.size || 0), 0);
      if (existingSize + incomingSize > 800 * 1024 * 1024) throw Error('合并后浏览包合计超过 800 MiB，请分批整理');
      const parsedDocs = [], newAssets = new Map();
      for (let i = 0; i < loaders.length; i++) {
        const loader = loaders[i];
        const id = `pkg${crypto.randomUUID().replace(/-/g, '')}`;
        progress(Math.round(i / loaders.length * 60), `正在读取 ${loader.label}`);
        const result = await loader.run(id, (value, text) => progress(Math.round(((i + value * 0.6) / loaders.length) * 100), `${loader.label}：${text || '正在校验'}`));
        parsedDocs.push(result.doc);
        result.assets.forEach((asset, key) => newAssets.set(key, asset));
      }
      const assetList = [...newAssets.values()];
      try {
        for (let i = 0; i < assetList.length; i++) {
          await X.prepareAsset(assetList[i]);
          if (i % 10 === 0) progress(60 + Math.round(((i + 1) / Math.max(1, assetList.length)) * 40), '正在准备浏览包缩略图');
        }
      } catch (error) {
        assetList.forEach(releaseAsset);
        throw error;
      }
      for (const asset of assetList) assets.set(asset.id, asset);
      const mergeMode = hasBrowser;
      mutate(() => {
        if (!mergeMode) {
          state.docs = []; state.rules = []; state.approvedMerges = []; state.projectName = '';
        }
        state.docs.push(...parsedDocs);
        if (!state.projectName) {
          state.projectName = parsedDocs[0].sourceProject.name;
        }
      });
      if (!mergeMode) {
        selectedNames.clear(); openNameDetails.clear(); nameQuery = ''; unifiedName = ''; selectedDevice = null;
      }
      acceptDefaults = true;
      const nextModel = model();
      if (nextModel.duplicateDevices.length) {
        tab = 'review'; reviewMode = 'devices'; render();
        toast(`已合并 ${parsedDocs.length} 个浏览包；检测到 ${nextModel.duplicateDevices.length} 组同名设备，请到核对页处理。`);
      } else {
        tab = 'names'; render();
        const totalPkg = state.docs.filter(d => d.kind === 'browser').length;
        toast(totalPkg > 1 ? `已合并 ${totalPkg} 个 PC 浏览包，原图与资料字段已完整保留。` : 'PC 浏览包已载入，可直接编辑、追加合并其他包或导出关键截图 Word。');
      }
    });
  }
  async function loadDirectory(files) {
    if (!files.length) return;
    const total = files.reduce((s, f) => s + f.size, 0);
    await ingestPackages([{ label: files[0].webkitRelativePath?.split('/')[0] || '浏览包目录', size: total, run: (id, prog) => AsterPackageImporter.parseDirectory(files, id, prog) }], '正在读取浏览包目录');
  }
  async function loadPackageZips(files) {
    if (!files.length) return;
    const tasks = files.map(file => ({ label: file.name, size: file.size, run: (id, prog) => AsterPackageImporter.parseZip(file, id, prog) }));
    await ingestPackages(tasks, '正在读取并合并 PC 浏览包');
  }
  async function applyNames(pairs) {
    const currentNames = new Map(C.uniqueNames(model()).map(g => [g.key, g.name]));
    const targets = new Map(pairs.filter(([from,to]) => C.cleanName(to) && C.cleanName(to) !== currentNames.get(from) && currentNames.has(from)).map(([from,to]) => [from,C.cleanName(to)]));
    if (!targets.size) { toast('没有需要修改的名称'); return; }
    if ([...targets.values()].some(n => n.length > 200)) throw Error('取证项名称不能超过 200 个字符');
    let affected = 0;
    mutate(() => {
      const rules = new Map(state.rules.map(r => [C.normalize(r.from), r]));
      for (const block of allBlocks()) if (block.role === 'item' && targets.has(C.normalize(block.name))) {
        rememberRename(block, block.name, targets.get(C.normalize(block.name)), rules); affected++;
      }
      state.rules = [...rules.values()].filter(r => r.from !== r.to);
      selectedNames.clear();
    });
    toast(`已更新 ${affected} 处取证项名称，可撤销。同设备重名合并在导出前确认。`);
  }
  async function changeRole(block, role) {
    if (role === 'ignore' && !(await confirm('忽略此段内容', `<p>此段文字及 ${block.images.length} 张图片将不进入浏览包。原 Word 不变，可通过撤销恢复。</p><p>${esc(block.text)}</p>`, '确认忽略'))) { render(); return; }
    mutate(() => {
      block.role = role; block.reviewed = true; block.targetDevice = null; block.noteSuppressed = false;
      if (role === 'device') { block.name = C.cleanName(block.text) || block.name; block.typeName = block.typeName || C.typeFor(block.name); }
      if (role === 'item') {
        const colon = /[:：]/.exec(block.text);
        block.name = colon ? C.cleanName(block.text.slice(0, colon.index)) : C.cleanName(block.text) || '未命名取证项';
        block.originalName = block.name; block.note = colon ? block.text.slice(colon.index + 1).trim() : ''; block.conclusion ||= 'compliant';
      }
    });
  }
  async function action(name, element) {
    switch (name) {
      case 'choose-word': $('#word-input').click(); break;
      case 'choose-package-zip': $('#package-zip-input').click(); break;
      case 'choose-package': $('#package-directory-input').click(); break;
      case 'remove-doc': {
        const doc = state.docs.find(d => d.id === element.dataset.id);
        if (!doc) break;
        if (!(await confirm('移除此资料', `<p>从当前工作区移除“${esc(doc.name)}”？（可通过撤销恢复）</p>`, '确认移除'))) break;
        mutate(() => { state.docs = state.docs.filter(d => d.id !== doc.id); });
        toast(`已移除“${doc.name}”`);
        break;
      }
      case 'merge-duplicate-devices': {
        const m = model();
        if (!m.mergeableDevices.length) break;
        const groups = m.mergeableDevices.map(g => `${esc(g[0].name)}（${esc(g[0].typeName)}）`).join('、');
        if (!(await confirm('合并同名设备', `<p>合并以下同名、同类型设备的取证项：${groups}。合并后可撤销；若仍有同名设备，请修改名称。</p>`, '确认合并'))) break;
        mutate(() => {
          for (const group of m.mergeableDevices) {
            const primary = group[0];
            for (const dup of group.slice(1)) {
              for (const item of dup.items) {
                const block = item.blocks[0];
                if (block) block.targetDevice = primary.key;
              }
              dup.block.role = 'ignore';
            }
          }
          selectedDevice = m.mergeableDevices[0][0].key;
        });
        toast('已合并同名设备记录，可在左侧查看设备详情');
        break;
      }
      case 'undo': undo(); break;
      case 'source-doc': selectedDoc = element.dataset.id; sourceOnlyPending = false; reviewMode = 'source'; tab = 'review'; render(); break;
      case 'pending-source': reviewMode = 'source'; sourceOnlyPending = true; selectedDoc = model().unresolved[0]?.doc.id; render(); break;
      case 'source-block': {
        const doc = state.docs.find(d => d.blocks.some(b => b.id === element.dataset.id));
        selectedDoc = doc.id; reviewMode = 'source'; sourceOnlyPending = false; render();
        document.getElementById(`source-${element.dataset.id}`)?.scrollIntoView({ block: 'center' }); break;
      }
      case 'review-block': mutate(() => { byId(element.dataset.id).reviewed = true; }, true); break;
      case 'review-doc': {
        const m = model(), failures = m.unresolved.filter(r => r.doc.id === element.dataset.id && (r.error || r.block.issues.length));
        if (failures.length) { toast('此文件还有未归属内容或缺失图片，请先调整段落角色'); break; }
        mutate(() => { state.docs.find(d => d.id === element.dataset.id).blocks.forEach(b => { b.reviewed = true; }); }, true);
        toast('已确认本文件的识别结果'); break;
      }
      case 'split-images': {
        const b = byId(element.dataset.id), doc = state.docs.find(d => d.blocks.includes(b));
        mutate(() => {
          const next = { ...structuredClone(b), id: `${b.id}-split${revision}`, role: 'item', text: '（从设备标题拆出的图片）', name: '未命名取证项', originalName: '未命名取证项', typeName: '', note: '', issues: [], reason: '请填写这些图片对应的取证项名称', reviewed: false, targetDevice: null };
          b.images = []; doc.blocks.splice(doc.blocks.indexOf(b) + 1, 0, next);
        }); break;
      }
      case 'unify-selected': {
        const name = C.cleanName($('#unified-name').value);
        if (!name || !selectedNames.size) { toast('请先勾选名称，并填写统一后的名称'); break; }
        await applyNames([...selectedNames].map(key => [key, name]));
        if (!selectedNames.size) { unifiedName = ''; if ($('#unified-name')) $('#unified-name').value = ''; }
        break;
      }
      case 'import-rules': $('#rules-input').click(); break;
      case 'save-rules': {
        if (!state.rules.length) { toast('暂无名称规则，请先完成一次批量改名'); break; }
        download(new Blob([JSON.stringify({ format: 'aster-word-item-name-rules', version: 1, rules: state.rules }, null, 2)], { type: 'application/json' }), 'Aster-取证项名称规则.json'); toast('名称规则已保存，可供下一批文档使用'); break;
      }
      case 'approve-merges': {
        const m = model();
        if (await confirm('确认合并同设备同名项', `<p>每台设备内取证项名称必须唯一。以下记录将合并，图片只在同设备同项内按 SHA-256 去重。</p>${collisionDescription(m)}`, '确认合并')) mutate(() => { state.approvedMerges = m.collisions.map(c => c.key); }, true);
        break;
      }
      case 'set-all-conclusions': {
        const value = $('#all-conclusion').value;
        if (await confirm('批量设置符合程度', `<p>将全部 ${counts(model()).items} 处取证记录的符合程度设为“${label(value)}”。此操作会替换已逐项设置的结论，可以撤销。</p>`)) mutate(() => { allBlocks().filter(b => b.role === 'item').forEach(b => { b.conclusion = value; }); });
        break;
      }
      case 'preview-package': {
        validateBeforeExport();
        await withBusy('正在生成浏览预览', async () => { $('#preview-frame').srcdoc = await X.previewHtml(model(), assets, options()); $('#preview-dialog').showModal(); }); break;
      }
      case 'export-package': {
        validateBeforeExport();
        await withBusy('正在生成浏览包', async progress => {
          const result = await X.exportZip(model(), assets, options(), progress);
          const now = new Date();
          const date = `${now.getFullYear()}${String(now.getMonth()+1).padStart(2,'0')}${String(now.getDate()).padStart(2,'0')}_${String(now.getHours()).padStart(2,'0')}${String(now.getMinutes()).padStart(2,'0')}${String(now.getSeconds()).padStart(2,'0')}`;
          download(new Blob([result.bytes], { type: 'application/zip' }), `${C.safeSegment(state.projectName)}_浏览包_${date}.zip`);
          savedRevision = revision; lastResult = `浏览包已生成：${result.data.summary.deviceCount} 台设备、${result.data.summary.itemCount} 个取证项、${result.data.summary.photoCount} 张图片${result.duplicatesSkipped ? `；合并时跳过 ${result.duplicatesSkipped} 张同项重复图片` : ''}。`; render(); toast('浏览包已生成，请查看浏览器下载列表。');
        }); break;
      }
      case 'export-word': await downloadWord(); break;
      case 'export-word-template': validateBeforeWordExport(); $('#word-template-input').click(); break;
      case 'prev-image': showImageAt(imageGallery.index - 1); break;
      case 'next-image': showImageAt(imageGallery.index + 1); break;
      case 'close-image': $('#image-dialog').close(); resetImageDialog(); break;
      case 'close-preview': $('#preview-dialog').close(); $('#preview-frame').srcdoc = ''; break;
    }
  }
  document.addEventListener('mousedown', event => {
    const dev = event.target.closest('.tree-device[data-device]');
    pendingDevice = dev ? dev.dataset.device : null;
  });
  document.addEventListener('mouseup', () => {
    if (pendingDevice) setTimeout(() => { pendingDevice = null; }, 0);
  });
  document.addEventListener('toggle', event => {
    const details = event.target;
    if (!details.matches?.('[data-details-key]')) return;
    if (details.open) openNameDetails.add(details.dataset.detailsKey);
    else openNameDetails.delete(details.dataset.detailsKey);
  }, true);
  document.addEventListener('click', async event => {
    if (busy) return;
    const target = event.target.closest('[data-tab],[data-action],[data-device],[data-photo],[data-jump-device],[data-review-mode]');
    if (!target) return;
    finishNameEdit(false);
    try {
      if (target.dataset.tab) { pendingDevice = null; tab = target.dataset.tab; render(); window.scrollTo(0,0); }
      else if (target.dataset.device) { pendingDevice = null; selectDevice(target.dataset.device); }
      else if (target.dataset.jumpDevice) { pendingDevice = null; selectedDevice = target.dataset.jumpDevice; reviewMode = 'devices'; tab = 'review'; render(); window.scrollTo(0,0); }
      else if (target.dataset.photo) { openPhotoDialog(target.dataset.photo, target); }
      else if (target.dataset.reviewMode) { reviewMode = target.dataset.reviewMode; render(); }
      else await action(target.dataset.action, target);
    } catch (error) { toast(error.message); }
  });
  document.addEventListener('input', event => {
    if (busy) return;
    const el = event.target;
    if (el.id === 'unified-name') unifiedName = el.value;
    if (el.matches('[data-inline-name]') && !event.isComposing) updateInlineName(el);
    if (el.id === 'name-search') {
      nameQuery = el.value; const caret = el.selectionStart; render(); $('#name-search').focus(); $('#name-search').setSelectionRange(caret,caret);
    }
  });
  document.addEventListener('change', async event => {
    if (busy) return;
    const el = event.target;
    try {
      if (el.matches('[data-inline-name]') || el.id === 'unified-name') return;
      finishNameEdit(false);
      if (el.id === 'project-name' && el.value !== state.projectName) {
        const value = el.value;
        mutate(() => { state.projectName = value; }, true, false);
        $('.result-banner')?.remove();
      }
      else if (el.id === 'source-doc-select') { selectedDoc = el.value; render(); }
      else if (el.id === 'source-pending') { sourceOnlyPending = el.checked; render(); }
      else if (el.id === 'accept-defaults') acceptDefaults = el.checked;
      else if (el.id === 'accept-warnings') acceptWarnings = el.checked;
      else if (el.matches('[data-name-key]')) {
        const key = el.dataset.nameKey, checked = el.checked;
        const group = C.uniqueNames(model()).find(g => g.key === key);
        if (!group) return;
        mutate(() => { group.records.forEach(r => { byId(r.item.key).isKeyScreenshot = checked; }); }, true);
        [...document.querySelectorAll('[data-name-key]')].find(input => input.dataset.nameKey === key)?.focus({ preventScroll: true });
        toast(`已将“${group.name}”的 ${group.records.length} 处同名记录${checked ? '设为' : '取消'}关键截图项，可撤销。`);
      }
      else if (el.matches('[data-select-name]')) { if (el.checked) selectedNames.add(el.dataset.selectName); else selectedNames.delete(el.dataset.selectName); render(); }
      else if (el.id === 'select-visible-names') { C.uniqueNames(model()).filter(g => g.name.toLowerCase().includes(nameQuery.toLowerCase())).forEach(g => { if (el.checked) selectedNames.add(g.key); else selectedNames.delete(g.key); }); render(); }
      else if (el.dataset.edit) {
        const block = byId(el.dataset.id), value = el.value;
        if (el.dataset.edit === 'role') { await changeRole(block, value); return; }
        if (['device-name','item-name','device-type'].includes(el.dataset.edit) && !C.cleanName(value)) { pendingDevice = null; toast('名称不能为空'); render(); return; }
        if (el.dataset.edit === 'note') {
          const item = model().devices.flatMap(d => d.items).find(i => i.key === block.id);
          mutate(() => { block.note = value; item.blocks.slice(1).forEach(b => { b.noteSuppressed = true; }); });
        } else mutate(() => {
          if (el.dataset.edit === 'device-name' || el.dataset.edit === 'item-name') block.name = C.cleanName(value);
          if (el.dataset.edit === 'device-type') block.typeName = value.trim();
          if (el.dataset.edit === 'item-device') block.targetDevice = value;
          if (el.dataset.edit === 'conclusion') block.conclusion = value;
          if (el.dataset.edit === 'key') block.isKeyScreenshot = el.checked;
        });
      }
    } catch (error) { toast(error.message); }
  });
  document.addEventListener('focusin', event => { if (event.target.matches('[data-inline-name]')) beginNameEdit(event.target); });
  document.addEventListener('compositionend', event => { if (event.target.matches('[data-inline-name]')) updateInlineName(event.target); });
  document.addEventListener('focusout', event => {
    if (!event.target.matches('[data-inline-name]')) return;
    finishNameEdit(false);
    nameRenderTimer = setTimeout(() => { if (tab === 'names' && !nameEdit && !$('#confirm-dialog').open) render(); }, 120);
  });
  document.addEventListener('keydown', event => {
    if (busy) return;
    if ($('#image-dialog').open && imageGallery.ids.length > 1) {
      if (event.key === 'ArrowLeft') { event.preventDefault(); showImageAt(imageGallery.index - 1); return; }
      if (event.key === 'ArrowRight') { event.preventDefault(); showImageAt(imageGallery.index + 1); return; }
    }
    if (event.key === 'Enter' && !event.isComposing && event.target.matches('[data-inline-name]')) {
      event.preventDefault(); const key = C.normalize(nameEdit?.lastValid || event.target.value);
      finishNameEdit();
      [...document.querySelectorAll('[data-inline-name]')].find(input => input.dataset.inlineName === key)?.focus({ preventScroll: true });
    }
  });
  $('#package-zip-input').addEventListener('change', async event => { const files = [...event.target.files]; event.target.value = ''; await loadPackageZips(files); });
  $('#package-directory-input').addEventListener('change', async event => { const files = [...event.target.files]; event.target.value = ''; await loadDirectory(files); });
  $('#word-input').addEventListener('change', async event => { const files = [...event.target.files]; event.target.value = ''; await loadWords(files); });
  $('#word-template-input').addEventListener('change', async event => {
    const file = event.target.files[0];
    event.target.value = '';
    if (!file) return;
    try { await downloadWord(file); } catch (error) { toast(error.message); }
  });
  $('#rules-input').addEventListener('change', async event => {
    const file = event.target.files[0]; event.target.value = ''; if (!file) return;
    try {
      if (file.size > 2 * 1024 * 1024) throw Error('名称规则文件不能超过 2 MiB');
      const rules = C.validateRules(JSON.parse(await file.text()));
      const targets = rules.map(r => [C.normalize(r.from), r.to]);
      if (state.docs.length && !(await confirm('载入名称规则', `<p>将载入 ${rules.length} 条规则。现有资料中名称匹配的取证项将直接同步改名，支持撤销；没有匹配的规则也会保存，供后续文档使用。</p>`, '载入并应用'))) return;
      mutate(() => { const map = new Map(state.rules.map(r => [C.normalize(r.from),r])); rules.forEach(r => map.set(C.normalize(r.from),r)); state.rules = [...map.values()]; }, true);
      if (state.docs.length) { tab = 'names'; await applyNames(targets); }
      else toast(`已载入 ${rules.length} 条规则，后续导入的文档会按规则命名`);
    } catch (error) { toast(error.message); }
  });
  document.addEventListener('dragover', event => { if (event.dataTransfer.types.includes('Files')) { event.preventDefault(); $('#drop-zone')?.classList.add('dragging'); } });
  document.addEventListener('dragleave', () => $('#drop-zone')?.classList.remove('dragging'));
  document.addEventListener('drop', async event => {
    event.preventDefault(); $('#drop-zone')?.classList.remove('dragging');
    if (busy) return;
    const files = [...event.dataTransfer.files];
    if (!files.length) return;
    const docx = files.filter(f => /\.docx$/i.test(f.name));
    const zips = files.filter(f => /\.zip$/i.test(f.name));
    if (docx.length === files.length) await loadWords(docx);
    else if (zips.length === files.length) await loadPackageZips(zips);
    else toast('请一次拖入同一类文件：多份 .docx 文档，或多份 PC 浏览包 .zip');
  });
  $('#undo-button').addEventListener('click', undo);
  $('#reset-button').addEventListener('click', async () => {
    if (await confirm('清空工作区', '<p>清空当前载入的文档与编辑结果。原 Word 文件和已下载的浏览包不会改变。</p>', '确认清空')) {
      state = { projectName: '', docs: [], approvedMerges: [], rules: [] }; history.length = 0;
      pruneAssets();
      nameEdit = null; selectedNames.clear(); openNameDetails.clear(); nameQuery = ''; unifiedName = ''; selectedDevice = null; selectedDoc = null; acceptDefaults = false; acceptWarnings = false; savedRevision = -1; revision = 0; lastResult = ''; tab = 'import'; render();
    }
  });
  $('#image-dialog').addEventListener('click', event => { if (event.target === event.currentTarget) action('close-image'); });
  $('#preview-dialog').addEventListener('click', event => { if (event.target === event.currentTarget) action('close-preview'); });
  $('#confirm-dialog').addEventListener('click', event => { if (event.target === event.currentTarget) event.currentTarget.close(); });
  $('#image-dialog').addEventListener('close', resetImageDialog);
  $('#preview-dialog').addEventListener('close', () => { $('#preview-frame').srcdoc = ''; });
  $('.brand').addEventListener('click', event => { event.preventDefault(); tab = 'import'; render(); });
  window.addEventListener('beforeunload', event => { if (state.docs.length && revision !== savedRevision) { event.preventDefault(); event.returnValue = ''; } });
  render();
})();
