// The microphone as 16 kHz mono chunks, whatever rate the device records at.

const TAPS = 64;
const WORKLET = `registerProcessor('capture', class extends AudioWorkletProcessor {
  constructor() { super(); this.block = new Float32Array(2048); this.at = 0; }
  process(inputs) {
    const input = inputs[0][0];
    if (input) {
      for (const sample of input) {
        this.block[this.at++] = sample;
        if (this.at === this.block.length) { this.port.postMessage(this.block.slice()); this.at = 0; }
      }
    }
    return true;
  }
});`;

/** Resamples a stream with a windowed-sinc low-pass, so that high sounds do not fold back into speech. */
export function resampler(from: number, to = 16_000) {
  const step = from / to;
  const cutoff = Math.min(1, to / from) * 0.94;
  let kept = new Float32Array(TAPS);
  let position = TAPS / 2;
  return (chunk: Float32Array) => {
    if (from === to) return chunk;
    const input = new Float32Array(kept.length + chunk.length);
    input.set(kept);
    input.set(chunk, kept.length);
    const out = new Float32Array(Math.max(0, Math.ceil((input.length - TAPS / 2 - position) / step)));
    let n = 0;
    for (; position < input.length - TAPS / 2; position += step) {
      const first = Math.floor(position) - TAPS / 2 + 1;
      let sum = 0;
      for (let i = 0; i < TAPS; i++) {
        const distance = position - (first + i);
        const angle = Math.PI * distance * cutoff;
        const sinc = distance === 0 ? 1 : Math.sin(angle) / angle;
        const window = 0.5 + 0.5 * Math.cos((2 * Math.PI * distance) / TAPS);
        sum += input[first + i] * sinc * window * cutoff;
      }
      out[n++] = sum;
    }
    const drop = Math.floor(position) - TAPS / 2;
    kept = input.slice(drop);
    position -= drop;
    return out.subarray(0, n);
  };
}

/**
 * Starts capturing. [context] must have been created during a click, or some browsers keep it silent.
 * Returns a function that releases the microphone.
 */
export async function listen(context: AudioContext, onChunk: (samples: Float32Array) => void) {
  const stream = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1 } });
  const release = () => stream.getTracks().forEach((track) => track.stop());
  try {
    const url = URL.createObjectURL(new Blob([WORKLET], { type: 'text/javascript' }));
    await context.audioWorklet.addModule(url);
    URL.revokeObjectURL(url);
    await context.resume();
    const source = context.createMediaStreamSource(stream);
    const capture = new AudioWorkletNode(context, 'capture');
    const resample = resampler(context.sampleRate);
    capture.port.onmessage = ({ data }) => onChunk(resample(data).slice());
    source.connect(capture).connect(context.destination);
    return () => {
      capture.port.onmessage = null;
      source.disconnect();
      release();
      void context.close();
    };
  } catch (error) {
    release();
    throw error;
  }
}
