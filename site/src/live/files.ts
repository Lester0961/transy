// The same pinned model files and checksums as the Android app.
import catalog from '../../../app/src/main/assets/catalog.json';

export type Language = 'en' | 'ko';
export interface ModelFile {
  name: string;
  url: string;
  size: number;
  sha256: string;
}

const PACKS: Record<Language, string> = { en: 'en-ru-uk', ko: 'ko' };

/** The speech detector, the paragraph model and the language's recognizer, in that order. */
export const filesFor = (language: Language): ModelFile[] => [
  ...catalog.common,
  catalog.packs.find((p) => p.id === PACKS[language])!.file,
];

export const megabytes = (language: Language) => Math.round(filesFor(language).reduce((sum, f) => sum + f.size, 0) / 1e6);

export const CACHE = 'transy-models';
