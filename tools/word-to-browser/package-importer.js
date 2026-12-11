/* Read an explicitly selected, extracted Aster project directory. Never execute its data.js or HTML. */
(function (global) {
  'use strict';
  const C = global.AsterWordCore;
  function safePath(path) {
    return typeof path === 'string' && path.length > 0 && !/^[a-z]:|^\/|[\\\x00]/i.test(path) && path.split('/').every(part => part && part !== '.' && part !== '..');
  }
  const integer = (value, label, minimum = 0) => {
    if (!Number.isSafeInteger(value) || value < minimum) throw Error(`浏览包${label}无效`);
    return value;
  };
  const MAX_PKG_BYTES = 400 * 1024 * 1024;
  const MAX_PKG_EXPANDED = 600 * 1024 * 1024;
  const MAX_PKG_FILES = 65534;
  const MAX_PKG_JSON = 32 * 1024 * 1024;
  function isIgnoredSegment(segments) {
    return segments.some(part => part === '.DS_Store' || part === '__MACOSX' || part.startsWith('._'));
  }
  function inspectPackageZip(bytes, fileName) {
    if (bytes.length > MAX_PKG_BYTES) throw Error(`${fileName}：单个浏览包 ZIP 不能超过 400 MiB`);
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let end = -1;
    for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 65557); i--) {
      if (view.getUint32(i, true) === 0x06054b50 && i + 22 + view.getUint16(i + 20, true) === bytes.length) { end = i; break; }
    }
    if (end < 0) throw Error(`${fileName}：不是有效的 ZIP 浏览包文件`);
    const count = view.getUint16(end + 10, true);
    const start = view.getUint32(end + 16, true);
    const centralSize = view.getUint32(end + 12, true);
    if (count > MAX_PKG_FILES || count === 65535 || start + centralSize > end || view.getUint16(end + 4, true) !== 0 ||
        view.getUint16(end + 6, true) !== 0 || view.getUint16(end + 8, true) !== count) throw Error(`${fileName}：浏览包 ZIP 结构或文件数量超出支持范围`);
    let at = start, total = 0;
    const seen = new Set(), sizes = new Map();
    for (let i = 0; i < count; i++) {
      if (at + 46 > end || view.getUint32(at, true) !== 0x02014b50) throw Error(`${fileName}：浏览包 ZIP 目录损坏`);
      const flags = view.getUint16(at + 8, true);
      const size = view.getUint32(at + 24, true);
      const length = view.getUint16(at + 28, true);
      const next = at + 46 + length + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
      if (next > start + centralSize || flags & 1 || size === 0xffffffff) throw Error(`${fileName}：不支持加密或 ZIP64 浏览包`);
      const rawName = new TextDecoder().decode(bytes.subarray(at + 46, at + 46 + length));
      const plain = rawName.replace(/\/+$/, '');
      if (plain && (/^\/|^[a-z]:/i.test(rawName) || /[\\\x00]/.test(rawName) || plain.split('/').some(p => !p || p === '.' || p === '..') || seen.has(rawName))) {
        throw Error(`${fileName}：浏览包包含重复文件或不安全路径`);
      }
      seen.add(rawName);
      if (!rawName.endsWith('/')) {
        total += size;
        sizes.set(plain, size);
        if (total > MAX_PKG_EXPANDED) throw Error(`${fileName}：浏览包解压后超过 600 MiB，请分批整理`);
        if (/(?:^|\/)(?:data\.js|manifest\.json)$/i.test(rawName) && size > MAX_PKG_JSON) throw Error(`${fileName}：浏览包数据文件过大`);
      }
      at = next;
    }
    if (at !== start + centralSize) throw Error(`${fileName}：浏览包 ZIP 目录长度不符`);
    return { count, total, sizes };
  }
  async function parseEntries(folderName, totalSize, paths, docId, progress = () => {}) {
    for (const path of ['index.html', 'data.js', 'manifest.json']) if (!paths.has(path)) throw Error(`所选浏览包缺少 ${path}，请选择完整的 Aster PC 浏览包`);
    if (paths.get('data.js').size > MAX_PKG_JSON || paths.get('manifest.json').size > MAX_PKG_JSON) throw Error('浏览包数据文件过大');
    const dataText = (await paths.get('data.js').readText()).trim();
    const match = /^window\.EVIDENCE_EXPORT\s*=\s*([\s\S]*?)\s*;?$/.exec(dataText);
    if (!match) throw Error('浏览包数据文件格式不正确');
    let data, manifest;
    try { data = JSON.parse(match[1]); manifest = JSON.parse(await paths.get('manifest.json').readText()); }
    catch { throw Error('浏览包数据不是有效 JSON，未执行任何脚本'); }
    if (manifest.format !== 'dengbao-evidence-project' || manifest.formatVersion !== '1.2' || data.schemaVersion !== '1.2') throw Error('目前支持 Aster 格式 1.2 的单项目浏览包');
    if (!data.project || typeof data.project.name !== 'string' || !data.project.name.trim() || !Array.isArray(data.devices)) throw Error('浏览包缺少项目信息或设备列表');
    integer(data.project.id, '项目编号', 1); integer(data.project.createdAt, '项目日期');
    if (manifest.project?.id !== data.project.id || manifest.project?.name !== data.project.name) throw Error('项目信息与浏览包清单不一致');
    const doc = { id: docId, name: folderName, size: totalSize, kind: 'browser', sourceProject: structuredClone(data.project), blocks: [], warnings: [] };
    const assets = new Map(), deviceIds = new Set(), itemIds = new Set(), photoIds = new Set(), referenced = new Set();
    const fileCache = new Map();
    async function readBytes(path) {
      if (!safePath(path) || !paths.has(path)) throw Error(`浏览包文件缺失或路径无效：${String(path).slice(0,150)}`);
      if (!fileCache.has(path)) fileCache.set(path, await paths.get(path).readBytes());
      return fileCache.get(path);
    }
    const photosInManifest = new Map();
    if (!Array.isArray(manifest.photos)) throw Error('浏览包缺少照片清单');
    for (const photo of manifest.photos) {
      if (photosInManifest.has(photo.id)) throw Error('浏览包照片清单含有重复编号');
      photosInManifest.set(photo.id, photo);
    }
    const photoCount = data.devices.reduce((n, d) => n + (Array.isArray(d.items) ? d.items.reduce((s, i) => s + (Array.isArray(i.photos) ? i.photos.length : 0), 0) : 0), 0);
    let readCount = 0;
    for (const device of data.devices) {
      integer(device.id, '设备编号', 1); integer(device.createdAt, '设备日期');
      if (deviceIds.has(device.id) || typeof device.name !== 'string' || !device.name.trim() || typeof device.typeName !== 'string' || !device.typeName.trim() || !Array.isArray(device.items)) throw Error('浏览包设备数据无效或编号重复');
      deviceIds.add(device.id);
      doc.blocks.push({ id: `${docId}-d${device.id}`, sourceIndex: doc.blocks.length + 1, role: 'device', name: device.name, text: device.name,
        typeName: device.typeName, images: [], issues: [], reviewed: true, sourceDevice: structuredClone({ ...device, items: undefined }) });
      for (const item of [...device.items].sort((a,b) => a.displayOrder - b.displayOrder)) {
        integer(item.id, '取证项编号', 1); integer(item.displayOrder, '取证项排序'); integer(item.updatedAt, '取证项日期');
        if (itemIds.has(item.id) || typeof item.name !== 'string' || !item.name.trim() || !Array.isArray(item.photos)) throw Error('浏览包取证项数据无效或编号重复');
        itemIds.add(item.id);
        for (const field of ['isKeyScreenshot','excludedFromProgress','isTemporary','isCompliant','isNotApplicable']) if (typeof item[field] !== 'boolean') throw Error(`取证项 ${item.name} 的${field}字段无效`);
        if (item.wordOrder !== null) integer(item.wordOrder, 'Word 排序');
        if (typeof item.note !== 'string' || (item.verificationMethod !== undefined && typeof item.verificationMethod !== 'string')) throw Error('取证项备注或核查方式无效');
        const block = { id: `${docId}-i${item.id}`, sourceIndex: doc.blocks.length + 1, role: 'item', text: `${item.name}${item.note ? `：${item.note}` : ''}`,
          name: item.name, originalName: item.name, note: item.note, conclusion: item.isNotApplicable ? 'notApplicable' : item.isCompliant ? 'compliant' : 'noncompliant',
          isKeyScreenshot: item.isKeyScreenshot, images: [], issues: [], reviewed: true, targetDevice: null, sourceItem: structuredClone({ ...item, photos: undefined }) };
        for (const photo of [...item.photos].sort((a,b) => a.sortOrder - b.sortOrder)) {
          integer(photo.id, '照片编号', 1); integer(photo.createdAt, '照片日期'); integer(photo.sortOrder, '照片排序'); integer(photo.fileSize, '照片大小', 1);
          if (photoIds.has(photo.id) || !safePath(photo.originalPath) || !photo.originalPath.startsWith('originals/') || referenced.has(photo.originalPath)) throw Error('照片编号或原图路径重复、无效');
          photoIds.add(photo.id); referenced.add(photo.originalPath);
          const original = await readBytes(photo.originalPath), hash = await C.sha256(original);
          if (typeof photo.sha256 !== 'string' || hash !== photo.sha256.toLowerCase() || original.length !== photo.fileSize) throw Error(`原图完整性校验失败：${photo.originalPath}`);
          const record = photosInManifest.get(photo.id);
          if (!record || record.originalPath !== photo.originalPath || record.fileSize !== photo.fileSize || String(record.sha256).toLowerCase() !== hash) throw Error('浏览包照片数据与清单不一致');
          const browserPath = photo.browserPath || photo.originalPath;
          const browserBytes = browserPath !== photo.originalPath ? await readBytes(browserPath) : null;
          if (browserBytes && !browserPath.startsWith('previews/')) throw Error('浏览副本路径无效');
          if (photo.thumbnailPath && (!safePath(photo.thumbnailPath) || !photo.thumbnailPath.startsWith('thumbnails/'))) throw Error('缩略图路径无效');
          const thumbnail = photo.thumbnailPath && paths.has(photo.thumbnailPath) ? await readBytes(photo.thumbnailPath) : null;
          const extension = photo.originalPath.split('.').pop().toLowerCase().replace(/[^a-z0-9]/g,'').slice(0,10) || 'bin';
          const id = `${docId}-photo${photo.id}`;
          assets.set(id, { id, bytes: original, sha256: hash, extension, mimeType: photo.mimeType || 'application/octet-stream', fileName: photo.originalPath.split('/').pop(),
            sourcePhoto: structuredClone(photo), browserBytes, thumbnail, thumbnailAvailable: photo.thumbnailAvailable !== false });
          block.images.push(id);
          progress(++readCount / Math.max(1,photoCount), '正在校验浏览包原图');
          if (readCount % 20 === 0) await new Promise(resolve => setTimeout(resolve,0));
        }
        doc.blocks.push(block);
      }
    }
    if ([...paths.keys()].filter(path => path.startsWith('originals/')).some(path => !referenced.has(path)) || photosInManifest.size !== photoIds.size) throw Error('浏览包原图清单不完整，未载入任何数据');
    const summary = { deviceCount: deviceIds.size, itemCount: itemIds.size, photoCount: photoIds.size };
    for (const [key,value] of Object.entries(summary)) if (data.summary?.[key] !== value || manifest.summary?.[key] !== value) throw Error('浏览包统计数量与实际数据不一致');
    if (!doc.blocks.length) throw Error('浏览包没有可编辑的设备或取证项');
    return { doc, assets };
  }
  async function parseDirectory(files, docId, progress = () => {}) {
    if (!files.length) throw Error('没有选择浏览包目录');
    if (files.length > MAX_PKG_FILES) throw Error('浏览包文件数量超过支持范围');
    const paths = new Map();
    let total = 0, folder = '';
    for (const file of files) {
      const relative = file.webkitRelativePath;
      if (!safePath(relative)) throw Error('请选择完整的浏览包解压目录');
      const [root, ...segments] = relative.split('/');
      folder ||= root;
      if (root !== folder || !segments.length) throw Error('请一次选择一个浏览包目录');
      const name = segments.join('/');
      if (isIgnoredSegment(segments)) continue;
      if (paths.has(name)) throw Error('浏览包目录含有重复文件');
      paths.set(name, { size: file.size, readText: () => file.text(), readBytes: async () => new Uint8Array(await file.arrayBuffer()) });
      total += file.size;
      if (total > MAX_PKG_EXPANDED) throw Error('单个浏览包目录超过 600 MiB，请分批整理资料');
    }
    return parseEntries(folder, total, paths, docId, progress);
  }
  async function parseZip(file, docId, progress = () => {}) {
    if (!/\.zip$/i.test(file.name)) throw Error(`${file.name}：请选择 .zip 格式的 PC 浏览包`);
    if (file.size > MAX_PKG_BYTES) throw Error(`${file.name}：单个浏览包 ZIP 不能超过 400 MiB`);
    const bytes = new Uint8Array(await file.arrayBuffer());
    const inspected = inspectPackageZip(bytes, file.name);
    const zip = await JSZip.loadAsync(bytes, { checkCRC32: true });
    const rawEntries = [];
    for (const entry of Object.values(zip.files)) {
      if (entry.dir) continue;
      const clean = entry.name.replace(/\/+$/, '');
      if (!safePath(clean)) continue;
      const segments = clean.split('/');
      if (isIgnoredSegment(segments)) continue;
      rawEntries.push({ path: clean, segments, entry });
    }
    if (!rawEntries.length) throw Error(`${file.name}：浏览包 ZIP 中没有文件`);
    const hasRootCore = ['index.html', 'data.js', 'manifest.json'].every(name => rawEntries.some(item => item.path === name));
    const topFolders = new Set(rawEntries.map(item => item.segments[0]));
    let prefix = '';
    let folder = file.name.replace(/\.zip$/i, '') || 'PC浏览包';
    if (!hasRootCore && topFolders.size === 1) {
      const candidate = [...topFolders][0];
      if (['index.html', 'data.js', 'manifest.json'].every(name => rawEntries.some(item => item.path === `${candidate}/${name}`))) {
        prefix = `${candidate}/`;
        folder = candidate;
      }
    }
    const paths = new Map();
    let total = 0;
    for (const item of rawEntries) {
      const rel = prefix && item.path.startsWith(prefix) ? item.path.slice(prefix.length) : item.path;
      if (!rel || paths.has(rel)) throw Error(`${file.name}：浏览包内存在重复路径`);
      const size = inspected.sizes.get(item.path) ?? 0;
      total += size;
      paths.set(rel, {
        size,
        readText: () => item.entry.async('string'),
        readBytes: () => item.entry.async('uint8array')
      });
    }
    return parseEntries(folder, total || file.size, paths, docId, progress);
  }
  global.AsterPackageImporter = { parseDirectory, parseZip, MAX_PKG_BYTES, MAX_PKG_EXPANDED, MAX_PKG_FILES, MAX_PKG_JSON };
})(globalThis);
