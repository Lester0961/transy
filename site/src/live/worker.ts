/// <reference lib="webworker" />
// Downloads, checks and caches the model files, then runs TinyASR: live text while audio arrives, and a second,
// more careful pass over the whole recording at the end. Audio never leaves this worker.
import { CACHE, filesFor, type Language, type ModelFile } from './files';

export interface Word {
  text: string;
  join?: boolean;
}
export type Request =
  | { type: 'load'; language: Language; wasm: string }
  | { type: 'start' }
  | { type: 'audio'; samples: Float32Array }
  | { type: 'stop' };
type Reason = 'connection' | 'damaged' | 'engine';
export type Reply =
  | { type: 'progress'; done: number; total: number }
  | { type: 'preparing' }
  | { type: 'ready' }
  | { type: 'text'; committed: Word[]; pending: Word[]; seconds: number }
  | { type: 'final'; words: Word[] }
  | { type: 'error'; reason: Reason; detail: string };

interface Event {
  type: string;
  words?: Word[];
  open?: Word[];
  tail?: Word[];
}

class Failure extends Error {
  constructor(
    readonly reason: Reason,
    detail: string,
  ) {
    super(detail);
  }
}

const reply = (message: Reply) => postMessage(message);
const RATE = 16_000;
let x: any;
let language: Language = 'en';
let model = 0;
let session = 0;
let audio: Float32Array[] = [];
let heard = 0;
let committed: Word[] = [];
let pending: Word[] = [];

const memory = () => new Uint8Array(x.memory.buffer);
const put = (bytes: Uint8Array): [number, number] => {
  const at = x.tinyasr_alloc(bytes.length);
  memory().set(bytes, at);
  return [at, bytes.length];
};
const free = ([at, n]: [number, number]) => x.tinyasr_dealloc(at, n);

function text(at: number) {
  if (!at) return '';
  const m = memory();
  let end = at;
  while (m[end]) end++;
  return new TextDecoder().decode(m.slice(at, end));
}

/** Calls [make] with an error buffer and throws what TinyASR wrote there if it returned nothing. */
function checked(make: (error: number, size: number) => number): number {
  const error = x.tinyasr_alloc(512);
  memory()[error] = 0;
  const made = make(error, 512);
  const detail = text(error);
  x.tinyasr_dealloc(error, 512);
  if (!made) throw new Failure('engine', detail || 'TinyASR could not start');
  return made;
}

function withAudio<T>(samples: Float32Array, use: (at: number) => T): T {
  const at = x.tinyasr_alloc(samples.length * 4);
  new Float32Array(x.memory.buffer, at, samples.length).set(samples);
  try {
    return use(at);
  } finally {
    x.tinyasr_dealloc(at, samples.length * 4);
  }
}

const hex = (buffer: ArrayBuffer) => [...new Uint8Array(buffer)].map((b) => b.toString(16).padStart(2, '0')).join('');

/** The file from the cache, or downloaded, checked against its SHA-256 and then cached. */
async function fetchFile(file: ModelFile, loaded: (bytes: number) => void): Promise<ArrayBuffer> {
  // Private windows may refuse storage; the demo then works without keeping the files.
  const cache = await caches.open(CACHE).catch(() => null);
  const kept = await cache?.match(file.url);
  if (kept) {
    const bytes = await kept.arrayBuffer();
    loaded(bytes.byteLength);
    return bytes;
  }
  const bytes = new Uint8Array(file.size);
  let at = 0;
  try {
    const response = await fetch(file.url, { credentials: 'omit', referrerPolicy: 'no-referrer' });
    if (!response.ok || !response.body) throw new Error(`${file.name}: ${response.status}`);
    const reader = response.body.getReader();
    for (;;) {
      const { done, value } = await reader.read();
      if (done) break;
      if (at + value.length > file.size) throw new Failure('damaged', `${file.name} is longer than expected`);
      bytes.set(value, at);
      at += value.length;
      loaded(value.length);
    }
  } catch (error) {
    if (error instanceof Failure) throw error;
    throw new Failure('connection', String(error));
  }
  if (at !== file.size || hex(await crypto.subtle.digest('SHA-256', bytes)) !== file.sha256)
    throw new Failure('damaged', `${file.name} failed its check`);
  await cache?.put(file.url, new Response(bytes)).catch(() => {});
  return bytes.buffer;
}

const unzip = async (bytes: ArrayBuffer) =>
  new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new DecompressionStream('gzip'))).arrayBuffer());

async function load(next: Language, wasm: string) {
  const files = filesFor(next);
  const total = files.reduce((sum, f) => sum + f.size, 0);
  let done = 0;
  let reported = 0;
  const loaded = (bytes: number) => {
    done += bytes;
    if (done - reported > total / 200 || done === total) {
      reported = done;
      reply({ type: 'progress', done, total });
    }
  };
  const packed: ArrayBuffer[] = [];
  for (const file of files) packed.push(await fetchFile(file, loaded));
  reply({ type: 'preparing' });

  if (!x) {
    const response = await fetch(wasm).catch((e) => Promise.reject(new Failure('connection', String(e))));
    if (!response.ok) throw new Failure('connection', `recognizer: ${response.status}`);
    const { instance } = await WebAssembly.instantiate(await response.arrayBuffer(), {
      env: { now: () => performance.now() / 1000 },
    });
    x = instance.exports;
  }
  if (model) x.tinyasr_free(model);
  model = 0;
  const [vad, paragraphs, recognizer] = await Promise.all(packed.map(unzip));
  const a = put(recognizer);
  const v = put(vad);
  model = checked((error, size) => x.tinyasr_load(a[0], a[1], v[0], v[1], error, size));
  free(a);
  free(v);
  const p = put(paragraphs);
  checked((error, size) => x.tinyasr_set_para(model, p[0], p[1], error, size));
  free(p);
  language = next;
  reply({ type: 'ready' });
}

function withLanguage(make: (code: number, error: number, size: number) => number): number {
  const code = put(new TextEncoder().encode(language + '\0'));
  try {
    return checked((error, size) => make(code[0], error, size));
  } finally {
    free(code);
  }
}

function start() {
  if (session) x.tinyasr_session_free(session);
  audio = [];
  committed = [];
  pending = [];
  heard = 0;
  // Beam 1, greedy: the fastest, for one browser thread.
  session = withLanguage((code, error, size) => x.tinyasr_session_new(model, code, x.tinyasr_clock(), 1, 0, error, size));
}

function push(samples: Float32Array) {
  if (!session) return;
  audio.push(samples);
  heard += samples.length;
  const events: Event[] = JSON.parse(text(withAudio(samples, (at) => x.tinyasr_session_push(session, at, samples.length))) || '[]');
  for (const event of events) {
    if (event.type === 'commit') committed.push(...event.words!);
    else if (event.type === 'replace') committed = event.words!;
    if (event.type === 'partial') pending = [...(event.open ?? []), ...(event.tail ?? [])];
    else if (event.type !== 'eou') pending = [];
  }
  reply({ type: 'text', committed, pending, seconds: heard / RATE });
}

/** The careful pass: the whole recording through TinyASR's file mode, as the app does after Stop. */
function stop() {
  if (!session) return;
  x.tinyasr_session_free(session);
  session = 0;
  const file = withLanguage((code, error, size) => x.tinyasr_file_new(model, code, 0, error, size));
  const words: Word[] = [];
  const drain = () => {
    for (let at = x.tinyasr_file_next(file); at; at = x.tinyasr_file_next(file)) {
      const piece: Word[] = JSON.parse(text(at));
      if (!piece.length) break;
      words.push(...piece);
    }
  };
  for (const samples of audio) {
    withAudio(samples, (at) => x.tinyasr_file_push(file, at, samples.length));
    drain();
  }
  x.tinyasr_file_finish(file);
  drain();
  x.tinyasr_file_free(file);
  audio = [];
  reply({ type: 'final', words });
}

// One message at a time, in order: a Stop never overtakes the audio before it.
let queue = Promise.resolve();
onmessage = ({ data }: MessageEvent<Request>) => {
  queue = queue.then(async () => {
    try {
      if (data.type === 'load') await load(data.language, data.wasm);
      else if (data.type === 'start') start();
      else if (data.type === 'audio') push(data.samples);
      else stop();
    } catch (error) {
      reply({ type: 'error', reason: error instanceof Failure ? error.reason : 'engine', detail: String(error) });
    }
  });
};
