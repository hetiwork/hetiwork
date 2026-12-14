import fs from 'fs';
import path from 'path';
import { PNG } from 'pngjs';

const OUT = path.resolve('/home/workspace/heti/brand');
const EXP = path.join(OUT, 'exports');

function readPNG(filePath) {
  const buf = fs.readFileSync(filePath);
  // PNG signature
  const sig = [137,80,78,71,13,10,26,10];
  for (let i=0;i<8;i++) {
    if (buf[i] !== sig[i]) throw new Error(`${filePath}: bad PNG signature at byte ${i}`);
  }
  const png = PNG.sync.read(buf);
  return { buf, png };
}

function analyze(filePath, expectedW, expectedH, opts = {}) {
  const { buf, png } = readPNG(filePath);
  const errors = [];
  if (png.width !== expectedW) errors.push(`width ${png.width} != ${expectedW}`);
  if (png.height !== expectedH) errors.push(`height ${png.height} != ${expectedH}`);
  if (buf.length < 200) errors.push(`file too small (${buf.length} bytes)`);

  let nonWhite = 0;
  let brandish = 0;
  let dark = 0;
  let light = 0;
  let transparent = 0;
  let total = 0;
  const step = Math.max(1, Math.floor(Math.min(png.width, png.height) / 120));
  let minX=png.width, minY=png.height, maxX=0, maxY=0;
  for (let y = 0; y < png.height; y += step) {
    for (let x = 0; x < png.width; x += step) {
      const idx = (y * png.width + x) * 4;
      const r = png.data[idx], g = png.data[idx+1], b = png.data[idx+2], a = png.data[idx+3];
      total++;
      const lum = 0.299*r + 0.587*g + 0.114*b;
      if (a < 10) { transparent++; continue; }
      if (r < 245 || g < 245 || b < 245) {
        nonWhite++;
        if (x < minX) minX = x;
        if (y < minY) minY = y;
        if (x > maxX) maxX = x;
        if (y > maxY) maxY = y;
      }
      if (lum < 80) dark++;
      if (lum > 200) light++;
      // brand green #07C160 ~ rgb(7,193,96) - allow tolerance
      if (g > r + 35 && g > b + 15 && g > 80 && a > 200) brandish++;
    }
  }
  const nonWhiteRatio = nonWhite / total;
  const brandRatio = brandish / total;
  const darkRatio = dark / total;
  const lightRatio = light / total;

  if (nonWhiteRatio < 0.03) errors.push(`looks blank (nonWhiteRatio=${nonWhiteRatio.toFixed(4)})`);
  if (brandish < 5) errors.push(`brand green not detected (brandish=${brandish})`);
  if (opts.expectDarkBg) {
    if (darkRatio < 0.15) errors.push(`expected dark bg, darkRatio=${darkRatio.toFixed(3)}`);
  } else if (opts.expectLightBg) {
    if (lightRatio < 0.15) errors.push(`expected light bg, lightRatio=${lightRatio.toFixed(3)}`);
  }
  // check content is roughly centered (bounding box of non-white pixels should not be stuck to one edge)
  if (nonWhite > 0) {
    const cx = (minX + maxX) / 2 / png.width;
    const cy = (minY + maxY) / 2 / png.height;
    if (cx < 0.25 || cx > 0.75 || cy < 0.25 || cy > 0.75) {
      errors.push(`content not centered (center=${cx.toFixed(2)},${cy.toFixed(2)})`);
    }
  }

  return {
    file: path.relative(OUT, filePath),
    size: `${png.width}x${png.height}`,
    bytes: buf.length,
    nonWhiteRatio: +nonWhiteRatio.toFixed(4),
    brandish,
    brandRatio: +brandRatio.toFixed(4),
    darkRatio: +darkRatio.toFixed(4),
    lightRatio: +lightRatio.toFixed(4),
    ok: errors.length === 0,
    errors,
  };
}

function verifyIco(filePath) {
  const buf = fs.readFileSync(filePath);
  const errors = [];
  if (buf.length < 22) errors.push('too small');
  const reserved = buf.readUInt16LE(0);
  const type = buf.readUInt16LE(2);
  const count = buf.readUInt16LE(4);
  if (reserved !== 0) errors.push(`reserved=${reserved}`);
  if (type !== 1) errors.push(`type=${type}`);
  if (count < 1) errors.push(`count=${count}`);
  const entries = [];
  for (let i = 0; i < count; i++) {
    const base = 6 + i * 16;
    const w = buf.readUInt8(base) || 256;
    const h = buf.readUInt8(base+1) || 256;
    const bytes = buf.readUInt32LE(base+8);
    const offset = buf.readUInt32LE(base+12);
    entries.push({ w, h, bytes, offset });
    if (offset + bytes > buf.length) errors.push(`entry ${i} out of bounds`);
    // check embedded PNG signature
    if (buf[offset] !== 137 || buf[offset+1] !== 80) errors.push(`entry ${i} not PNG`);
  }
  return {
    file: path.relative(OUT, filePath),
    bytes: buf.length,
    count,
    entries: entries.map(e => `${e.w}x${e.h}:${e.bytes}B`).join(','),
    ok: errors.length === 0,
    errors,
  };
}

const checks = [];

// Required SVGs
const svgs = ['logo.svg', 'logo-dark.svg', 'logo-mark.svg', 'logo-mark-dark.svg'];
for (const name of svgs) {
  const p = path.join(OUT, name);
  const exists = fs.existsSync(p);
  let info = { file: name, exists, ok: exists, errors: [] };
  if (exists) {
    const s = fs.readFileSync(p, 'utf8');
    info.bytes = Buffer.byteLength(s);
    info.hasNoto = s.includes('Noto Sans CJK SC');
    info.hasBrand = s.includes('#07C160');
    info.hasChinese = s.includes('核体') || name.includes('mark'); // mark has no text
    if (!s.includes('<svg')) info.errors.push('missing <svg');
    if (!s.includes('#07C160')) info.errors.push('missing brand color');
    if (!name.includes('mark') && !s.includes('核体')) info.errors.push('missing Chinese text 核体');
    if (!name.includes('mark') && !s.includes('HeTi')) info.errors.push('missing HeTi text');
    if (!name.includes('mark') && !s.includes('Noto Sans CJK SC')) info.errors.push('missing Noto Sans CJK SC font reference');
    info.ok = info.errors.length === 0;
  } else {
    info.errors.push('missing file');
  }
  checks.push(info);
}

// PNG size matrix
const sizes = [1024, 512, 256, 128, 64, 32];
for (const sz of sizes) {
  checks.push(analyze(path.join(EXP, `logo-light-${sz}.png`), sz, sz, { expectLightBg: true }));
  checks.push(analyze(path.join(EXP, `logo-dark-${sz}.png`), sz, sz, { expectDarkBg: true }));
}

// Special PNGs
checks.push(analyze(path.join(EXP, 'apple-touch-icon-180.png'), 180, 180, { expectLightBg: true }));
checks.push(analyze(path.join(EXP, 'admin-favicon.png'), 256, 256, { expectLightBg: true }));
checks.push(analyze(path.join(EXP, 'miniapp-avatar-512.png'), 512, 512, { expectLightBg: true }));
checks.push(analyze(path.join(EXP, 'splash-1024x1024.png'), 1024, 1024, { expectLightBg: true }));

// favicon.ico
checks.push(verifyIco(path.join(EXP, 'favicon.ico')));

// Other required files
for (const name of ['logo-canvas.html', 'BRAND.md', 'generate.mjs', 'verify.mjs']) {
  const p = path.join(OUT, name);
  const exists = fs.existsSync(p);
  const bytes = exists ? fs.statSync(p).size : 0;
  const errors = [];
  if (!exists) errors.push('missing');
  if (exists && bytes < 100) errors.push('too small');
  if (name === 'logo-canvas.html') {
    const s = exists ? fs.readFileSync(p, 'utf8') : '';
    if (!s.includes('核体')) errors.push('missing Chinese 核体');
    if (!s.includes('#07C160')) errors.push('missing brand color');
    if (!s.includes('canvas')) errors.push('missing canvas');
    if (!s.includes('toDataURL') && !s.includes('download')) errors.push('missing export logic');
  }
  if (name === 'BRAND.md') {
    const s = exists ? fs.readFileSync(p, 'utf8') : '';
    for (const kw of ['#07C160', '核体', 'HeTi', 'favicon', 'Noto Sans CJK', '禁用', '最小尺寸', '留白']) {
      if (!s.includes(kw)) errors.push(`missing keyword: ${kw}`);
    }
  }
  checks.push({ file: name, bytes, ok: errors.length === 0, errors });
}

// Summary
const failures = checks.filter(c => !c.ok);
console.log('=== VERIFY REPORT ===');
console.log(`Total checks: ${checks.length}`);
console.log(`Passed: ${checks.length - failures.length}`);
console.log(`Failed: ${failures.length}`);
console.log('');
for (const c of checks) {
  const status = c.ok ? 'PASS' : 'FAIL';
  const extra = c.size ? ` ${c.size}` : '';
  const bytes = c.bytes ? ` ${c.bytes}B` : '';
  const brand = (c.brandish !== undefined) ? ` brandish=${c.brandish}` : '';
  const ratio = (c.nonWhiteRatio !== undefined) ? ` nonWhite=${c.nonWhiteRatio}` : '';
  console.log(`[${status}] ${c.file}${extra}${bytes}${brand}${ratio}`);
  for (const e of c.errors) console.log(`       - ${e}`);
}
if (failures.length > 0) {
  console.log('\nFAILURES:');
  for (const f of failures) console.log(` - ${f.file}: ${f.errors.join('; ')}`);
  process.exit(1);
} else {
  console.log('\nALL CHECKS PASSED');
}
