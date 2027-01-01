// Run in CI after `npm run build`: screenshots of every state, and a film of the opening and main moment.
import { spawn } from 'node:child_process';
import { mkdir } from 'node:fs/promises';
import { chromium } from 'playwright';

const URL_BASE = 'http://localhost:4173/transy/';
const OUT = 'shots';
const server = spawn('npx', ['vite', 'preview', '--port', '4173', '--strictPort'], { stdio: 'inherit' });
for (let i = 0; i < 60; i++) {
  if (await fetch(URL_BASE).then((r) => r.ok, () => false)) break;
  await new Promise((r) => setTimeout(r, 500));
}
await mkdir(`${OUT}/film`, { recursive: true });

// Software WebGL is slow but renders the real glass.
const browser = await chromium.launch({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'] });
const problems = [];

async function open(options, query = '?full') {
  const context = await browser.newContext(options);
  const page = await context.newPage();
  page.on('pageerror', (e) => problems.push(String(e)));
  page.on('console', (m) => m.type() === 'error' && problems.push(m.text()));
  await page.goto(URL_BASE + query, { waitUntil: 'load' });
  await page.evaluate(() => document.fonts?.ready).catch(() => {});
  await page.waitForTimeout(2500);
  const wider = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  const broken = await page.evaluate(() => [...document.images].filter((i) => i.loading !== 'lazy' && !i.naturalWidth).map((i) => i.src));
  problems.push(...broken.map((src) => `missing image ${src}`));
  if (wider > 1) problems.push(`sideways scroll of ${wider}px at ${options.viewport.width}px`);
  return page;
}

const frames = (page) => page.evaluate(() => new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(() => r()))));

/** Scrolls to a share of the held story. */
const story = (page, p) =>
  page.evaluate((p) => {
    const el = document.getElementById('story');
    scrollTo({ top: el.offsetTop + p * (el.offsetHeight - innerHeight), behavior: 'instant' });
  }, p);

/** Moves the sample to a share of its length without playing it. */
const listenAt = (page, share) =>
  page.evaluate((share) => {
    const seek = document.querySelector('.held .seek');
    seek.value = String(Math.round(share * 1000));
    seek.dispatchEvent(new Event('input'));
  }, share);

async function shoot(page, name) {
  await frames(page);
  await page.waitForTimeout(300);
  await page.screenshot({ path: `${OUT}/${name}.png` });
}

const desktop = await open({ viewport: { width: 1440, height: 900 } });
await shoot(desktop, 'd-00-opening');
await listenAt(desktop, 0.62);
await shoot(desktop, 'd-01-opening-playing');
await listenAt(desktop, 0);
for (const p of [0.1, 0.2, 0.31, 0.5, 0.7, 0.8, 0.86, 0.97]) {
  await story(desktop, p);
  await shoot(desktop, `d-story-${String(Math.round(p * 100)).padStart(2, '0')}`);
}
for (const id of ['.compare', '.try', '.inapp', '.leaves', '.accuracy', '.languages', '.next', '.install', 'footer']) {
  await desktop.evaluate((id) => document.querySelector(id).scrollIntoView({ behavior: 'instant' }), id);
  await shoot(desktop, `d-section-${id.replace('.', '')}`);
}

const laptop = await open({ viewport: { width: 1280, height: 680 } });
await shoot(laptop, 'l-00-opening');
await story(laptop, 0.5);
await shoot(laptop, 'l-story-50');

const phone = await open({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true });
await phone.screenshot({ path: `${OUT}/m-full.png`, fullPage: true });
const still = await open({ viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' });
await still.screenshot({ path: `${OUT}/r-reduced-motion.png`, fullPage: true });
const plain = await open({ viewport: { width: 1440, height: 900 }, javaScriptEnabled: false }, '');
await plain.screenshot({ path: `${OUT}/n-no-javascript.png`, fullPage: true });

// The film: the sentence plays in the opening, then the page scrolls through the story.
const film = await open({ viewport: { width: 1280, height: 760 } });
const FPS = 20;
const seconds = await film.evaluate(() => Number(document.querySelector('.held .time').textContent.split(':')[1]) + 0.9);
let n = 0;
const frame = async () => film.screenshot({ path: `${OUT}/film/${String(n++).padStart(4, '0')}.jpg`, quality: 88, type: 'jpeg' });
for (let i = 0; i <= seconds * FPS; i++) {
  await listenAt(film, Math.min(i / FPS / seconds, 1));
  await frames(film);
  await frame();
}
await listenAt(film, 0);
const SCROLL = 11 * FPS;
for (let i = 0; i <= SCROLL; i++) {
  await story(film, i / SCROLL);
  await frames(film);
  await frame();
}

await browser.close();
server.kill();
console.log(`film frames: ${n}`);
if (problems.length) {
  console.log(problems.join('\n'));
  process.exit(1);
}
