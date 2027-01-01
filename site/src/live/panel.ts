import { CACHE, filesFor, megabytes, type Language } from './files';
import { listen } from './mic';
import type { Reply, Request, Word } from './worker';

const LIMIT = 30;
const NAMES: Record<Language, string> = { en: 'English', ko: 'Korean' };
const MESSAGES: Record<string, string> = {
  connection: 'The download was interrupted. Check your connection and try again.',
  damaged: "The downloaded file didn't pass its check, so it wasn't used. Try again.",
  engine: "This browser couldn't run the recognizer. You can still download the preview app.",
  denied: 'The microphone is blocked. Allow it for this site in your browser settings, then try again.',
  missing: 'No microphone was found.',
  mic: "The microphone couldn't be started. Close other apps that use it and try again.",
};

/** A tiny module that uses SIMD: refused where the recognizer could not run. */
const SIMD = new Uint8Array([0, 97, 115, 109, 1, 0, 0, 0, 1, 5, 1, 96, 0, 1, 123, 3, 2, 1, 0, 10, 10, 1, 8, 0, 65, 0, 253, 15, 253, 98, 11]);

const supported = () =>
  typeof WebAssembly === 'object' &&
  WebAssembly.validate(SIMD) &&
  typeof Worker === 'function' &&
  typeof DecompressionStream === 'function' &&
  typeof AudioWorkletNode === 'function' &&
  !!navigator.mediaDevices?.getUserMedia &&
  !!crypto.subtle;

export function livePanel(root: HTMLElement) {
  if (!supported()) {
    root.innerHTML = "<p>The live demo doesn't work in this browser. The samples above and the app don't need it.</p>";
    return;
  }
  root.innerHTML = `
    <fieldset class="choose"><legend>Language you will speak</legend>
      <label><input type="radio" name="language" value="en" checked /> English</label>
      <label><input type="radio" name="language" value="ko" /> 한국어</label>
    </fieldset>
    <div class="controls">
      <button type="button" class="button start"></button>
      <button type="button" class="button stop" hidden>Stop</button>
      <button type="button" class="quiet copy" hidden>Copy text</button>
      <button type="button" class="quiet remove" hidden>Remove download</button>
    </div>
    <progress max="100" value="0" hidden aria-label="Download"></progress>
    <p class="status" role="status"></p>
    <p class="said" hidden><span class="committed"></span><span class="pending"></span></p>
    <p class="fine">Your audio stays in this browser. The language file comes from Hugging Face, which can see your IP address.</p>`;

  const $ = <T extends HTMLElement>(selector: string) => root.querySelector<T>(selector)!;
  const startButton = $<HTMLButtonElement>('.start');
  const stopButton = $<HTMLButtonElement>('.stop');
  const copyButton = $<HTMLButtonElement>('.copy');
  const removeButton = $<HTMLButtonElement>('.remove');
  const choose = $<HTMLFieldSetElement>('.choose');
  const progress = $<HTMLProgressElement>('progress');
  const status = $('.status');
  const said = $('.said');
  const radios = [...root.querySelectorAll<HTMLInputElement>('input[name=language]')];
  const language = () => radios.find((r) => r.checked)!.value as Language;

  let worker: Worker | null = null;
  let loaded: Language | null = null;
  let release: (() => void) | null = null;
  let context: AudioContext | null = null;
  let sent = 0;
  let recorded = false;

  async function isKept() {
    const cache = await caches.open(CACHE).catch(() => null);
    const found = await Promise.all(filesFor(language()).map((f) => cache?.match(f.url)));
    return found.every(Boolean);
  }

  /** The buttons between recordings. */
  async function rest() {
    const kept = await isKept();
    startButton.textContent = recorded ? 'Record again' : kept ? 'Start recording' : `Download and start (${megabytes(language())} MB)`;
    startButton.hidden = false;
    startButton.disabled = false;
    stopButton.hidden = true;
    choose.disabled = false;
    removeButton.hidden = !(await caches.has(CACHE).catch(() => false));
    progress.hidden = true;
  }

  const join = (words: Word[], space: boolean) => words.map((w, i) => (w.join || (!space && i === 0) ? '' : ' ') + w.text).join('');

  function show(committed: Word[], pending: Word[]) {
    const done = join(committed, false);
    $('.committed').textContent = done;
    $('.pending').textContent = join(pending, done !== '');
    said.lang = language();
    said.hidden = !(committed.length || pending.length);
  }

  function fail(reason: string) {
    release?.();
    release = null;
    if (context && context.state !== 'closed') void context.close();
    context = null;
    // The worker may be in a bad state after an error, so the next try starts a fresh one.
    worker?.terminate();
    worker = null;
    loaded = null;
    status.textContent = MESSAGES[reason] ?? MESSAGES.engine;
    void rest();
  }

  const send = (message: Request, transfer: Transferable[] = []) => worker!.postMessage(message, transfer);

  function finish() {
    if (!release) return;
    release();
    release = null;
    context = null;
    stopButton.hidden = true;
    status.textContent = 'Writing the final text…';
    send({ type: 'stop' });
  }

  async function record() {
    send({ type: 'start' });
    sent = 0;
    status.textContent = 'Allow the microphone.';
    try {
      release = await listen(context!, (samples) => {
        if (!release || !samples.length) return;
        sent += samples.length / 16_000;
        send({ type: 'audio', samples }, [samples.buffer]);
        if (sent >= LIMIT) finish();
      });
    } catch (error) {
      console.warn(error);
      const name = (error as DOMException).name;
      fail(name === 'NotAllowedError' || name === 'SecurityError' ? 'denied' : name === 'NotFoundError' ? 'missing' : 'mic');
      return;
    }
    startButton.hidden = true;
    stopButton.hidden = false;
    stopButton.focus();
    status.textContent = `Listening. Speak ${NAMES[language()]}; it stops after ${LIMIT} seconds.`;
  }

  function receive({ data }: MessageEvent<Reply>) {
    if (data.type === 'progress') {
      progress.hidden = false;
      progress.value = (data.done / data.total) * 100;
      status.textContent = `Downloading: ${(data.done / 1e6).toFixed(1)} of ${(data.total / 1e6).toFixed(1)} MB`;
    } else if (data.type === 'preparing') {
      progress.hidden = true;
      status.textContent = 'Preparing the recognizer…';
    } else if (data.type === 'ready') {
      loaded = language();
      void record();
    } else if (data.type === 'text') {
      show(data.committed, data.pending);
      if (release) {
        status.textContent =
          sent - data.seconds > 3
            ? 'This device is slower than your speech. The text will catch up.'
            : `Listening. ${Math.max(0, Math.ceil(LIMIT - sent))} seconds left.`;
      }
    } else if (data.type === 'final') {
      show(data.words, []);
      recorded = true;
      copyButton.hidden = !data.words.length;
      status.textContent = data.words.length
        ? 'Done. This is the more careful second pass.'
        : 'No speech was heard. Try again, closer to the microphone.';
      void rest();
    } else {
      console.warn(data.detail);
      fail(data.reason);
    }
  }

  startButton.addEventListener('click', () => {
    startButton.disabled = true;
    choose.disabled = true;
    removeButton.hidden = true;
    copyButton.hidden = true;
    said.hidden = true;
    // Made during the click, or some browsers would keep it silent.
    context = new AudioContext();
    if (!worker) {
      worker = new Worker(new URL('./worker.ts', import.meta.url), { type: 'module' });
      worker.onmessage = receive;
      worker.onerror = () => fail('engine');
    }
    if (loaded === language()) void record();
    else {
      status.textContent = 'Starting…';
      send({ type: 'load', language: language(), wasm: new URL(`${import.meta.env.BASE_URL}tinyasr.wasm`, location.origin).href });
    }
  });
  stopButton.addEventListener('click', finish);
  copyButton.addEventListener('click', () => {
    void navigator.clipboard.writeText(said.textContent!.trim()).then(
      () => (status.textContent = 'Copied.'),
      () => (status.textContent = 'Copying was blocked. Select the text instead.'),
    );
  });
  removeButton.addEventListener('click', async () => {
    await caches.delete(CACHE);
    worker?.terminate();
    worker = null;
    loaded = null;
    recorded = false;
    status.textContent = 'Download removed.';
    await rest();
  });
  radios.forEach((radio) =>
    radio.addEventListener('change', () => {
      recorded = false;
      copyButton.hidden = true;
      said.hidden = true;
      status.textContent = '';
      void rest();
    }),
  );
  void rest();
}
