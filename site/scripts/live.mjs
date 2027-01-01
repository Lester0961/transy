// Run in CI after `npm run build`: speaks two recordings into the live demo through Chromium's fake microphone,
// checks the words, and checks that nothing but downloads crossed the network.
import { spawn } from 'node:child_process';
import { mkdir } from 'node:fs/promises';
import { resolve } from 'node:path';
import { chromium } from 'playwright';

// SITE_URL tests the published page instead of a local build.
const BASE = process.env.SITE_URL ?? 'http://localhost:4173/transy/';
const CASES = [
  { language: 'en', seconds: 7, words: ['research', 'genetic', 'variation'] },
  { language: 'ko', seconds: 16, words: ['충격', '때문', '문화'] },
];
const server = process.env.SITE_URL ? null : spawn('npx', ['vite', 'preview', '--port', '4173', '--strictPort'], { stdio: 'inherit' });
for (let i = 0; i < 60; i++) {
  if (await fetch(BASE).then((r) => r.ok, () => false)) break;
  await new Promise((r) => setTimeout(r, 500));
}
await mkdir('shots', { recursive: true });
const problems = [];

for (const { language, seconds, words } of CASES) {
  const browser = await chromium.launch({
    args: [
      '--use-fake-ui-for-media-stream',
      '--use-fake-device-for-media-stream',
      `--use-file-for-fake-audio-capture=${resolve(`test-audio/${language}.wav`)}`,
    ],
  });
  const context = await browser.newContext({ viewport: { width: 1100, height: 900 }, permissions: ['microphone'] });
  const requests = [];
  context.on('request', (r) => requests.push({ method: r.method(), url: r.url(), body: r.postDataBuffer()?.length ?? 0 }));
  const page = await context.newPage();
  page.on('pageerror', (e) => problems.push(String(e)));
  page.on('console', (m) => ['error', 'warning'].includes(m.type()) && console.log('page:', m.text()));

  const demo = page.locator('#demo');
  const status = demo.locator('.status');
  await page.goto(BASE);
  await demo.scrollIntoViewIfNeeded();
  await demo.locator(`input[value=${language}]`).check();
  await demo.locator('.start').click();
  const clicked = Date.now();
  await demo.locator('.stop').waitFor({ timeout: 180_000 });
  console.log(`${language}: ready to listen after ${((Date.now() - clicked) / 1000).toFixed(1)} s`);
  await page.waitForTimeout(seconds * 1000);
  console.log(`${language} live: ${await demo.locator('.said').textContent()} | ${await status.textContent()}`);
  await page.screenshot({ path: `shots/live-${language}-listening.png` });
  const stopped = Date.now();
  await demo.locator('.stop').click();
  await status.filter({ hasText: /Done|No speech/ }).waitFor({ timeout: 180_000 });
  const final = await demo.locator('.said').textContent();
  console.log(`${language} final after ${((Date.now() - stopped) / 1000).toFixed(1)} s: ${final}`);
  await page.screenshot({ path: `shots/live-${language}-done.png` });
  const missing = words.filter((w) => !final.includes(w));
  if (missing.length) problems.push(`${language}: the final text lacks ${missing.join(', ')}`);

  // The second visit starts from the kept files.
  const downloads = requests.filter((r) => r.url.includes('huggingface.co')).length;
  await page.reload();
  await demo.locator(`input[value=${language}]`).check();
  await demo.locator('.start', { hasText: 'Start recording' }).click();
  await demo.locator('.stop').waitFor({ timeout: 120_000 });
  await demo.locator('.stop').click();
  await status.filter({ hasText: /Done|No speech/ }).waitFor({ timeout: 120_000 });
  if (requests.filter((r) => r.url.includes('huggingface.co')).length !== downloads) problems.push(`${language}: downloaded again`);
  await demo.locator('.remove').click();
  await demo.locator('.start', { hasText: 'Download and start' }).waitFor();

  for (const r of requests) {
    const host = new URL(r.url).hostname;
    const allowed = r.url.startsWith('blob:') || host === new URL(BASE).hostname || /(^|\.)(huggingface\.co|hf\.co)$/.test(host);
    if (r.method !== 'GET' || r.body || !allowed) problems.push(`unexpected request: ${r.method} ${r.url} (${r.body} bytes)`);
  }
  console.log(`${language}: ${requests.length} requests, all downloads`);
  await browser.close();
}

// Each failure gets its own message: a refused or missing microphone, a damaged and an interrupted download.
const refuses = (name) => (page) =>
  page.addInitScript((name) => {
    navigator.mediaDevices.getUserMedia = () => Promise.reject(new DOMException('test', name));
  }, name);
const FAILURES = [
  ['refused microphone', refuses('NotAllowedError'), /microphone is blocked/],
  ['no microphone', refuses('NotFoundError'), /No microphone/],
  ['damaged download', (page) => page.route(/huggingface\.co/, (r) => r.fulfill({ body: 'not a model', headers: { 'access-control-allow-origin': '*' } })), /didn't pass its check/],
  ['lost connection', (page) => page.route(/huggingface\.co/, (r) => r.abort()), /download was interrupted/],
];
const browser = await chromium.launch();
for (const [name, arrange, message] of FAILURES) {
  const context = await browser.newContext();
  const page = await context.newPage();
  page.on('pageerror', (e) => problems.push(String(e)));
  await arrange(page);
  await page.goto(BASE);
  await page.locator('#demo .start').click();
  await page.locator('#demo .status', { hasText: message }).waitFor({ timeout: 180_000 });
  await page.locator('#demo .start:enabled').waitFor();
  console.log(`${name}: ${await page.locator('#demo .status').textContent()}`);
  await context.close();
}
await browser.close();

server?.kill();
if (problems.length) {
  console.log(problems.join('\n'));
  process.exit(1);
}
