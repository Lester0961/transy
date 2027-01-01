import samples from './data/samples.json';

export type Key = 'en' | 'ko';
type Listener = (seconds: number, playing: boolean) => void;

/** One recording. Only one plays at a time; listeners hear every frame while it plays. */
export class Player {
  readonly duration: number;
  private audio: HTMLAudioElement | null = null;
  private listeners: Listener[] = [];
  private position = 0;
  private frame = 0;
  static all: Player[] = [];

  constructor(readonly key: Key) {
    this.duration = samples[key].durationMs / 1000;
    Player.all.push(this);
  }

  get time() {
    return this.position;
  }

  get playing() {
    return !!this.audio && !this.audio.paused;
  }

  listen(listener: Listener) {
    this.listeners.push(listener);
    listener(this.position, this.playing);
  }

  toggle() {
    if (this.playing) this.pause();
    else void this.play();
  }

  async play() {
    Player.all.forEach((other) => other !== this && other.pause());
    const audio = this.element();
    if (this.position >= this.duration - 0.05) this.position = 0;
    audio.currentTime = this.position;
    await audio.play();
    const tick = () => {
      this.position = audio.currentTime;
      this.emit();
      if (!audio.paused) this.frame = requestAnimationFrame(tick);
    };
    cancelAnimationFrame(this.frame);
    tick();
  }

  pause() {
    if (!this.playing) return;
    this.audio!.pause();
    this.emit();
  }

  seek(seconds: number) {
    this.position = Math.min(Math.max(seconds, 0), this.duration);
    if (this.audio) this.audio.currentTime = this.position;
    this.emit();
  }

  private element() {
    if (!this.audio) {
      this.audio = new Audio(`audio/${this.key}.m4a`);
      this.audio.addEventListener('ended', () => {
        this.position = 0;
        this.emit();
      });
      this.audio.addEventListener('pause', () => this.emit());
    }
    return this.audio;
  }

  private emit() {
    const playing = this.playing;
    this.listeners.forEach((listener) => listener(this.position, playing));
  }
}

export const formatTime = (seconds: number) => {
  const s = Math.floor(seconds);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
};

/** The word being spoken at [seconds], or -1. */
export const wordAt = (key: Key, seconds: number) => {
  const ms = seconds * 1000;
  const words = samples[key].words;
  for (let i = words.length - 1; i >= 0; i--) if (words[i].start <= ms) return ms <= words[i].end + 150 ? i : -1;
  return -1;
};
