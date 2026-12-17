/* Aster Word converter: ordered OOXML parsing and non-destructive editing. */
(function (global) {
  'use strict';
  const NS = {
    w: 'http://schemas.openxmlformats.org/wordprocessingml/2006/main',
    r: 'http://schemas.openxmlformats.org/officeDocument/2006/relationships',
    a: 'http://schemas.openxmlformats.org/drawingml/2006/main',
    v: 'urn:schemas-microsoft-com:vml',
    mc: 'http://schemas.openxmlformats.org/markup-compatibility/2006',
  };
  const MAX_FILE = 200 * 1024 * 1024;
  const MAX_EXPANDED = 512 * 1024 * 1024;
  const normalize = value => String(value || '').trim().normalize('NFC').toLocaleLowerCase('en-US');
  const cleanName = value => String(value || '').trim().replace(/[：:]\s*$/, '').trim();
  const safeSegment = value => cleanName(value).replace(/[<>:"/\\|?*\x00-\x1f]/g, '_').replace(/^[.\s]+|[.\s]+$/g, '').slice(0, 80) || '未命名';
  const appendNote = (a, b) => {
    if (!b.trim()) return a;
    if (!a.trim()) return b;
    const existing = a.replace(/\r\n/g, '\n').trim(), incoming = b.replace(/\r\n/g, '\n').trim();
    if (existing === incoming || existing.startsWith(`${incoming}\n\n`) || existing.endsWith(`\n\n${incoming}`) || existing.includes(`\n\n${incoming}\n\n`)) return a;
    return `${a.trimEnd()}\n\n${b.trimStart()}`;
  };
  function xml(text) {
    if (/<!DOCTYPE|<!ENTITY/i.test(text)) throw Error('文档含有不支持的 XML 声明');
    const result = new DOMParser().parseFromString(text, 'application/xml');
    if (result.getElementsByTagName('parsererror').length) throw Error('Word 文档 XML 损坏，无法读取');
    return result;
  }
  const children = (node, ns, local) => [...node.childNodes].filter(n => n.nodeType === 1 && n.namespaceURI === ns && n.localName === local);
  const descendants = (node, ns, local) => [...node.getElementsByTagNameNS(ns, local)];
  const attr = (node, name) => node?.getAttributeNS(NS.w, name) || '';
  const sha256 = async bytes => [...new Uint8Array(await crypto.subtle.digest('SHA-256', bytes))].map(b => b.toString(16).padStart(2, '0')).join('');

  // Read central-directory sizes before JSZip allocates decompressed content. ZIP64 is outside this tool's limits.
  function inspectZip(bytes) {
    if (bytes.length > MAX_FILE) throw Error('单个 Word 文件不能超过 200 MiB，请拆分后导入');
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    let end = -1;
    for (let i = bytes.length - 22; i >= Math.max(0, bytes.length - 65557); i--) {
      if (view.getUint32(i, true) === 0x06054b50 && i + 22 + view.getUint16(i + 20, true) === bytes.length) { end = i; break; }
    }
    if (end < 0) throw Error('不是有效的 DOCX 文件（旧 .doc 请先另存为 .docx）');
    const count = view.getUint16(end + 10, true);
    const start = view.getUint32(end + 16, true);
    const centralSize = view.getUint32(end + 12, true);
    if (count > 20000 || count === 65535 || start + centralSize > end || view.getUint16(end + 4, true) !== 0 ||
        view.getUint16(end + 6, true) !== 0 || view.getUint16(end + 8, true) !== count) throw Error('文档 ZIP 结构或文件数量超出支持范围');
    let at = start, total = 0;
    const paths = new Set();
    for (let i = 0; i < count; i++) {
      if (at + 46 > end || view.getUint32(at, true) !== 0x02014b50) throw Error('文档 ZIP 目录损坏');
      const flags = view.getUint16(at + 8, true);
      const size = view.getUint32(at + 24, true);
      const length = view.getUint16(at + 28, true);
      const next = at + 46 + length + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
      if (next > start + centralSize || flags & 1 || size === 0xffffffff) throw Error('不支持加密或 ZIP64 文档');
      const name = new TextDecoder().decode(bytes.subarray(at + 46, at + 46 + length));
      const plain = name.replace(/\/$/, '');
      if (!plain || /^\/|^[a-z]:/i.test(name) || /[\\\x00]/.test(name) || plain.split('/').some(p => p === '..' || p === '.' || !p) || paths.has(name)) throw Error('文档 ZIP 包含重复文件或不安全路径');
      paths.add(name);
      total += size;
      if (total > MAX_EXPANDED) throw Error('文档解压后超过 512 MiB，请拆分后导入');
      if (/\.xml$|\.rels$/i.test(name) && size > 32 * 1024 * 1024) throw Error('文档结构文件过大，请拆分后导入');
      at = next;
    }
    if (at !== start + centralSize) throw Error('文档 ZIP 目录长度不符');
    return { count, total };
  }
  function resolveTarget(target) {
    const parts = (target.startsWith('/') ? target.slice(1) : `word/${target}`).split('/');
    const out = [];
    for (const p of parts) {
      if (p === '..') { if (!out.length) throw Error('图片路径无效'); out.pop(); }
      else if (p && p !== '.') out.push(p);
    }
    return out.join('/');
  }
  const typeFor = name => {
    const tests = [['漏洞扫描', /漏扫|漏洞扫描/], ['态势感知', /态势感知/], ['探针', /探针/], ['防火墙', /防火墙|firewall/i], ['交换机', /交换机|switch/i], ['路由器', /路由器|router/i], ['堡垒机', /堡垒机/], ['服务器', /服务器|server/i], ['数据库', /数据库|mysql|oracle/i], ['入侵检测', /入侵检测|IDS/]];
    return tests.find(([, pattern]) => pattern.test(name))?.[0] || '未分类设备';
  };
  function paragraphContent(p) {
    let text = '';
    const refs = [];
    function visit(n) {
      if (n.nodeType !== 1) return;
      if (n.namespaceURI === NS.w && ['del', 'moveFrom'].includes(n.localName)) return;
      if (n.namespaceURI === NS.mc && n.localName === 'AlternateContent') {
        const choice = children(n, NS.mc, 'Choice').find(c => descendants(c, NS.a, 'blip').length) || children(n, NS.mc, 'Fallback')[0] || children(n, NS.mc, 'Choice')[0];
        if (choice) visit(choice);
        return;
      }
      if (n.namespaceURI === NS.w && n.localName === 't') { text += n.textContent; return; }
      if (n.namespaceURI === NS.w && n.localName === 'tab') text += '\t';
      if (n.namespaceURI === NS.w && ['br', 'cr'].includes(n.localName)) text += '\n';
      if (n.namespaceURI === NS.a && n.localName === 'blip') refs.push(n.getAttributeNS(NS.r, 'embed') || n.getAttributeNS(NS.r, 'link'));
      if (n.namespaceURI === NS.v && n.localName === 'imagedata') refs.push(n.getAttributeNS(NS.r, 'id'));
      for (const child of n.childNodes) visit(child);
    }
    visit(p);
    return { text: text.trim(), refs: refs.filter(Boolean) };
  }

  // Aster writes outline levels 0/1/2. Keep the original two-level mapping for preview overrides.
  function asterLayout(doc) {
    const headings = doc.blocks.filter(b => b.text && [0,1,2].includes(b.level));
    const start = headings.findIndex((b,i) => b.level === 0 && headings[i+1]?.level === 1 && headings[i+2]?.level === 2);
    if (start < 0 || headings.slice(start+1).some(b => b.level === 0)) return null;
    const title = headings[start];
    const project = structuredClone(doc);
    project.projectName = title.text;
    const first = project.blocks.findIndex(b => b.id === title.id);
    const skipped = project.blocks.slice(0, first).filter(b => b.sourceIndex > 0);
    if (skipped.length) project.warnings.push(`项目标题前有 ${skipped.length} 段封面或模板内容，三级模式不导入这些段落，请核对。`);
    project.blocks.forEach((block, index) => {
      if (index <= first) { block.role = 'ignore'; return; }
      if (!block.text || ![1,2].includes(block.level)) return;
      block.role = block.level === 1 ? 'device' : 'item';
      block.name = block.originalName = block.text;
      block.note = '';
      block.typeName = block.role === 'device' ? typeFor(block.text) : '';
      block.isKeyScreenshot = block.role === 'item';
    });
    return project;
  }
  async function parseDocx(file, docId, progress = () => {}, layout = 'auto') {
    if (!/\.docx$/i.test(file.name)) throw Error(`${file.name}：请选择 .docx 文件`);
    if (file.size > MAX_FILE) throw Error('单个 Word 文件不能超过 200 MiB，请拆分后导入');
    const bytes = new Uint8Array(await file.arrayBuffer());
    inspectZip(bytes);
    const zip = await JSZip.loadAsync(bytes, { checkCRC32: true });
    if (!zip.file('word/document.xml') || !zip.file('word/_rels/document.xml.rels')) throw Error(`${file.name}：缺少 Word 正文或图片关系文件`);
    const root = xml(await zip.file('word/document.xml').async('string'));
    const relRoot = xml(await zip.file('word/_rels/document.xml.rels').async('string'));
    const rels = new Map([...relRoot.documentElement.children].map(n => [n.getAttribute('Id'), { target: n.getAttribute('Target'), external: n.getAttribute('TargetMode') === 'External' }]));
    const styleLevels = new Map();
    if (zip.file('word/styles.xml')) {
      const styles = xml(await zip.file('word/styles.xml').async('string'));
      for (const style of descendants(styles, NS.w, 'style')) {
        const level = descendants(style, NS.w, 'outlineLvl')[0];
        const name = attr(children(style, NS.w, 'name')[0], 'val');
        const numeric = /(?:heading|标题)\s*([1-9])/i.exec(name);
        if (level || numeric) styleLevels.set(attr(style, 'styleId'), level ? Number(attr(level, 'val')) : Number(numeric[1]) - 1);
      }
    }
    const body = descendants(root, NS.w, 'body')[0];
    if (!body) throw Error(`${file.name}：没有正文`);
    const paragraphs = [];
    function gather(node, inTable = false) {
      for (const n of node.children) {
        if (n.namespaceURI === NS.w && ['del', 'moveFrom', 'sectPr'].includes(n.localName)) continue;
        if (n.namespaceURI === NS.w && n.localName === 'p') paragraphs.push({ p: n, inTable });
        else gather(n, inTable || (n.namespaceURI === NS.w && n.localName === 'tbl'));
      }
    }
    gather(body);
    const doc = { id: docId, name: file.name, size: file.size, blocks: [], warnings: [] };
    const assets = new Map();
    const targetAssets = new Map();
    let imageRefs = 0;
    for (let index = 0; index < paragraphs.length; index++) {
      const { p, inTable } = paragraphs[index];
      const { text, refs } = paragraphContent(p);
      if (!text && !refs.length) continue;
      const props = children(p, NS.w, 'pPr')[0];
      const outline = props && children(props, NS.w, 'outlineLvl')[0];
      const style = props && children(props, NS.w, 'pStyle')[0];
      const level = outline ? Number(attr(outline, 'val')) : styleLevels.get(attr(style, 'val'));
      const first = doc.blocks.length === 0;
      const hasIp = /(?:^|[^\d])(?:\d{1,3}\.){3}\d{1,3}(?:[^\d]|$)/.test(text);
      const colon = /[:：]/.exec(text);
      const shortLabel = colon && colon.index > 0 && colon.index < 90 && !/\n/.test(text.slice(0, colon.index));
      let role = !text ? 'attachment' : level === 0 || (hasIp && text.length < 160 && (first || /设备|防火墙|交换机|服务器|探针|感知|路由|堡垒/.test(text))) ? 'device' :
        level === 1 || shortLabel || (level !== undefined && level < 9) ? 'item' : 'note';
      let reason = '';
      if (first && role !== 'device') reason = '未识别到文件首个设备标题，将暂用文件名作为设备名';
      if (role === 'item' && !level && /(?:探针|设备|防火墙|交换机|服务器|堡垒机)[:：]?\s*$/.test(text)) reason = '此段可能是设备标题，请确认归属';
      if (inTable) reason = '此内容来自表格，请核对标题和图片归属';
      const label = role === 'device' ? cleanName(text) : shortLabel ? cleanName(text.slice(0, colon.index)) : cleanName(text);
      const note = role === 'item' && shortLabel ? text.slice(colon.index + 1).trim() : '';
      const block = { id: `${docId}-p${index}`, sourceIndex: index + 1, level, text, role, name: label, originalName: label, note,
        typeName: role === 'device' ? typeFor(text) : '', conclusion: 'compliant', images: [], issues: [], reason, reviewed: !reason, targetDevice: null };
      for (const ref of refs) {
        imageRefs++;
        const rel = rels.get(ref);
        if (!rel || rel.external) { block.issues.push(`图片 ${ref} ${rel?.external ? '是外部链接，未下载' : '缺少关联文件'}`); continue; }
        const target = resolveTarget(rel.target);
        const entry = zip.file(target);
        if (!entry) { block.issues.push(`缺少内嵌图片：${target}`); continue; }
        let id = targetAssets.get(target);
        if (!id) {
          id = `${docId}-media${targetAssets.size + 1}`;
          const imageBytes = await entry.async('uint8array');
          const extension = target.split('.').pop().toLowerCase().replace(/[^a-z0-9]/g, '') || 'bin';
          const mimeType = ({ jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', gif: 'image/gif', webp: 'image/webp', bmp: 'image/bmp', svg: 'image/svg+xml', tif: 'image/tiff', tiff: 'image/tiff', emf: 'image/emf', wmf: 'image/wmf' })[extension] || 'application/octet-stream';
          if (!imageBytes.length) { block.issues.push(`内嵌图片为空：${target}`); continue; }
          assets.set(id, { id, bytes: imageBytes, sha256: await sha256(imageBytes), extension, mimeType, fileName: target.split('/').pop() });
          targetAssets.set(target, id);
        }
        block.images.push(id);
      }
      if (descendants(p, NS.a, 'srcRect').some(n => ['l', 't', 'r', 'b'].some(a => Number(n.getAttribute(a)) !== 0)) ||
          descendants(p, NS.a, 'xfrm').some(n => Number(n.getAttribute('rot')) !== 0 || ['flipH','flipV'].some(a => ['1','true'].includes(n.getAttribute(a))))) {
        block.reason = '此图片在 Word 中有裁切或旋转；导出保留完整内嵌图，请检查预览'; block.reviewed = false;
      }
      if (block.issues.length) block.reviewed = false;
      doc.blocks.push(block);
      if (index % 30 === 0) { progress(index / paragraphs.length); await new Promise(resolve => setTimeout(resolve, 0)); }
    }
    if (!doc.blocks.length) throw Error(`${file.name}：正文中没有可读取的文字或图片`);
    if (doc.blocks[0].role !== 'device') {
      doc.blocks.unshift({ id: `${docId}-default`, sourceIndex: 0, text: '', role: 'device', name: cleanName(file.name.replace(/\.docx$/i, '')),
        typeName: '未分类设备', images: [], issues: [], reason: '请确认文件名是否可作为设备名', reviewed: false });
    }
    const unused = Object.values(zip.files).filter(e => !e.dir && /^word\/media\//.test(e.name) && !targetAssets.has(e.name));
    if (unused.length) doc.warnings.push(`文档中还有 ${unused.length} 个未在正文引用的媒体文件（可能来自页眉、页脚或其他对象），请检查原 Word。`);
    if (descendants(root, NS.w, 'object').length) doc.warnings.push('文档包含嵌入对象，工具仅提取正文文字与可关联图片，请检查原 Word 中的对象。');
    return { doc: layout === 'regular' ? doc : asterLayout(doc) || doc, assets, imageRefs };
  }

  function buildModel(docs, defaultConclusion = 'compliant') {
    const devices = [], unresolved = [], collisions = [], warnings = [];
    const deviceByBlock = new Map();
    for (const doc of docs) for (const block of doc.blocks) if (block.role === 'device') {
      const device = { key: block.id, name: (block.sourceDevice ? block.name : cleanName(block.name || block.text)) || '未命名设备', typeName: block.typeName.trim() || '未分类设备', docId: doc.id, block, items: [] };
      devices.push(device); deviceByBlock.set(block.id, device);
    }
    for (const doc of docs) {
      let currentDevice = null, currentItem = null;
      warnings.push(...doc.warnings);
      for (const b of doc.blocks) {
        if (b.role === 'ignore') continue;
        if (!b.reviewed && (b.reason || b.issues.length)) unresolved.push({ block: b, doc });
        if (b.issues.length) warnings.push(...b.issues.map(s => `${doc.name} 第 ${b.sourceIndex} 段：${s}`));
        if (b.role === 'device') {
          currentDevice = deviceByBlock.get(b.id); currentItem = null;
          if (b.images.length) unresolved.push({ block: b, doc, error: '设备标题带有图片，请将图片所在段设为取证项，或拆分该段' });
          continue;
        }
        if (b.role === 'item') {
          const destination = b.targetDevice ? deviceByBlock.get(b.targetDevice) : currentDevice;
          if (!destination) {
            unresolved.push({ block: b, doc, error: b.targetDevice ? '目标设备不存在，请重新选择归属' : '此内容前面没有设备标题' });
            currentItem = null;
            continue;
          }
          currentItem = { key: b.id, name: (b.sourceItem ? b.name : cleanName(b.name || b.text)) || '未命名取证项', note: b.note || '',
            conclusion: b.conclusion || defaultConclusion, isKeyScreenshot: !!b.isKeyScreenshot, images: [...b.images], blocks: [b], docId: doc.id, deviceKey: destination.key };
          destination.items.push(currentItem);
        } else if (currentItem) {
          if (b.text && !b.noteSuppressed) currentItem.note = appendNote(currentItem.note, b.text);
          currentItem.images.push(...b.images); currentItem.blocks.push(b);
        } else if (!currentDevice) {
          unresolved.push({ block: b, doc, error: '此内容前面没有设备标题' });
        } else if (b.text || b.images.length) {
          unresolved.push({ block: b, doc, error: '此文字或图片尚未归入取证项，请把对应标题设为取证项' });
        }
      }
    }
    const deviceNames = new Map();
    for (const d of devices) {
      const name = normalize(d.name);
      if (!deviceNames.has(name)) deviceNames.set(name, []);
      deviceNames.get(name).push(d);
      const names = new Map();
      for (const item of d.items) {
        const key = normalize(item.name);
        if (!names.has(key)) names.set(key, []);
        names.get(key).push(item);
      }
      for (const [name, items] of names) if (items.length > 1) collisions.push({ key: `${d.key}|${name}`, device: d, name: items[0].name, items });
    }
    const duplicateDevices = [...deviceNames.values()].filter(group => group.length > 1);
    const mergeableDevices = duplicateDevices.flatMap(group => {
      const byType = new Map();
      for (const device of group) {
        const type = normalize(device.typeName);
        if (!byType.has(type)) byType.set(type, []);
        byType.get(type).push(device);
      }
      return [...byType.values()].filter(devices => devices.length > 1);
    });
    const uniqueUnresolved = [...new Map(unresolved.map(r => [r.block.id, r])).values()];
    return { devices, unresolved: uniqueUnresolved, collisions, duplicateDevices, mergeableDevices, warnings };
  }
  function uniqueNames(model) {
    const groups = new Map();
    for (const device of model.devices) for (const item of device.items) {
      const key = normalize(item.name);
      if (!groups.has(key)) groups.set(key, { key, name: item.name, records: [], devices: new Set(), photos: 0 });
      const group = groups.get(key);
      group.records.push({ device, item }); group.devices.add(device.key); group.photos += item.images.length;
    }
    return [...groups.values()].sort((a, b) => a.name.localeCompare(b.name, 'zh-CN'));
  }
  function validateRules(input) {
    if (input.format !== 'aster-word-item-name-rules' || input.version !== 1 || !Array.isArray(input.rules) || input.rules.length > 5000) throw Error('不是有效的 Aster 名称规则文件');
    const used = new Set();
    return input.rules.map(r => {
      if (typeof r.from !== 'string' || typeof r.to !== 'string' || !cleanName(r.from) || !cleanName(r.to) || r.from.length > 200 || r.to.length > 200 || used.has(normalize(r.from))) throw Error('名称规则存在空值、重复或过长内容');
      used.add(normalize(r.from)); return { from: cleanName(r.from), to: cleanName(r.to) };
    });
  }
  global.AsterWordCore = { NS, MAX_FILE, normalize, cleanName, safeSegment, appendNote, xml, sha256, inspectZip, resolveTarget, parseDocx, asterLayout, buildModel, uniqueNames, validateRules, typeFor };
})(globalThis);
