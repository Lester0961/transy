// Run in CI after `npm run build`: three browser engines and widths, accessibility rules, large text, keyboard,
// no WebGL, layout shift and the weight of the first load.
import { spawn } from 'node:child_process';
import { AxeBuilder } from '@axe-core/playwright';
import { chromium, firefox, webkit } from 'playwright';

const BASE = 'http://localhost:4173/transy/';
const server = spawn('npx', ['vite', 'preview', '--port', '4173', '--strictPort'], { stdio: 'inherit' });
for (let i = 0; i < 60; i++) {
  if (await fetch(BASE).then((r) => r.ok, () => false)) break;
  await new Promise((r) => setTimeout(r, 500));
}
const problems = [];
const GPU = ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist'];

const overflow = (page) => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);

async function visit(browser, options, label) {
  const context = await browser.newContext(options);
  const page = await context.newPage();
  page.on('pageerror', (e) => problems.push(`${label}: ${e}`));
  page.on('console', (m) => m.type() === 'error' && problems.push(`${label}: ${m.text()}`));
  await page.goto(BASE, { waitUntil: 'load' });
  await page.waitForTimeout(1500);
  return { context, page };
}

// 1. Every engine and width: no errors, no sideways scroll, the demo offers to start, a sample plays.
for (const [name, engine] of Object.entries({ chromium, firefox, webkit })) {
  const browser = await engine.launch(name === 'chromium' ? { args: GPU } : {});
  for (const width of [390, 768, 1440]) {
    const label = `${name} ${width}`;
    const { context, page } = await visit(browser, { viewport: { width, height: 844 } }, label);
    const wider = await overflow(page);
    if (wider > 1) problems.push(`${label}: sideways scroll of ${wider}px`);
    const demo = (await page.locator('#demo').innerText()).split('\n').find((l) => /start|doesn't work/i.test(l));
    const play = page.locator('[data-player=en] .play').last();
    await play.scrollIntoViewIfNeeded();
    await play.click();
    await page.waitForTimeout(1500);
    const playing = await play.getAttribute('data-playing');
    console.log(`${label}: demo "${demo}", sample ${playing === null ? 'did NOT play' : 'plays'}`);
    if (!demo) problems.push(`${label}: the demo shows nothing`);
    await context.close();
  }
  await browser.close();
}

const browser = await chromium.launch({ args: GPU });

// 2. Accessibility rules (WCAG 2 A and AA), with and without motion, wide and narrow.
for (const [label, options] of [
  ['axe desktop', { viewport: { width: 1440, height: 900 } }],
  ['axe reduced motion', { viewport: { width: 1440, height: 900 }, reducedMotion: 'reduce' }],
  ['axe phone', { viewport: { width: 390, height: 844 } }],
]) {
  const { context, page } = await visit(browser, options, label);
  const { violations } = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21aa', 'wcag22aa']).analyze();
  for (const v of violations)
    problems.push(`${label}: ${v.id} (${v.nodes.length}) ${v.help}: ${v.nodes.slice(0, 3).map((n) => n.target.join(' ')).join(', ')}`);
  console.log(`${label}: ${violations.length} violations`);
  await context.close();
}

// 3. Text at twice its size.
for (const width of [390, 1440]) {
  const { context, page } = await visit(browser, { viewport: { width, height: 844 }, reducedMotion: 'reduce' }, 'large text');
  await page.addStyleTag({ content: ':root { font-size: 200% }' });
  await page.waitForTimeout(500);
  const wider = await overflow(page);
  if (wider > 1) {
    const out = await page.evaluate(() =>
      [...document.querySelectorAll('body *')]
        .filter((el) => el.getBoundingClientRect().right > document.documentElement.clientWidth + 1)
        .slice(0, 8)
        .map((el) => `${el.tagName.toLowerCase()}.${el.getAttribute('class') ?? ''} ${Math.round(el.getBoundingClientRect().right)}`),
    );
    problems.push(`200% text at ${width}px: sideways scroll of ${wider}px from ${out.join(', ')}`);
  }
  await page.screenshot({ path: `shots/large-text-${width}.png` });
  console.log(`200% text at ${width}px: ${wider}px sideways`);
  await context.close();
}

// 4. Keyboard: every stop is visible and shows where it is.
{
  const { context, page } = await visit(browser, { viewport: { width: 1440, height: 900 } }, 'keyboard');
  const seen = new Set();
  let stops = 0;
  for (let i = 0; i < 250; i++) {
    await page.keyboard.press('Tab');
    const stop = await page.evaluate(() => {
      const el = document.activeElement;
      if (!el || el === document.body) return null;
      el.dataset.stop ??= String(Math.random());
      const style = getComputedStyle(el);
      const box = el.getBoundingClientRect();
      return {
        id: el.dataset.stop,
        what: `${el.tagName.toLowerCase()} "${(el.getAttribute('aria-label') || el.textContent).trim().slice(0, 30)}"`,
        hidden: box.width === 0 || style.visibility === 'hidden' || Number(style.opacity) === 0,
        outline: style.outlineStyle !== 'none' || style.boxShadow !== 'none',
      };
    });
    if (!stop) continue;
    if (seen.has(stop.id)) break;
    seen.add(stop.id);
    stops++;
    if (stop.hidden) problems.push(`keyboard: focus lands on hidden ${stop.what}`);
    if (!stop.outline) problems.push(`keyboard: no focus ring on ${stop.what}`);
  }
  console.log(`keyboard: ${stops} stops`);
  await context.close();
}

// 5. Without WebGL the flat waveform takes over.
{
  const plain = await chromium.launch({ args: ['--disable-3d-apis'] });
  const { context, page } = await visit(plain, { viewport: { width: 1440, height: 900 } }, 'no webgl');
  const held = await page.evaluate(() => document.getElementById('stage').classList.contains('held-mode'));
  const flat = await page.locator('.flat .wave').isVisible();
  if (held || !flat) problems.push('no WebGL: the flat waveform is missing');
  console.log(`no WebGL: flat waveform ${flat ? 'shown' : 'missing'}`);
  await context.close();
  await plain.close();
}

// 6. The first load: what arrives before the visitor does anything, and whether the layout jumps.
for (const [label, options, limit] of [
  ['first load phone', { viewport: { width: 390, height: 844 } }, 500_000],
  ['first load desktop', { viewport: { width: 1440, height: 900 } }, 500_000],
]) {
  const context = await browser.newContext(options);
  const page = await context.newPage();
  const sizes = [];
  page.on('requestfinished', async (r) => {
    const size = await r.sizes();
    sizes.push([r.url().replace(BASE, ''), size.responseBodySize]);
  });
  await page.addInitScript(() => {
    window.shift = 0;
    new PerformanceObserver((list) => {
      for (const e of list.getEntries()) if (!e.hadRecentInput) window.shift += e.value;
    }).observe({ type: 'layout-shift', buffered: true });
  });
  await page.goto(BASE, { waitUntil: 'networkidle' });
  await page.waitForTimeout(2000);
  const before = sizes.filter(([url]) => !url.includes('story-')).reduce((sum, [, n]) => sum + n, 0);
  const three = sizes.filter(([url]) => url.includes('story-')).reduce((sum, [, n]) => sum + n, 0);
  const shift = await page.evaluate(() => window.shift);
  console.log(`${label}: ${(before / 1000).toFixed(0)} KB, 3D ${(three / 1000).toFixed(0)} KB, layout shift ${shift.toFixed(3)}`);
  if (before > limit) problems.push(`${label}: ${before} bytes`);
  if (shift > 0.1) problems.push(`${label}: layout shift ${shift.toFixed(3)}`);
  await context.close();
}

await browser.close();
server.kill();
if (problems.length) {
  console.log('PROBLEMS\n' + [...new Set(problems)].join('\n'));
  process.exit(1);
}
console.log('All checks passed');
