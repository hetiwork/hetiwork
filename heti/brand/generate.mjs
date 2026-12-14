import fs from 'fs';
import path from 'path';
import { Resvg } from '@resvg/resvg-js';
import { PNG } from 'pngjs';

const OUT = path.resolve('/home/workspace/heti/brand');
const EXP = path.join(OUT, 'exports');
fs.mkdirSync(EXP, { recursive: true });

const BRAND = '#07C160';
const BRAND_DARK = '#06AD56';
const WHITE = '#FFFFFF';
const INK = '#1A1A1A';
const INK_SOFT = '#2C2C2C';
const LIGHT_BG = '#FFFFFF';
const DARK_BG = '#141A17'; // deep green-tinted dark
const DARK_BG2 = '#111111';

const fontFiles = [
  '/usr/share/fonts/google-noto-cjk/NotoSansCJK-Bold.ttc',
  '/usr/share/fonts/google-noto-cjk/NotoSansCJK-Medium.ttc',
  '/usr/share/fonts/google-noto-cjk/NotoSansCJK-Regular.ttc',
];

function nucleusMark(cx, cy, size, color, accentColor) {
  // Abstract "nucleus": central solid core + two orbital rings + three orbiting electrons
  // size is the radius of the mark area
  const r = size;
  const core = r * 0.28;
  const orbitRx = r * 0.92;
  const orbitRy = r * 0.38;
  const stroke = Math.max(2, r * 0.055);
  const dotR = r * 0.11;
  const dots = [
    { angle: -30, ring: 0 },
    { angle: 150, ring: 0 },
    { angle: 90, ring: 1 },
  ];
  // compute dot positions on rotated ellipses
  function dotPos(angleDeg, rotationDeg) {
    const a = (angleDeg * Math.PI) / 180;
    const rot = (rotationDeg * Math.PI) / 180;
    const x0 = orbitRx * Math.cos(a);
    const y0 = orbitRy * Math.sin(a);
    return {
      x: cx + x0 * Math.cos(rot) - y0 * Math.sin(rot),
      y: cy + x0 * Math.sin(rot) + y0 * Math.cos(rot),
    };
  }
  const p1 = dotPos(-35, -25);
  const p2 = dotPos(145, -25);
  const p3 = dotPos(30, 65);
  const p4 = dotPos(210, 65);
  const p5 = dotPos(90, -90); // vertical-ish

  return `
  <g>
    <!-- orbital rings -->
    <ellipse cx="${cx}" cy="${cy}" rx="${orbitRx}" ry="${orbitRy}" fill="none" stroke="${color}" stroke-width="${stroke}" transform="rotate(-25 ${cx} ${cy})" opacity="0.9"/>
    <ellipse cx="${cx}" cy="${cy}" rx="${orbitRx}" ry="${orbitRy}" fill="none" stroke="${color}" stroke-width="${stroke}" transform="rotate(65 ${cx} ${cy})" opacity="0.9"/>
    <ellipse cx="${cx}" cy="${cy}" rx="${orbitRx * 0.62}" ry="${orbitRy * 0.62}" fill="none" stroke="${color}" stroke-width="${stroke * 0.85}" transform="rotate(-90 ${cx} ${cy})" opacity="0.55"/>
    <!-- core nucleus -->
    <circle cx="${cx}" cy="${cy}" r="${core}" fill="${color}"/>
    <circle cx="${cx}" cy="${cy}" r="${core * 0.45}" fill="${accentColor}" opacity="0.35"/>
    <!-- electrons / nodes -->
    <circle cx="${p1.x.toFixed(2)}" cy="${p1.y.toFixed(2)}" r="${dotR}" fill="${color}"/>
    <circle cx="${p2.x.toFixed(2)}" cy="${p2.y.toFixed(2)}" r="${dotR * 0.75}" fill="${color}" opacity="0.75"/>
    <circle cx="${p3.x.toFixed(2)}" cy="${p3.y.toFixed(2)}" r="${dotR}" fill="${color}"/>
    <circle cx="${p4.x.toFixed(2)}" cy="${p4.y.toFixed(2)}" r="${dotR * 0.75}" fill="${color}" opacity="0.75"/>
    <circle cx="${p5.x.toFixed(2)}" cy="${p5.y.toFixed(2)}" r="${dotR * 0.85}" fill="${color}" opacity="0.85"/>
  </g>`;
}

function makeLogoSVG({ theme = 'light', size = 1024, withText = true, markOnly = false }) {
  const s = size;
  const pad = s * 0.12;
  const radius = s * 0.22;
  const bg = theme === 'light' ? LIGHT_BG : DARK_BG;
  const textMain = theme === 'light' ? INK : '#F2F5F3';
  const textSub = theme === 'light' ? '#4A4A4A' : '#B7C2BC';
  const markColor = BRAND;
  const markAccent = theme === 'light' ? '#FFFFFF' : '#D6FFE9';
  const border = theme === 'light' ? '' : `<rect x="1" y="1" width="${s-2}" height="${s-2}" rx="${radius-1}" fill="none" stroke="#2A332E" stroke-width="2"/>`;

  let markCx, markCy, markR;
  let textBlock = '';

  if (markOnly) {
    markCx = s / 2;
    markCy = s / 2;
    markR = s * 0.30;
  } else {
    markCx = s / 2;
    markCy = s * 0.40;
    markR = s * 0.185;
    const cnY = s * 0.69;
    const enY = s * 0.80;
    const cnSize = s * 0.115;
    const enSize = s * 0.058;
    textBlock = `
  <g font-family="'Noto Sans CJK SC', 'Noto Sans SC', 'Source Han Sans SC', 'PingFang SC', 'Microsoft YaHei', sans-serif" text-anchor="middle">
    <text x="${s/2}" y="${cnY}" font-size="${cnSize}" font-weight="700" fill="${textMain}" letter-spacing="${s*0.01}">核体</text>
    <text x="${s/2}" y="${enY}" font-size="${enSize}" font-weight="500" fill="${textSub}" letter-spacing="${s*0.018}" font-family="'Noto Sans CJK SC', 'Noto Sans', 'Helvetica Neue', Arial, sans-serif">HeTi</text>
  </g>`;
  }

  // subtle inner glow/background decoration
  const deco = theme === 'light'
    ? `<circle cx="${markCx}" cy="${markCy}" r="${markR * 1.55}" fill="${BRAND}" opacity="0.04"/>`
    : `<circle cx="${markCx}" cy="${markCy}" r="${markR * 1.55}" fill="${BRAND}" opacity="0.08"/>`;

  return `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="${s}" height="${s}" viewBox="0 0 ${s} ${s}" role="img" aria-label="核体 HeTi logo">
  <defs>
    <clipPath id="r">
      <rect x="0" y="0" width="${s}" height="${s}" rx="${radius}" ry="${radius}"/>
    </clipPath>
  </defs>
  <g clip-path="url(#r)">
    <rect x="0" y="0" width="${s}" height="${s}" fill="${bg}"/>
    ${deco}
    ${nucleusMark(markCx, markCy, markR, markColor, markAccent)}
    ${textBlock}
  </g>
  ${border}
</svg>`;
}

function renderPNG(svgString, outPath, width) {
  const resvg = new Resvg(svgString, {
    fitTo: { mode: 'width', value: width },
    font: {
      fontDirs: ['/usr/share/fonts/google-noto-cjk', '/usr/share/fonts/truetype', '/usr/share/fonts'],
      loadSystemFonts: true,
      defaultFontFamily: 'Noto Sans CJK SC',
    },
  });
  const pngData = resvg.render();
  const pngBuffer = pngData.asPng();
  fs.writeFileSync(outPath, pngBuffer);
  return { width: pngData.width, height: pngData.height, bytes: pngBuffer.length };
}

function readPNG(filePath) {
  const buf = fs.readFileSync(filePath);
  return PNG.sync.read(buf);
}

function verifyPNG(filePath, expectedW, expectedH, opts = {}) {
  const buf = fs.readFileSync(filePath);
  // PNG signature
  const sig = [137,80,78,71,13,10,26,10];
  for (let i=0;i<8;i++) if (buf[i] !== sig[i]) throw new Error(`${filePath}: bad PNG signature`);
  const png = PNG.sync.read(buf);
  const errors = [];
  if (png.width !== expectedW) errors.push(`width ${png.width} != ${expectedW}`);
  if (png.height !== expectedH) errors.push(`height ${png.height} != ${expectedH}`);
  if (buf.length < 500) errors.push(`file too small (${buf.length} bytes)`);

  // sample pixels for non-blank and brand color presence
  let nonWhite = 0;
  let brandish = 0;
  let dark = 0;
  let light = 0;
  let total = 0;
  const step = Math.max(1, Math.floor(png.width / 100));
  for (let y = 0; y < png.height; y += step) {
    for (let x = 0; x < png.width; x += step) {
      const idx = (y * png.width + x) * 4;
      const r = png.data[idx], g = png.data[idx+1], b = png.data[idx+2], a = png.data[idx+3];
      total++;
      const lum = 0.299*r + 0.587*g + 0.114*b;
      if (a > 10 && (r < 250 || g < 250 || b < 250)) nonWhite++;
      if (lum < 80) dark++;
      if (lum > 200) light++;
      // brand green #07C160 ~ rgb(7,193,96) - allow tolerance
      if (g > r + 40 && g > b + 20 && g > 80 && a > 200) brandish++;
    }
  }
  const nonWhiteRatio = nonWhite / total;
  if (nonWhiteRatio < 0.05) errors.push(`image looks blank (nonWhiteRatio=${nonWhiteRatio.toFixed(3)})`);
  if (brandish < 10) errors.push(`brand green not detected (brandish=${brandish})`);
  // theme checks
  if (opts.expectDarkBg) {
    if (dark < total * 0.15) errors.push(`expected dark background, dark ratio ${(dark/total).toFixed(2)}`);
  } else if (opts.expectLightBg) {
    if (light < total * 0.15) errors.push(`expected light background, light ratio ${(light/total).toFixed(2)}`);
  }
  return {
    file: path.basename(filePath),
    width: png.width,
    height: png.height,
    bytes: buf.length,
    nonWhiteRatio: +nonWhiteRatio.toFixed(4),
    brandish,
    darkRatio: +(dark/total).toFixed(4),
    lightRatio: +(light/total).toFixed(4),
    ok: errors.length === 0,
    errors,
  };
}

// ---- Generate SVGs ----
const logoLight = makeLogoSVG({ theme: 'light', size: 1024, markOnly: false });
const logoDark = makeLogoSVG({ theme: 'dark', size: 1024, markOnly: false });
const logoMark = makeLogoSVG({ theme: 'light', size: 1024, markOnly: true });
const logoMarkDark = makeLogoSVG({ theme: 'dark', size: 1024, markOnly: true });

fs.writeFileSync(path.join(OUT, 'logo.svg'), logoLight);
fs.writeFileSync(path.join(OUT, 'logo-dark.svg'), logoDark);
fs.writeFileSync(path.join(OUT, 'logo-mark.svg'), logoMark);
fs.writeFileSync(path.join(OUT, 'logo-mark-dark.svg'), logoMarkDark);
console.log('SVGs written.');

// ---- Render PNG exports ----
const sizes = [1024, 512, 256, 128, 64, 32];
const results = [];

for (const sz of sizes) {
  const r1 = renderPNG(logoLight, path.join(EXP, `logo-light-${sz}.png`), sz);
  results.push({ name: `logo-light-${sz}.png`, ...r1 });
  const r2 = renderPNG(logoDark, path.join(EXP, `logo-dark-${sz}.png`), sz);
  results.push({ name: `logo-dark-${sz}.png`, ...r2 });
}

// Special exports
const specials = [
  { name: 'apple-touch-icon-180.png', svg: logoLight, size: 180 },
  { name: 'admin-favicon.png', svg: logoLight, size: 256 },
  { name: 'miniapp-avatar-512.png', svg: logoLight, size: 512 },
  { name: 'splash-1024x1024.png', svg: logoLight, size: 1024 },
];
for (const sp of specials) {
  const r = renderPNG(sp.svg, path.join(EXP, sp.name), sp.size);
  results.push({ name: sp.name, ...r });
}

console.log('PNGs rendered:', results.length);
for (const r of results) console.log(`  ${r.name} ${r.width}x${r.height} ${r.bytes}B`);

// ---- Favicon ICO (16,32,48) ----
function makeICO(pngBuffers) {
  // pngBuffers: [{size, buf}]
  const count = pngBuffers.length;
  const headerSize = 6;
  const dirSize = 16 * count;
  let offset = headerSize + dirSize;
  const parts = [];
  const header = Buffer.alloc(headerSize);
  header.writeUInt16LE(0, 0); // reserved
  header.writeUInt16LE(1, 2); // type icon
  header.writeUInt16LE(count, 4);
  parts.push(header);
  const dirEntries = [];
  for (const { size, buf } of pngBuffers) {
    const entry = Buffer.alloc(16);
    entry.writeUInt8(size === 256 ? 0 : size, 0); // width
    entry.writeUInt8(size === 256 ? 0 : size, 1); // height
    entry.writeUInt8(0, 2); // color count
    entry.writeUInt8(0, 3); // reserved
    entry.writeUInt16LE(1, 4); // planes
    entry.writeUInt16LE(32, 6); // bit count
    entry.writeUInt32LE(buf.length, 8); // size
    entry.writeUInt32LE(offset, 12); // offset
    dirEntries.push(entry);
    offset += buf.length;
  }
  parts.push(...dirEntries);
  for (const { buf } of pngBuffers) parts.push(buf);
  return Buffer.concat(parts);
}

const icoSizes = [16, 32, 48];
const icoPngs = icoSizes.map(sz => {
  // render exact size for ico
  const pngBuf = (function() {
    const resvg = new Resvg(logoLight, {
      fitTo: { mode: 'width', value: sz },
      font: {
        fontDirs: ['/usr/share/fonts/google-noto-cjk', '/usr/share/fonts/truetype', '/usr/share/fonts'],
        loadSystemFonts: true,
        defaultFontFamily: 'Noto Sans CJK SC',
      },
    });
    return resvg.render().asPng();
  })();
  return { size: sz, buf: pngBuf };
});
const ico = makeICO(icoPngs);
fs.writeFileSync(path.join(EXP, 'favicon.ico'), ico);
console.log(`favicon.ico ${ico.length}B (${icoSizes.join(',')})`);

// also copy favicon and logo to admin-ui/public if exists
const adminPub = '/home/workspace/heti/admin-ui/public';
if (fs.existsSync(adminPub)) {
  fs.copyFileSync(path.join(EXP, 'favicon.ico'), path.join(adminPub, 'favicon.ico'));
  fs.copyFileSync(path.join(OUT, 'logo.svg'), path.join(adminPub, 'logo.svg'));
  console.log('Copied favicon.ico and logo.svg to admin-ui/public');
} else {
  console.log('admin-ui/public not found, skipping copy');
}

console.log('DONE');
