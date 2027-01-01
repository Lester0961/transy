import samples from '../data/samples.json';
import type { Player } from '../player';
import { createGlass, type Fin, type Frame } from './scene';

const COUNT = 160;
const clamp = (v: number, min = 0, max = 1) => Math.min(max, Math.max(min, v));
/** 0 before [from], 1 after [to], eased in between. */
const ramp = (v: number, from: number, to: number) => {
  const t = clamp((v - from) / (to - from));
  return t < 0.5 ? 4 * t * t * t : 1 - (-2 * t + 2) ** 3 / 2;
};
const mix = (a: number, b: number, t: number) => a + (b - a) * t;
const mixFin = (a: Fin, b: Fin, t: number): Fin => ({
  x: mix(a.x, b.x, t),
  y: mix(a.y, b.y, t),
  w: mix(a.w, b.w, t),
  h: mix(a.h, b.h, t),
  d: mix(a.d, b.d, t),
});

export function tellStory(player: Player) {
  const sample = samples.en;
  const screen = samples.screen;
  const $ = <T extends Element>(selector: string) => document.querySelector<T>(selector)!;
  const story = $<HTMLElement>('#story');
  const canvas = $<HTMLCanvasElement>('.held .glass');
  const title = $<HTMLElement>('.story-title');
  const phone = $<HTMLElement>('.phone');
  const control = $<HTMLElement>('.held > .player');
  const captions = [...document.querySelectorAll<HTMLElement>('.captions p')];
  const words = [...document.querySelectorAll<HTMLLIElement>('.held > .words li')];

  const levels = sample.peaks.map((p) => p / 255);
  // Which word each bar belongs to: the last one that has started by the middle of the bar.
  const wordOf = levels.map((_, i) => {
    const ms = ((i + 0.5) / COUNT) * sample.durationMs;
    let index = 0;
    sample.words.forEach((w, j) => {
      if (w.start <= ms) index = j;
    });
    return index;
  });

  const glass = createGlass(canvas, COUNT);
  let width = 0;
  let height = 0;
  let line: { x: number; y: number }[] = [];
  let under: { x: number; y: number }[] = [];
  let hero: Fin[] = [];
  let heroY = 0;
  let centred: Fin[] = [];
  let spaced: Fin[] = [];
  let landed: Fin[] = [];
  let phoneBox = { x: 0, y: 0, w: 0, h: 0 };
  const glow = new Float32Array(COUNT);
  const played = new Float32Array(COUNT);

  function layout() {
    width = canvas.clientWidth;
    height = canvas.clientHeight;
    glass.resize(width, height, Math.min(devicePixelRatio, 1.5));
    const span = width * 0.86;
    const left = (width - span) / 2;
    const step = span / COUNT;

    // In the opening the bars live between the download button and the player, whatever the window's height.
    const top = $<HTMLElement>('.get').getBoundingClientRect().bottom + scrollY + 36;
    const bottom = control.offsetTop - 64;
    const tallest = clamp(bottom - top, 60, height * 0.22);
    heroY = Math.max((top + bottom) / 2, height * 0.66);
    hero = levels.map((level, i) => ({
      x: left + (i + 0.5) * step, y: heroY, w: step * 0.62, h: Math.max(level * tallest, 5), d: 30,
    }));
    centred = levels.map((level, i) => ({
      x: left + (i + 0.5) * step, y: height * 0.46, w: step * 0.62, h: Math.max(level * height * 0.32, 5), d: 22,
    }));

    // Words pull apart: the same bars, with a gap wherever a new word starts.
    const gap = clamp(width * 0.011, 9, 18);
    const count = wordOf[COUNT - 1] + 1;
    const tight = (width * 0.92 - gap * (count - 1)) / COUNT;
    const start = width * 0.04;
    spaced = centred.map((fin, i) => ({ ...fin, x: start + (i + 0.5) * tight + wordOf[i] * gap, w: tight * 0.62, h: fin.h * 0.8 }));

    // Labels sit under their own bars; a label that would collide drops a row.
    const rows: number[] = [];
    const labelTop = height * 0.46 + height * 0.16 * 0.8 + 18;
    under = words.map((word, j) => {
      const own = spaced.filter((_, i) => wordOf[i] === j);
      const centre = own.length ? (own[0].x + own[own.length - 1].x) / 2 : start;
      const half = word.offsetWidth / 2;
      let row = rows.findIndex((end) => centre - half > end + 4);
      if (row < 0) row = rows.length < 4 ? rows.length : rows.indexOf(Math.min(...rows));
      const x = clamp(centre, half + 8, width - half - 8);
      rows[row] = x + half;
      return { x, y: labelTop + row * 32 };
    });

    // While the sample plays in the opening, the words gather in a line as they are spoken.
    const space = 2;
    const lines: number[][] = [[]];
    let used = 0;
    words.forEach((word, j) => {
      if (used + word.offsetWidth > width * 0.82 && lines[lines.length - 1].length) {
        lines.push([]);
        used = 0;
      }
      lines[lines.length - 1].push(j);
      used += word.offsetWidth + space;
    });
    line = [];
    lines.forEach((members, row) => {
      const total = members.reduce((sum, j) => sum + words[j].offsetWidth + space, -space);
      let x = (width - total) / 2;
      for (const j of members) {
        line[j] = { x: x + words[j].offsetWidth / 2, y: height * 0.835 + row * 30 };
        x += words[j].offsetWidth + space;
      }
    });

    // The phone, and where its playback bar is: the bars finish exactly on top of the app's own.
    const phoneHeight = Math.min(height * 0.84, 780);
    const phoneWidth = (phoneHeight * screen.width) / screen.height;
    phoneBox = { x: width * 0.64 - phoneWidth / 2, y: (height - phoneHeight) / 2, w: phoneWidth, h: phoneHeight };
    const unit = phoneWidth / screen.width;
    const bar = {
      left: phoneBox.x + screen.scrubber.left * unit,
      top: phoneBox.y + screen.scrubber.top * unit,
      width: screen.scrubber.width * unit,
      height: screen.scrubber.height * unit,
    };
    const slot = bar.width / 80;
    landed = levels.map((_, i) => {
      const pair = Math.floor(i / 2);
      const level = Math.max(levels[2 * pair], levels[2 * pair + 1]);
      const w = slot * 0.56;
      return { x: bar.left + pair * slot + slot * 0.22 + w / 2, y: bar.top + bar.height / 2, w, h: Math.max(level * bar.height, w), d: w };
    });
  }

  const begun = performance.now();
  let scheduled = false;
  let visible = true;
  let slow = 0;
  let frames = 0;
  let simple = false;

  function progress() {
    const box = story.getBoundingClientRect();
    return clamp(-box.top / (box.height - innerHeight));
  }

  function draw(now: number) {
    scheduled = false;
    const p = progress();
    const intro = clamp((now - begun) / 900);
    const gather = ramp(p, 0.02, 0.18);
    const apart = ramp(p, 0.22, 0.4);
    const land = ramp(p, 0.62, 0.84);
    const seconds = player.time;
    const active = player.playing || seconds > 0;

    const fins = hero.map((from, i) => {
      const fin = mixFin(mixFin(mixFin(from, centred[i], gather), spaced[i], apart), landed[i], land);
      // At first load the bars rise to their real heights, left to right.
      const rise = ramp(intro * 1.6 - (i / COUNT) * 0.6, 0, 1);
      fin.h = mix(4, fin.h, rise);
      const time = ((i + 0.5) / COUNT) * player.duration;
      glow[i] = active && land < 0.5 ? Math.exp(-(((time - seconds) / 0.11) ** 2)) * 1.4 + (time < seconds ? 0.05 : 0) : 0;
      played[i] = active && time < seconds ? 1 - land : 0;
      return fin;
    });

    const slide = ramp(p, 0.6, 0.76);
    const frame: Frame = {
      fins,
      cx: width / 2,
      cy: mix(mix(heroY, height * 0.46, gather), fins[0].y, land),
      yaw: -0.34 * (1 - gather),
      pitch: 0.05 * (1 - gather),
      glow,
      played,
      shadow: 0.9 * (1 - apart),
      ink: land,
      screen: slide > 0 ? { ...phoneBox, y: phoneBox.y + (1 - slide) * height } : null,
    };
    const startedAt = performance.now();
    glass.render(frame);
    // If drawing is far too slow for smooth scrolling, give up refraction rather than stutter.
    if (!simple && frames < 40 && intro === 1 && !new URLSearchParams(location.search).has('full')) {
      frames++;
      if (performance.now() - startedAt > 45) slow++;
      if (slow > 12) {
        simple = true;
        glass.simplify();
      }
    }

    title.style.opacity = String(ramp(p, 0.1, 0.18) * (1 - ramp(p, 0.6, 0.66)));
    control.style.opacity = String(1 - ramp(p, 0.6, 0.66));
    control.style.visibility = p > 0.66 ? 'hidden' : 'visible';
    const fades = [
      ramp(p, 0.14, 0.18) * (1 - ramp(p, 0.26, 0.3)),
      ramp(p, 0.3, 0.34) * (1 - ramp(p, 0.58, 0.62)),
      ramp(p, 0.76, 0.84),
    ];
    captions.forEach((caption, i) => (caption.style.opacity = String(fades[i])));

    const toBars = ramp(p, 0.24, 0.42);
    const gone = ramp(p, 0.6, 0.66);
    words.forEach((word, j) => {
      const spoken = active && sample.words[j].start <= seconds * 1000;
      const x = mix(line[j].x, under[j].x, toBars) - word.offsetWidth / 2;
      const y = mix(line[j].y, under[j].y, toBars);
      const shown = Math.max(spoken ? 1 : 0, ramp(p, 0.26, 0.34)) * (1 - gone);
      word.style.transform = `translate3d(${x}px, ${y}px, 0)`;
      word.style.opacity = String(shown);
      word.style.visibility = shown > 0.02 ? 'visible' : 'hidden';
    });

    if (intro < 1) request();
  }

  function request() {
    if (!scheduled && visible) {
      scheduled = true;
      requestAnimationFrame(draw);
    }
  }

  const picture = phone.querySelector('img')!;
  void picture.decode().then(() => {
    glass.setScreen(picture, screen.scrubber, screen.width);
    request();
  });
  const relayout = () => {
    layout();
    request();
  };
  new IntersectionObserver(([entry]) => {
    visible = entry.isIntersecting;
    request();
  }).observe(story);
  addEventListener('scroll', request, { passive: true });
  new ResizeObserver(relayout).observe(canvas);
  void document.fonts.ready.then(relayout);
  relayout();
  player.listen(() => request());
}
