(function (global) {
  'use strict';
  const C = global.AsterWordCore;
  // Keep the pristine startup page before any files are selected. New packages carry this same complete tool,
  // without including the user's project, edits, object URLs or a recursively embedded copy of the tool.
  let bundledToolSource = '';
  document.addEventListener('DOMContentLoaded', () => {
    const initial = document.documentElement.cloneNode(true);
    initial.querySelector('#workspace').replaceChildren();
    bundledToolSource = '<!doctype html>\n' + initial.outerHTML;
  }, { once: true });
  const yieldFrame = () => new Promise(resolve => setTimeout(resolve, 0));
  function mergeConclusion(items) {
    return ['noncompliant', 'compliant', 'notApplicable'].find(value => items.some(item => item.conclusion === value));
  }
  async function prepareAsset(asset) {
    if (!asset.url) asset.url = URL.createObjectURL(new Blob([asset.bytes], { type: asset.mimeType }));
    if (asset.browserBytes && !asset.browserUrl) asset.browserUrl = URL.createObjectURL(new Blob([asset.browserBytes], { type: 'image/jpeg' }));
    if (asset.thumbnail) {
      if (!asset.thumbUrl) asset.thumbUrl = URL.createObjectURL(new Blob([asset.thumbnail], { type: 'image/jpeg' }));
      return asset;
    }
    const image = new Image();
    image.src = asset.browserUrl || asset.url;
    let available = true;
    try { await image.decode(); } catch { available = false; }
    const canvas = document.createElement('canvas');
    const scale = available ? Math.min(1, 720 / Math.max(image.naturalWidth, image.naturalHeight)) : 1;
    canvas.width = available ? Math.max(1, Math.round(image.naturalWidth * scale)) : 720;
    canvas.height = available ? Math.max(1, Math.round(image.naturalHeight * scale)) : 480;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#f4f5f7'; ctx.fillRect(0, 0, canvas.width, canvas.height);
    if (available) ctx.drawImage(image, 0, 0, canvas.width, canvas.height);
    else { ctx.fillStyle = '#546174'; ctx.textAlign = 'center'; ctx.font = '22px sans-serif'; ctx.fillText('无法预览 · 原文件已保留', canvas.width / 2, canvas.height / 2); }
    const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.85));
    if (!blob) throw Error('缩略图生成失败');
    asset.thumbnail = new Uint8Array(await blob.arrayBuffer());
    asset.thumbUrl = URL.createObjectURL(blob);
    asset.thumbnailAvailable = available;
    return asset;
  }
  async function packageData(model, assets, options, progress = () => {}) {
    const projectName = options.projectName.trim();
    if (!projectName) throw Error('请填写项目名称');
    if (!model.devices.length) throw Error('尚无设备可导出');
    if (model.duplicateDevices.length) throw Error('存在同名设备，请先修改设备名称');
    if (model.unresolved.length) throw Error('还有待核对或未归属内容，请先处理');
    if (model.warnings.length && !options.acceptWarnings) throw Error('请先确认文档解析提示');
    const approved = new Set(options.approvedMerges);
    const unapproved = model.collisions.filter(c => !approved.has(c.key));
    if (unapproved.length) throw Error('同设备存在同名取证项，请先确认合并或修改名称');
    const usedAssets = new Set(model.devices.flatMap(d => d.items.flatMap(i => i.images)));
    let done = 0;
    for (const id of usedAssets) {
      if (!assets.has(id)) throw Error('内嵌图片未完整载入');
      await prepareAsset(assets.get(id));
      progress(Math.round(++done / Math.max(1, usedAssets.size) * 35), '正在生成图片预览');
      await yieldFrame();
    }
    let itemId = 0, photoId = 0, duplicatesSkipped = 0;
    const now = options.now || Date.now();
    const originals = [], thumbnails = [], browserFiles = [];
    const sourceItems = model.devices.flatMap(d => d.items).map(i => i.blocks[0].sourceItem).filter(Boolean);
    itemId = sourceItems.reduce((n,i) => Math.max(n,i.id),0);
    photoId = [...usedAssets].reduce((n,id) => Math.max(n,assets.get(id).sourcePhoto?.id || 0),0);
    let deviceId = model.devices.reduce((n,d) => Math.max(n,d.block.sourceDevice?.id || 0),0);
    const usedDeviceIds = new Set(), usedItemIds = new Set(), usedPhotoIds = new Set(), usedPaths = new Set();
    const devices = model.devices.map((device, deviceIndex) => {
      const grouped = new Map();
      for (const item of device.items) {
        const key = C.normalize(item.name);
        if (!grouped.has(key)) grouped.set(key, []);
        grouped.get(key).push(item);
      }
      const items = [...grouped.values()].map((group, index) => {
        const first = group[0];
        const note = group.reduce((text, i) => C.appendNote(text, i.note), '');
        const conclusion = mergeConclusion(group);
        const source = first.blocks[0].sourceItem;
        let id = source?.id && !usedItemIds.has(source.id) ? source.id : ++itemId;
        while (usedItemIds.has(id)) id = ++itemId;
        usedItemIds.add(id);
        const hashes = new Set();
        const photos = [];
        for (const item of group) for (const assetId of item.images) {
          const asset = assets.get(assetId);
          if (group.length > 1 && hashes.has(asset.sha256)) { duplicatesSkipped++; continue; }
          hashes.add(asset.sha256);
          const sourcePhoto = asset.sourcePhoto;
          let imageId = sourcePhoto?.id && !usedPhotoIds.has(sourcePhoto.id) ? sourcePhoto.id : ++photoId;
          while (usedPhotoIds.has(imageId)) imageId = ++photoId;
          usedPhotoIds.add(imageId);
          let originalPath = sourcePhoto?.originalPath && !usedPaths.has(sourcePhoto.originalPath)
            ? sourcePhoto.originalPath
            : `originals/${C.safeSegment(device.typeName)}/${C.safeSegment(device.name)}_${deviceIndex + 1}/photo_${imageId}.${asset.extension}`;
          let pathSalt = 0;
          while (usedPaths.has(originalPath)) originalPath = `originals/${C.safeSegment(device.typeName)}/${C.safeSegment(device.name)}_${deviceIndex + 1}/photo_${imageId}_${++pathSalt}.${asset.extension}`;
          usedPaths.add(originalPath);
          let thumbnailPath = sourcePhoto?.thumbnailPath && !usedPaths.has(sourcePhoto.thumbnailPath)
            ? sourcePhoto.thumbnailPath
            : `thumbnails/photo_${imageId}.jpg`;
          pathSalt = 0;
          while (usedPaths.has(thumbnailPath)) thumbnailPath = `thumbnails/photo_${imageId}_${++pathSalt}.jpg`;
          usedPaths.add(thumbnailPath);
          originals.push({ path: originalPath, asset });
          thumbnails.push({ path: thumbnailPath, bytes: asset.thumbnail });
          let browserPath = originalPath;
          if (asset.browserBytes) {
            browserPath = sourcePhoto?.browserPath && sourcePhoto.browserPath.startsWith('previews/') && !usedPaths.has(sourcePhoto.browserPath)
              ? sourcePhoto.browserPath
              : `previews/photo_${imageId}.jpg`;
            pathSalt = 0;
            while (usedPaths.has(browserPath)) browserPath = `previews/photo_${imageId}_${++pathSalt}.jpg`;
            usedPaths.add(browserPath);
            browserFiles.push({ path: browserPath, bytes: asset.browserBytes });
          }
          photos.push({ ...sourcePhoto, id: imageId, createdAt: sourcePhoto?.createdAt ?? now,
            sortOrder: group.length === 1 && sourcePhoto ? sourcePhoto.sortOrder : photos.length, sha256: asset.sha256, fileSize: asset.bytes.length,
            mimeType: asset.mimeType, originalPath, browserPath, thumbnailPath, thumbnailAvailable: asset.thumbnailAvailable });
        }
        const isNotApplicable = conclusion === 'notApplicable';
        const isKeyScreenshot = group.some(i => i.isKeyScreenshot);
        const changed = source && (group.length > 1 || first.name !== source.name || note !== source.note || isKeyScreenshot !== source.isKeyScreenshot ||
          (conclusion !== 'noncompliant') !== source.isCompliant || isNotApplicable !== source.isNotApplicable);
        return { ...source, id, name: first.name, displayOrder: source?.displayOrder ?? index, isKeyScreenshot,
          wordOrder: isKeyScreenshot ? source?.wordOrder ?? source?.displayOrder ?? index : source?.wordOrder ?? null,
          excludedFromProgress: source?.excludedFromProgress ?? (first.name === '其他'), isTemporary: source?.isTemporary ?? true,
          isCompliant: conclusion !== 'noncompliant', isNotApplicable, note, verificationMethod: source?.verificationMethod ?? '', updatedAt: changed || !source ? now : source.updatedAt,
          isRecorded: isNotApplicable || !!note.trim() || photos.length > 0, photos };
      });
      const progressItems = items.filter(i => !i.excludedFromProgress);
      const source = device.block.sourceDevice;
      let nextDeviceId = source?.id && !usedDeviceIds.has(source.id) ? source.id : ++deviceId;
      while (usedDeviceIds.has(nextDeviceId)) nextDeviceId = ++deviceId;
      usedDeviceIds.add(nextDeviceId);
      const requiresEvidence = source?.requiresEvidence ?? true;
      return { ...source, id: nextDeviceId, name: device.name, typeName: device.typeName, createdAt: source?.createdAt ?? now, requiresEvidence,
        recordedCount: progressItems.filter(i => i.isRecorded).length, totalCount: progressItems.length,
        missingKeyScreenshotCount: requiresEvidence ? items.filter(i => i.isKeyScreenshot && !i.isNotApplicable && !i.photos.length).length : 0, items };
    });
    const project = { ...options.projectMeta, id: options.projectMeta?.id || 1, name: projectName, createdAt: options.projectMeta?.createdAt ?? now };
    const summary = { deviceCount: devices.length, itemCount: devices.reduce((n,d) => n + d.items.length,0), photoCount: originals.length };
    const data = { schemaVersion: '1.2', exportedAt: now, project, summary, devices };
    const manifest = { format: 'dengbao-evidence-project', formatVersion: '1.2', exportedAt: new Date(now).toISOString(),
      project: { ...project, createdAt: new Date(project.createdAt).toISOString() }, summary,
      photos: devices.flatMap(d => d.items.flatMap(i => i.photos.map(p => ({ id: p.id, originalPath: p.originalPath,
        browserPath: p.browserPath, thumbnailPath: p.thumbnailPath, fileSize: p.fileSize, sha256: p.sha256 })))) };
    return { data, manifest, originals, thumbnails, browserFiles, duplicatesSkipped };
  }
  function viewerSource() {
    return new TextDecoder().decode(Uint8Array.from(atob(document.getElementById('viewer-template').textContent.trim()), c => c.charCodeAt(0)));
  }
  async function exportZip(model, assets, options, progress) {
    if (!bundledToolSource) throw Error("资料工具尚未载入完成，请稍后重试");
    const result = await packageData(model, assets, options, progress);
    const zip = new JSZip();
    const date = new Date(result.data.exportedAt);
    const { MAX_PKG_BYTES, MAX_PKG_EXPANDED, MAX_PKG_FILES, MAX_PKG_JSON } = AsterPackageImporter;
    const tooLarge = () => Error('浏览包超出单包限制，请按设备分批整理后导出');
    const encoder = new TextEncoder();
    let entryCount = 0, expandedSize = 0, storedSize = 0;
    const add = (path, bytes, compress = false) => {
      const existing = zip.file(path);
      if (existing) throw Error(`导出路径重复：${path}`);
      const size = typeof bytes === 'string' ? encoder.encode(bytes).byteLength : bytes.byteLength;
      expandedSize += size;
      if (!compress) storedSize += size;
      if (++entryCount > MAX_PKG_FILES || expandedSize > MAX_PKG_EXPANDED || storedSize > MAX_PKG_BYTES ||
          ((path === 'data.js' || path === 'manifest.json') && size > MAX_PKG_JSON)) throw tooLarge();
      zip.file(path, bytes, { binary: typeof bytes !== 'string', date, createFolders: false, compression: compress ? 'DEFLATE' : 'STORE' });
    };
    add('index.html', viewerSource(), true);
    add('tools.html', bundledToolSource, true);
    add('data.js', `window.EVIDENCE_EXPORT = ${JSON.stringify(result.data).replace(/</g, '\\u003c').replace(/\u2028/g, '\\u2028').replace(/\u2029/g, '\\u2029')};\n`, true);
    add('manifest.json', JSON.stringify(result.manifest, null, 2), true);
    for (const photo of result.originals) add(photo.path, photo.asset.bytes);
    for (const thumb of result.thumbnails) add(thumb.path, thumb.bytes);
    for (const preview of result.browserFiles) if (!zip.file(preview.path)) add(preview.path, preview.bytes);
    const description = options.isMergedPackage
      ? '本浏览包由 Aster 资料工具合并多份 PC 浏览包并编辑后生成。已重新映射跨包冲突编号与路径，各原图字节和原始日期已保留。'
      : options.projectMeta
        ? '本浏览包由 Aster 资料工具编辑后生成。原图字节、项目和照片的原始日期已保留，已修改取证项的更新时间为编辑导出时间。'
        : '本浏览包由 Word 转换生成。照片保留 DOCX 内嵌图像字节，无法恢复 Word 压缩前的原图。创建和照片记录日期为转换时间，不代表拍摄日期。未明确记录的符合程度默认为符合，请以人工核查结果为准。';
    add('转换说明.txt', `${description}\n合并时去除同项重复照片 ${result.duplicatesSkipped} 张。\n来源资料：\n${options.sourceNames.join('\n')}\n`, true);
    const bytes = await zip.generateAsync({ type: 'uint8array', compressionOptions: { level: 6 }, streamFiles: true }, info => progress(35 + Math.round(info.percent * .65), '正在打包浏览包'));
    if (bytes.byteLength > MAX_PKG_BYTES) throw tooLarge();
    return { bytes, ...result };
  }
  const WORD_DEFAULT_IMAGE_DPI = 96;
  const WORD_EMU_PER_INCH = 914400;
  const WORD_A4_CONTENT_WIDTH_IN = 6.2677;
  const WORD_MAX_IMAGE_HEIGHT_IN = 8.8;
  const WORD_MAX_RASTER_EDGE_PX = 2400;
  const xmlSafe = value => String(value ?? '').replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\uFFFE\uFFFF]/g, '');
  const xmlEsc = value => xmlSafe(value).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;').replace(/'/g, '&apos;');
  const wordTextTag = value => {
    const clean = xmlSafe(value);
    return `<w:t${/^\s|\s$/.test(clean) ? ' xml:space="preserve"' : ''}>${xmlEsc(clean)}</w:t>`;
  };
  function jpegExifOrientation(bytes) {
    if (bytes.length < 12 || bytes[0] !== 0xFF || bytes[1] !== 0xD8) return 1;
    let pos = 2;
    while (pos + 4 <= bytes.length) {
      if (bytes[pos] !== 0xFF) break;
      const marker = bytes[pos + 1];
      if (marker === 0xD9 || marker === 0xDA) break;
      if (marker === 0x00 || (marker >= 0xD0 && marker <= 0xD8)) { pos += 2; continue; }
      const size = (bytes[pos + 2] << 8) | bytes[pos + 3];
      if (size < 2 || pos + 2 + size > bytes.length) break;
      if (marker === 0xE1 && size >= 16 && bytes[pos + 4] === 0x45 && bytes[pos + 5] === 0x78 && bytes[pos + 6] === 0x69 && bytes[pos + 7] === 0x66 && bytes[pos + 8] === 0 && bytes[pos + 9] === 0) {
        const tiff = pos + 10;
        const little = bytes[tiff] === 0x49 && bytes[tiff + 1] === 0x49;
        const read16 = o => (tiff + o + 2 <= bytes.length) ? (little ? (bytes[tiff + o] | (bytes[tiff + o + 1] << 8)) : ((bytes[tiff + o] << 8) | bytes[tiff + o + 1])) : 0;
        const read32 = o => (tiff + o + 4 <= bytes.length) ? (little ? (bytes[tiff + o] | (bytes[tiff + o + 1] << 8) | (bytes[tiff + o + 2] << 16) | (bytes[tiff + o + 3] << 24)) >>> 0 : (((bytes[tiff + o] << 24) | (bytes[tiff + o + 1] << 16) | (bytes[tiff + o + 2] << 8) | bytes[tiff + o + 3]) >>> 0)) : 0;
        if (read16(2) !== 42) return 1;
        const ifdOffset = read32(4);
        const count = read16(ifdOffset);
        for (let i = 0; i < count; i++) {
          const entry = ifdOffset + 2 + i * 12;
          if (tiff + entry + 12 > bytes.length) break;
          if (read16(entry) === 0x0112) {
            const val = read16(entry + 8);
            return val >= 1 && val <= 8 ? val : 1;
          }
        }
        return 1;
      }
      pos += 2 + size;
    }
    return 1;
  }
  async function decodeWordBitmap(asset) {
    if (!asset.url) asset.url = URL.createObjectURL(new Blob([asset.bytes], { type: asset.mimeType }));
    if (asset.browserBytes && !asset.browserUrl) asset.browserUrl = URL.createObjectURL(new Blob([asset.browserBytes], { type: 'image/jpeg' }));
    const candidates = [asset.url, asset.browserUrl].filter(Boolean);
    for (const src of candidates) {
      const img = new Image();
      img.src = src;
      try {
        await img.decode();
        if (img.naturalWidth > 0 && img.naturalHeight > 0) return { img, usedBrowserPreview: src === asset.browserUrl };
      } catch {}
    }
    return null;
  }
  async function prepareWordPhoto(asset, index, deviceName, itemName) {
    const decoded = await decodeWordBitmap(asset);
    if (!decoded) throw Error(`无法解析图片用于 Word 导出：${deviceName} / ${itemName}`);
    const { img, usedBrowserPreview } = decoded;
    const widthPx = img.naturalWidth, heightPx = img.naturalHeight;
    const orientation = asset.mimeType === 'image/jpeg' ? jpegExifOrientation(asset.bytes) : 1;
    const embeddableDirect = !usedBrowserPreview &&
      ['image/jpeg', 'image/png', 'image/gif'].includes(asset.mimeType) &&
      Math.max(widthPx, heightPx) <= WORD_MAX_RASTER_EDGE_PX &&
      (asset.mimeType !== 'image/jpeg' || orientation === 1);
    const pad = String(index).padStart(3, '0');
    if (embeddableDirect) {
      const ext = asset.mimeType === 'image/jpeg' ? 'jpg' : asset.mimeType === 'image/png' ? 'png' : 'gif';
      return { mediaName: `image_${pad}.${ext}`, contentType: asset.mimeType, relationshipId: `rIdImg${index}`, bytes: asset.bytes, widthPx, heightPx };
    }
    const scale = Math.min(1, WORD_MAX_RASTER_EDGE_PX / Math.max(widthPx, heightPx));
    const targetW = Math.max(1, Math.round(widthPx * scale));
    const targetH = Math.max(1, Math.round(heightPx * scale));
    const canvas = document.createElement('canvas');
    canvas.width = targetW;
    canvas.height = targetH;
    const ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, targetW, targetH);
    ctx.drawImage(img, 0, 0, targetW, targetH);
    const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.94));
    if (!blob) throw Error(`生成 Word 图片失败：${deviceName} / ${itemName}`);
    return { mediaName: `image_${pad}.jpg`, contentType: 'image/jpeg', relationshipId: `rIdImg${index}`, bytes: new Uint8Array(await blob.arrayBuffer()), widthPx: targetW, heightPx: targetH };
  }
  function wordImageExtent(widthPx, heightPx) {
    const naturalWidth = widthPx / WORD_DEFAULT_IMAGE_DPI;
    const naturalHeight = heightPx / WORD_DEFAULT_IMAGE_DPI;
    const scale = Math.min(1, WORD_A4_CONTENT_WIDTH_IN / naturalWidth, WORD_MAX_IMAGE_HEIGHT_IN / naturalHeight);
    return [
      Math.max(1, Math.round(naturalWidth * scale * WORD_EMU_PER_INCH)),
      Math.max(1, Math.round(naturalHeight * scale * WORD_EMU_PER_INCH))
    ];
  }
  function collectKeyWordDevices(model, approvedSet) {
    const out = [];
    for (const device of model.devices) {
      const grouped = new Map();
      device.items.forEach((item, idx) => {
        const key = C.normalize(item.name);
        if (!grouped.has(key)) grouped.set(key, []);
        grouped.get(key).push({ item, idx });
      });
      const keyItems = [];
      for (const group of grouped.values()) {
        if (group.length > 1 && !approvedSet?.has(`${device.key}|${C.normalize(group[0].item.name)}`)) {
          throw Error('同设备存在同名取证项，请先确认合并或修改名称');
        }
        const isKey = group.some(g => g.item.isKeyScreenshot);
        if (!isKey) continue;
        const assetIds = [];
        for (const { item } of group) for (const id of item.images) {
          assetIds.push({ id, checkDup: group.length > 1 });
        }
        const source = group[0].item.blocks[0].sourceItem;
        keyItems.push({
          name: group[0].item.name,
          wordOrder: source?.wordOrder ?? null,
          displayOrder: source?.displayOrder ?? group[0].idx,
          fallbackOrder: group[0].idx,
          rawAssets: assetIds
        });
      }
      keyItems.sort((a, b) => (a.wordOrder ?? Number.MAX_SAFE_INTEGER) - (b.wordOrder ?? Number.MAX_SAFE_INTEGER) || a.displayOrder - b.displayOrder || a.fallbackOrder - b.fallbackOrder);
      if (keyItems.length) out.push({ name: device.name, items: keyItems });
    }
    return out;
  }
  async function appendToWordTemplate(file, generatedParts, photos, date) {
    if (!/\.docx$/i.test(file.name) || file.size > C.MAX_FILE) throw Error('请选择 200 MiB 以内的 .docx 模板');
    const bytes = new Uint8Array(await file.arrayBuffer());
    C.inspectZip(bytes);
    const zip = await JSZip.loadAsync(bytes, { checkCRC32: true });
    if (Object.keys(zip.files).some(name => /(?:^|\/)vbaProject\.bin$|^_xmlsignatures\//i.test(name))) throw Error('请选择无宏、无数字签名的 .docx 模板');

    const { w, r, a } = C.NS;
    const wp = 'http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing';
    const relNs = 'http://schemas.openxmlformats.org/package/2006/relationships';
    const ctNs = 'http://schemas.openxmlformats.org/package/2006/content-types';
    const documentPath = 'word/document.xml';
    const relsPath = 'word/_rels/document.xml.rels';
    const typesPath = '[Content_Types].xml';
    const read = async (path, fallback) => {
      const entry = zip.file(path);
      if (!entry && !fallback) throw Error(`模板缺少 ${path}`);
      return C.xml(entry ? await entry.async('string') : fallback);
    };
    const elements = (node, ns, name) => [...node.getElementsByTagNameNS(ns, name)];
    const [doc, rels, types] = await Promise.all([
      read(documentPath), read(relsPath, `<Relationships xmlns="${relNs}"/>`), read(typesPath)
    ]);
    const [body] = elements(doc, w, 'body');
    if (!body || !elements(types, ctNs, 'Override').some(e => e.getAttribute('PartName') === '/' + documentPath &&
        e.getAttribute('ContentType') === 'application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml')) {
      throw Error('模板需要包含标准 Word 正文');
    }
    const token = 'Aster' + crypto.randomUUID().replace(/-/g, '') + '_';
    const add = (doc, namespace, name, attrs) => {
      const element = doc.createElementNS(namespace, name);
      for (const [key, value] of Object.entries(attrs)) element.setAttribute(key, value);
      doc.documentElement.append(element);
    };
    const sourceParts = new Map(generatedParts);
    const stylesRel = elements(rels, relNs, 'Relationship').find(e => e.getAttribute('Type') === r + '/styles');
    const stylesPath = stylesRel ? C.resolveTarget(stylesRel.getAttribute('Target') || '') : `word/${token}styles.xml`;
    const sourceStyles = C.xml(sourceParts.get('word/styles.xml'));
    const styles = stylesRel ? await read(stylesPath) : C.xml(`<w:styles xmlns:w="${w}"/>`);
    if (!stylesRel) {
      add(rels, relNs, 'Relationship', { Id: token + 'styles', Type: r + '/styles', Target: stylesPath.slice(5) });
      add(types, ctNs, 'Override', { PartName: '/' + stylesPath, ContentType: 'application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml' });
    }
    const styleIds = new Map(elements(sourceStyles, w, 'style').map(style => {
      const id = style.getAttributeNS(w, 'styleId');
      return [id, token + id];
    }));
    for (const style of elements(sourceStyles, w, 'style')) {
      const copy = styles.importNode(style, true);
      copy.setAttributeNS(w, 'w:styleId', styleIds.get(copy.getAttributeNS(w, 'styleId')));
      copy.removeAttributeNS(w, 'default');
      for (const name of ['name', 'basedOn', 'next', 'link']) for (const field of elements(copy, w, name)) {
        const value = field.getAttributeNS(w, 'val');
        field.setAttributeNS(w, 'w:val', name === 'name' ? token + value : styleIds.get(value) || value);
      }
      styles.documentElement.append(copy);
    }
    for (const photo of photos) {
      const target = 'media/' + token + photo.mediaName;
      add(rels, relNs, 'Relationship', { Id: token + photo.relationshipId, Type: r + '/image', Target: target });
      add(types, ctNs, 'Override', { PartName: '/word/' + target, ContentType: photo.contentType });
      zip.file('word/' + target, photo.bytes, { date, compression: 'STORE', createFolders: false });
    }
    const section = [...body.children].findLast(el => el.namespaceURI === w && el.localName === 'sectPr') || null;
    const page = section && elements(section, w, 'pgSz')[0];
    const margin = section && elements(section, w, 'pgMar')[0];
    const measure = (element, name, fallback) => Number(element?.getAttributeNS(w, name) || fallback);
    const maxWidth = Math.max(1, measure(page, 'w', 11906) - measure(margin, 'left', 1440) -
      measure(margin, 'right', 1440) - measure(margin, 'gutter', 0)) * 635;
    const maxHeight = Math.max(1, measure(page, 'h', 16838) - measure(margin, 'top', 1440) -
      measure(margin, 'bottom', 1440) - 240) * 635;
    const templateParts = await Promise.all(zip.file(/^word\/(?:header|footer|footnotes|endnotes)\w*\.xml$/).map(entry => read(entry.name)));
    let drawingId = [doc, ...templateParts].reduce((max, part) =>
      elements(part, wp, 'docPr').reduce((id, drawing) => Math.max(id, Number(drawing.getAttribute('id')) || 0), max), 0);
    const generatedBody = elements(C.xml(sourceParts.get(documentPath)), w, 'body')[0];
    const paragraphs = [...generatedBody.children].filter(el => el.namespaceURI === w && el.localName === 'p');
    for (const [index, paragraph] of paragraphs.entries()) {
      const copy = doc.importNode(paragraph, true);
      const props = elements(copy, w, 'pPr')[0];
      const style = elements(props, w, 'pStyle')[0] || props.insertBefore(doc.createElementNS(w, 'w:pStyle'), props.firstChild);
      style.setAttributeNS(w, 'w:val', styleIds.get(style.getAttributeNS(w, 'val') || 'Normal'));
      if (index === 0) style.after(doc.createElementNS(w, 'w:pageBreakBefore'));
      for (const drawing of elements(copy, wp, 'docPr')) drawing.setAttribute('id', String(++drawingId));
      for (const blip of elements(copy, a, 'blip')) blip.setAttributeNS(r, 'r:embed', token + blip.getAttributeNS(r, 'embed'));
      for (const extent of [...elements(copy, wp, 'extent'), ...elements(copy, a, 'ext')]) {
        const cx = Number(extent.getAttribute('cx')), cy = Number(extent.getAttribute('cy'));
        const scale = Math.min(1, maxWidth / cx, maxHeight / cy);
        extent.setAttribute('cx', Math.max(1, Math.floor(cx * scale)));
        extent.setAttribute('cy', Math.max(1, Math.floor(cy * scale)));
      }
      body.insertBefore(copy, section);
    }
    const serializer = new XMLSerializer();
    for (const [path, part] of [[documentPath, doc], [relsPath, rels], [stylesPath, styles], [typesPath, types]]) {
      const content = serializer.serializeToString(part);
      C.xml(content);
      zip.file(path, content, { date, compression: 'DEFLATE', createFolders: false });
    }
    return zip;
  }
  async function exportWord(model, assets, options, progress = () => {}) {
    const projectName = options.projectName.trim();
    if (!projectName) throw Error('请填写项目名称');
    if (!model.devices.length) throw Error('尚无设备可导出');
    if (model.duplicateDevices.length) throw Error('存在同名设备，请先修改或合并同名设备');
    if (model.unresolved.length) throw Error('还有待核对或未归属内容，请先处理');
    if (model.warnings.length && !options.acceptWarnings) throw Error('请先确认文档解析提示');
    const approved = new Set(options.approvedMerges);
    const candidates = collectKeyWordDevices(model, approved);
    const planDevices = [];
    for (const dev of candidates) {
      const items = [];
      for (const item of dev.items) {
        const hashes = new Set(), itemAssets = [];
        for (const ref of item.rawAssets) {
          const asset = assets.get(ref.id);
          if (!asset) throw Error('内嵌图片未完整载入');
          if (ref.checkDup && hashes.has(asset.sha256)) continue;
          hashes.add(asset.sha256);
          itemAssets.push(asset);
        }
        if (itemAssets.length) items.push({ name: item.name, assets: itemAssets });
      }
      if (items.length) planDevices.push({ name: dev.name, items });
    }
    const totalPhotos = planDevices.reduce((n, d) => n + d.items.reduce((s, i) => s + i.assets.length, 0), 0);
    if (!totalPhotos) throw Error('当前没有可导出的关键截图：请先为包含图片的取证项勾选“关键截图项”');
    const preparedDevices = [];
    const allPhotos = [];
    let imageIndex = 0;
    for (const dev of planDevices) {
      const prepItems = [];
      for (const item of dev.items) {
        const prepPhotos = [];
        for (const asset of item.assets) {
          imageIndex++;
          progress(Math.round(imageIndex / totalPhotos * 70), `正在准备关键截图：${imageIndex} / ${totalPhotos}`);
          const photo = await prepareWordPhoto(asset, imageIndex, dev.name, item.name);
          prepPhotos.push(photo);
          allPhotos.push(photo);
          if (imageIndex % 8 === 0) await yieldFrame();
        }
        prepItems.push({ name: item.name, photos: prepPhotos });
      }
      preparedDevices.push({ name: dev.name, items: prepItems });
    }
    const createdAt = options.projectMeta?.createdAt ?? options.now ?? Date.now();
    const xmlHeader = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>';
    const extTypes = new Map();
    for (const p of allPhotos) {
      const ext = p.mediaName.split('.').pop();
      if (!extTypes.has(ext)) extTypes.set(ext, p.contentType);
    }
    const contentTypesXml = `${xmlHeader}<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>${[...extTypes].map(([ext, ct]) => `<Default Extension="${xmlEsc(ext)}" ContentType="${xmlEsc(ct)}"/>`).join('')}<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/><Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/></Types>`;
    const packageRelsXml = `${xmlHeader}<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/></Relationships>`;
    const docRelsXml = `${xmlHeader}<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rIdStyles" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>${allPhotos.map(p => `<Relationship Id="${p.relationshipId}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/${xmlEsc(p.mediaName)}"/>`).join('')}</Relationships>`;
    const coreXml = `${xmlHeader}<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"><dc:title>${xmlEsc(projectName)}关键设备截图</dc:title><dc:creator>等保现场取证</dc:creator><dcterms:created xsi:type="dcterms:W3CDTF">${new Date(createdAt).toISOString()}</dcterms:created></cp:coreProperties>`;
    const appXml = `${xmlHeader}<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties" xmlns:vt="http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes"><Application>等保现场取证</Application><AppVersion>1.0</AppVersion></Properties>`;
    const runFonts = '<w:rFonts w:ascii="仿宋" w:hAnsi="仿宋" w:eastAsia="仿宋" w:cs="仿宋"/>';
    const headingStyle = (id, name, sz, before, after, lvl) => `<w:style w:type="paragraph" w:styleId="${id}"><w:name w:val="${name}"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:uiPriority w:val="${lvl + 1}"/><w:qFormat/><w:pPr><w:keepNext/><w:keepLines/><w:spacing w:before="${before}" w:after="${after}" w:line="264" w:lineRule="auto"/><w:outlineLvl w:val="${lvl}"/></w:pPr><w:rPr>${runFonts}<w:b/><w:color w:val="000000"/><w:sz w:val="${sz}"/><w:szCs w:val="${sz}"/></w:rPr></w:style>`;
    const stylesXml = `${xmlHeader}<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:docDefaults><w:rPrDefault><w:rPr>${runFonts}<w:sz w:val="22"/><w:szCs w:val="22"/><w:lang w:val="zh-CN" w:eastAsia="zh-CN"/></w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:before="0" w:after="120" w:line="264" w:lineRule="auto"/></w:pPr></w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/><w:pPr><w:spacing w:before="0" w:after="120" w:line="264" w:lineRule="auto"/></w:pPr><w:rPr>${runFonts}<w:sz w:val="22"/><w:szCs w:val="22"/></w:rPr></w:style>${headingStyle('Heading1', 'heading 1', 44, 320, 160, 0)}${headingStyle('Heading2', 'heading 2', 36, 240, 120, 1)}${headingStyle('Heading3', 'heading 3', 32, 160, 80, 2)}</w:styles>`;
    const writeHeading = (styleId, text) => `<w:p><w:pPr><w:pStyle w:val="${styleId}"/></w:pPr><w:r>${wordTextTag(text)}</w:r></w:p>`;
    let drawingId = 1;
    const writeImageParagraph = photo => {
      const [cx, cy] = wordImageExtent(photo.widthPx, photo.heightPx);
      const id = drawingId++;
      return `<w:p><w:pPr><w:keepLines/><w:spacing w:before="0" w:after="120" w:line="240" w:lineRule="auto"/></w:pPr><w:r><w:drawing><wp:inline distT="0" distB="0" distL="0" distR="0"><wp:extent cx="${cx}" cy="${cy}"/><wp:docPr id="${id}" name="取证照片${id}" descr="关键设备截图"/><wp:cNvGraphicFramePr><a:graphicFrameLocks noChangeAspect="1"/></wp:cNvGraphicFramePr><a:graphic><a:graphicData uri="http://schemas.openxmlformats.org/drawingml/2006/picture"><pic:pic><pic:nvPicPr><pic:cNvPr id="0" name="${xmlEsc(photo.mediaName)}"/><pic:cNvPicPr/></pic:nvPicPr><pic:blipFill><a:blip r:embed="${photo.relationshipId}"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill><pic:spPr><a:xfrm><a:off x="0" y="0"/><a:ext cx="${cx}" cy="${cy}"/></a:xfrm><a:prstGeom prst="rect"><a:avLst/></a:prstGeom></pic:spPr></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>`;
    };
    const bodyXml = [
      writeHeading('Heading1', projectName),
      ...preparedDevices.map(dev => writeHeading('Heading2', dev.name) + dev.items.map(item => writeHeading('Heading3', item.name) + item.photos.map(writeImageParagraph).join('')).join(''))
    ].join('');
    const documentXml = `${xmlHeader}<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>${bodyXml}<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="708" w:footer="708" w:gutter="0"/></w:sectPr></w:body></w:document>`;
    const xmlEntries = [
      ['[Content_Types].xml', contentTypesXml],
      ['_rels/.rels', packageRelsXml],
      ['docProps/core.xml', coreXml],
      ['docProps/app.xml', appXml],
      ['word/styles.xml', stylesXml],
      ['word/_rels/document.xml.rels', docRelsXml],
      ['word/document.xml', documentXml]
    ];
    const parser = new DOMParser();
    for (const [name, content] of xmlEntries) {
      if (parser.parseFromString(content, 'application/xml').getElementsByTagName('parsererror').length) {
        throw Error(`生成 Word XML 结构错误：${name}`);
      }
    }
    const fileDate = new Date(options.now || Date.now());
    let zip;
    if (options.wordTemplate) {
      progress(72, '正在套用 Word 模板');
      zip = await appendToWordTemplate(options.wordTemplate, xmlEntries, allPhotos, fileDate);
    } else {
      zip = new JSZip();
      for (const [name, content] of xmlEntries) zip.file(name, content, { date: fileDate, compression: 'DEFLATE', createFolders: false });
      for (const photo of allPhotos) zip.file(`word/media/${photo.mediaName}`, photo.bytes, { binary: true, date: fileDate, compression: 'STORE', createFolders: false });
    }
    const bytes = await zip.generateAsync({ type: 'uint8array', compressionOptions: { level: 6 }, streamFiles: true }, info => progress(70 + Math.round(info.percent * 0.3), '正在生成关键截图 Word'));
    return {
      bytes,
      projectName,
      summary: { deviceCount: preparedDevices.length, itemCount: preparedDevices.reduce((n, d) => n + d.items.length, 0), photoCount: totalPhotos }
    };
  }
  async function previewHtml(model, assets, options) {
    const result = await packageData(model, assets, options);
    const data = structuredClone(result.data);
    const lookup = new Map(result.originals.map(p => [p.path, p.asset]));
    for (const device of data.devices) for (const item of device.items) for (const photo of item.photos) {
      const asset = lookup.get(photo.originalPath);
      photo.originalPath = asset.url; photo.browserPath = asset.browserUrl || asset.url; photo.thumbnailPath = asset.thumbUrl;
    }
    return viewerSource().replace(/<a class="tools-link"[^>]*>资料工具<\/a>/, '').replace('<script src="data.js"></script>', () => `<script>window.EVIDENCE_EXPORT=${JSON.stringify(data).replace(/</g, '\\u003c').replace(/\u2028/g, '\\u2028').replace(/\u2029/g, '\\u2029')};</script>`);
  }
  global.AsterWordExporter = { prepareAsset, mergeConclusion, packageData, exportZip, exportWord, previewHtml, viewerSource };
})(globalThis);
