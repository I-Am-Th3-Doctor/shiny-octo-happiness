// Renders preview frames of the app's shaders with headless Chromium (WebGL).
//   python3 -m http.server 8765      # from the repo root, in another terminal
//   node tools/preview/render.js out/previews
const fs = require('fs');
const { chromium } = require('playwright');
const out = process.argv[2] || 'out/previews';
fs.mkdirSync(out, { recursive: true });
const shots = [
  ['folded_normal', 'w=1080&h=2400&t=40'],
  ['folded_t75', 'w=1080&h=2400&t=75'],
  ['unfolded_landscape', 'w=2208&h=1840&t=40'],
  ['unfolded_portrait', 'w=1840&h=2208&t=40'],
  ['calm', 'w=1080&h=2400&t=40&motion=calm'],
  ['vivid', 'w=1080&h=2400&t=40&motion=vivid'],
  ['glow_off', 'w=1080&h=2400&t=40&glow=0'],
  ['burst', 'w=1080&h=2400&t=40&burst=1'],
  ['eyes_opening', 'w=1080&h=2400&t=40&open=0.45'],
  ['eyes_open_glint', 'w=1080&h=2400&t=40&open=1&glint=0.45'],
  ['parallax_left', 'w=1080&h=2400&t=40&par=-1'],
  ['parallax_right', 'w=1080&h=2400&t=40&par=1'],
];
(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage({ deviceScaleFactor: 1 });
  for (const [name, q] of shots) {
    await page.goto(`http://localhost:8765/tools/preview/index.html?${q}`);
    await page.waitForFunction(() => document.title !== 'Ashen preview', null, { timeout: 60000 });
    const title = await page.title();
    if (title !== 'ready') throw new Error(`${name}: ${title}`);
    const data = await page.evaluate(() => document.getElementById('c').toDataURL('image/png'));
    fs.writeFileSync(`${out}/${name}.png`, Buffer.from(data.split(',')[1], 'base64'));
    console.log('wrote', name);
  }
  await browser.close();
})().catch(e => { console.error(e); process.exit(1); });
