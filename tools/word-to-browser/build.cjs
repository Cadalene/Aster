/* Rebuild the self-contained offline page after changing the tool or Aster's viewer. */
const fs = require('node:fs');
const path = require('node:path');
const root = __dirname;
const read = name => fs.readFileSync(path.join(root, name), 'utf8');
const viewer = fs.readFileSync(path.join(root, '../../app/src/main/assets/project_viewer.html'));
const licenses = read('vendor/JSZIP-LICENSE.md').split('GPL version 3')[0] + '\nPako license\n' + read('vendor/PAKO-LICENSE');
let html = read('shell.html').replace('</head>', `<!-- Third-party notices\n${licenses.replace(/--/g, '—')}\n-->\n</head>`);
for (const [marker, value] of [
  ['/* STYLE */', read('style.css')], ['VIEWER_BASE64', viewer.toString('base64')],
  ['/* VENDOR */', read('vendor/jszip.min.js')], ['/* CORE */', read('core.js')],
  ['/* PACKAGE_IMPORTER */', read('package-importer.js')], ['/* EXPORTER */', read('exporter.js')], ['/* APP */', read('app.js')],
]) html = html.replace(marker, () => /VENDOR|CORE|EXPORTER|APP/.test(marker) ? value.replace(/<\/script/gi, '<\\/script') : value);
const target = path.join(root, 'Aster-Word取证转换器.html');
fs.writeFileSync(target, html);
fs.writeFileSync(path.join(root, '../../app/src/main/assets/project_tools.html'), html);
console.log(`Built ${target} (${(Buffer.byteLength(html) / 1024).toFixed(1)} KiB)`);
