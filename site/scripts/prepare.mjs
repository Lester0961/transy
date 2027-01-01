// Writes src/data/site.json: the published release and the downloadable languages, read at build time.
import { readFile, writeFile } from 'node:fs/promises';

const REPO = 'Lester0961/transy';
const headers = { Accept: 'application/vnd.github+json', 'User-Agent': 'transy-site' };
if (process.env.GITHUB_TOKEN) headers.Authorization = `Bearer ${process.env.GITHUB_TOKEN}`;

async function get(url, as = 'json') {
  const response = await fetch(url, { headers });
  if (!response.ok) throw new Error(`${url} answered ${response.status}`);
  return response[as]();
}

/** The newest published release, previews included. */
async function release() {
  const releases = await get(`https://api.github.com/repos/${REPO}/releases?per_page=10`);
  const found = releases.find((r) => !r.draft);
  const apk = found.assets.find((a) => a.name.endsWith('.apk'));
  const checksum = found.assets.find((a) => a.name.endsWith('.apk.sha256'));
  const sha256 = (await get(checksum.browser_download_url, 'text')).trim().split(/\s+/)[0];
  return {
    tag: found.tag_name,
    version: found.tag_name.replace(/^v/, ''),
    url: apk.browser_download_url,
    size: `${(apk.size / 1e6).toFixed(1)} MB`,
    sha256,
    page: found.html_url,
  };
}

// TinyASR's own codes that are not standard language tags, as the app maps them.
const TAGS = {
  'no-Bokmål': 'nb',
  'no-Nynorsk': 'nn',
  'ku-Kurmanji': 'kmr',
  'ku-Sorani': 'ckb',
  sr_latn: 'sr-Latn',
};

async function languages() {
  const catalog = JSON.parse(await readFile(new URL('../../app/src/main/assets/catalog.json', import.meta.url)));
  const names = new Intl.DisplayNames(['en'], { type: 'language' });
  const shared = catalog.common.reduce((sum, f) => sum + f.size, 0);
  return catalog.packs.map((pack) => {
    const all = pack.languages.map((code) => names.of(TAGS[code] ?? code));
    // The app counts the speech detector and paragraph files with every pack.
    const megabytes = Math.round((pack.file.size + shared) / 1e6);
    // Only these two were measured.
    return { name: all[0], also: all.slice(1), megabytes, tested: ['en-ru-uk', 'ko'].includes(pack.id) };
  });
}

const data = { release: await release(), languages: await languages() };
data.languages.sort((a, b) => a.name.localeCompare(b.name));
await writeFile(new URL('../src/data/site.json', import.meta.url), JSON.stringify(data, null, 1) + '\n');
console.log(`Release ${data.release.tag}, ${data.languages.length} language downloads`);
