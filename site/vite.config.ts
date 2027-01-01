import { readFileSync } from 'node:fs';
import { defineConfig, type Plugin } from 'vite';

const read = (path: string) => JSON.parse(readFileSync(new URL(path, import.meta.url), 'utf-8'));
const escape = (text: string) => text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;');

interface Sample {
  durationMs: number;
  peaks: number[];
  words: { text: string; start: number; end: number; join: boolean }[];
}

/** A flat waveform drawn at build time, so it shows without JavaScript. Pairs of peaks make 80 bars, as in the app. */
function wave(name: string, sample: Sample): string {
  const bars = Array.from({ length: 80 }, (_, i) => Math.max(sample.peaks[2 * i], sample.peaks[2 * i + 1]) / 255);
  const rects = bars.map((level, i) => {
    const height = Math.max(level * 100, 2);
    return `<rect x="${i * 10 + 2}" y="${(100 - height) / 2}" width="6" height="${height.toFixed(1)}" rx="3"/>`;
  });
  return `<svg class="wave" viewBox="0 0 800 100" preserveAspectRatio="none" role="img" aria-label="Loudness of the ${name} recording">${rects.join('')}</svg>`;
}

const words = (sample: Sample) =>
  sample.words
    .map((w) => `<li${w.join ? ' class="join"' : ''}><button type="button" data-start="${w.start}" data-end="${w.end}">${escape(w.text)}</button></li>`)
    .join('');

function page(): Plugin {
  return {
    name: 'transy-page',
    transformIndexHtml: {
      order: 'pre',
      handler(html) {
        const site = read('./src/data/site.json');
        const samples = read('./src/data/samples.json');
        const languages = site.languages
          .map((l: { name: string; also: string[]; megabytes: number; tested: boolean }) => {
            const also = l.also.length ? `<small>also ${escape(l.also.join(', '))}</small>` : '';
            const tested = l.tested ? '<small class="tested">tested</small>' : '';
            return `<li><span>${escape(l.name)} ${tested}${also}</span><b>${l.megabytes} MB</b></li>`;
          })
          .join('');
        return html
          .replaceAll('%APK_URL%', site.release.url)
          .replaceAll('%SIZE%', site.release.size)
          .replaceAll('%VERSION%', site.release.version)
          .replaceAll('%SHA256%', site.release.sha256)
          .replaceAll('%RELEASE_URL%', site.release.page)
          .replaceAll('<!--WAVE:en-->', wave('English', samples.en))
          .replaceAll('<!--WAVE:ko-->', wave('Korean', samples.ko))
          .replaceAll('<!--WORDS:en-->', words(samples.en))
          .replaceAll('<!--WORDS:ko-->', words(samples.ko))
          .replace('<!--LANGUAGES-->', languages);
      },
    },
  };
}

export default defineConfig({
  base: '/transy/',
  plugins: [page()],
  build: { target: 'es2022', assetsInlineLimit: 0 },
});
