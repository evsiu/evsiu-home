// Draws the system apps' tile pictures (art.js) into app/src/main/res/drawable-nodpi/t_<name>_b.webp (the ground) and
// t_<name>_f.webp (the mark that lifts on focus), large enough for the big mark above the bar on a 4K screen (1400 wide). Run by hand after changing art.js: node scripts/tile-art/render.js
const { chromium } = require('playwright'); const fs = require('fs'); const path = require('path');
const art = require('./art.js');
const out = path.join(__dirname, '../../app/src/main/res/drawable-nodpi');
(async () => {
  const b = await chromium.launch(); const p = await b.newPage();
  await p.setContent('<canvas width="1600" height="960"></canvas>');
  for (const t of art) for (const w of ['b', 'f']) {
    const url = await p.evaluate(async ([src, q]) => {
      const i = new Image(); i.src = src; await i.decode();
      const c = document.querySelector('canvas'), g = c.getContext('2d'); g.clearRect(0, 0, 1600, 960); g.drawImage(i, 0, 0, 1600, 960);
      return c.toDataURL('image/webp', q);
    }, ['data:image/svg+xml;base64,' + Buffer.from(art.wrap(t, w)).toString('base64'), 0.95]);
    fs.writeFileSync(path.join(out, `t_${t.k}_${w}.webp`), Buffer.from(url.split(',')[1], 'base64'));
  }
  await b.close();
})();
