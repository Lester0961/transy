import { livePanel } from './live/panel';
import { formatTime, Player, wordAt, type Key } from './player';

const players: Record<Key, Player> = { en: new Player('en'), ko: new Player('ko') };
const $$ = <T extends Element>(selector: string) => [...document.querySelectorAll<T>(selector)];

for (const control of $$<HTMLElement>('.player')) {
  const player = players[control.dataset.player as Key];
  const button = control.querySelector<HTMLButtonElement>('.play')!;
  const seek = control.querySelector<HTMLInputElement>('.seek')!;
  const time = control.querySelector<HTMLElement>('.time')!;
  const label = button.getAttribute('aria-label')!;
  button.addEventListener('click', () => player.toggle());
  seek.addEventListener('input', () => player.seek((Number(seek.value) / 1000) * player.duration));
  player.listen((seconds, playing) => {
    button.toggleAttribute('data-playing', playing);
    button.setAttribute('aria-label', playing ? label.replace('Play', 'Pause') : label);
    seek.value = String(Math.round((seconds / player.duration) * 1000));
    seek.setAttribute('aria-valuetext', `${formatTime(seconds)} of ${formatTime(player.duration)}`);
    time.textContent = formatTime(playing || seconds > 0 ? seconds : player.duration);
  });
}

for (const list of $$<HTMLElement>('[data-words]')) {
  const key = list.dataset.words as Key;
  const buttons = [...list.querySelectorAll<HTMLButtonElement>('button')];
  buttons.forEach((button) =>
    button.addEventListener('click', () => {
      players[key].seek(Number(button.dataset.start) / 1000);
      void players[key].play();
    }),
  );
  let current = -1;
  players[key].listen((seconds, playing) => {
    const next = playing || seconds > 0 ? wordAt(key, seconds) : -1;
    if (next === current) return;
    buttons[current]?.removeAttribute('aria-current');
    buttons[next]?.setAttribute('aria-current', 'true');
    current = next;
  });
}

// The played part of each flat waveform.
for (const article of $$<HTMLElement>('[data-sample]')) {
  const key = article.dataset.sample as Key;
  const bars = [...article.querySelectorAll<SVGRectElement>('.wave rect')];
  players[key].listen((seconds) => {
    const played = (seconds / players[key].duration) * bars.length;
    bars.forEach((bar, i) => bar.classList.toggle('played', i < played));
  });
}

livePanel(document.getElementById('demo')!);

const search = document.querySelector<HTMLLabelElement>('.search');
if (search) {
  search.hidden = false;
  const input = search.querySelector('input')!;
  const items = $$<HTMLLIElement>('.languages li');
  const found = document.querySelector<HTMLElement>('.found')!;
  input.addEventListener('input', () => {
    const query = input.value.trim().toLocaleLowerCase();
    let shown = 0;
    for (const item of items) {
      item.hidden = !item.textContent!.toLocaleLowerCase().includes(query);
      if (!item.hidden) shown++;
    }
    found.textContent = query ? `${shown} of ${items.length} downloads` : '';
  });
}

// The 3D sentence, only where it can be held on screen and drawn well. Everyone else keeps the flat version.
const roomy = matchMedia('(min-width: 761px) and (min-height: 520px) and (prefers-reduced-motion: no-preference)');
const canDraw = () => {
  const canvas = document.createElement('canvas');
  return !!canvas.getContext('webgl2');
};
if (roomy.matches && canDraw()) {
  document.getElementById('stage')!.classList.add('held-mode');
  import('./glass/story')
    .then(({ tellStory }) => tellStory(players.en))
    .catch((error) => {
      console.error(error);
      document.getElementById('stage')!.classList.remove('held-mode');
    });
}
