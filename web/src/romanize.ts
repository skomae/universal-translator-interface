/**
 * On-device romanisation for the web PWA. VoicePad runs entirely in the
 * browser, so pinyin and romaji come from libraries that ship their own data
 * rather than a server. Both are heavy (kuromoji's dictionary alone is 17 MB),
 * so they are imported dynamically: English users never fetch them, and a
 * failed download only costs the pinyin/romaji line, not the transcript.
 *
 * Kuroshiro is initialised once per page load and the promise is shared, since
 * building the kuromoji analyser parses the whole dictionary and must not be
 * repeated per transcript line.
 */

export type SpeechLanguage = 'en' | 'zh' | 'ja';

/** A romanised rendering of one transcript line. */
export interface Romanization {
  text: string;
  kind: 'pinyin' | 'romaji';
}

const DEFAULT_DICT_PATH = '/kuromoji-dict/';

/**
 * pinyin-pro spaces every syllable and pads CJK punctuation, which reads as
 * "hǎo ， wǒ men" — fine for lookup, wrong for a caption line.
 */
const PUNCTUATION_PADDING = /\s*([，。！？、；：（）「」])\s*/g;

function tidyPinyin(raw: string): string {
  return raw.replace(PUNCTUATION_PADDING, '$1').replace(/\s+/g, ' ').trim();
}

/**
 * Kuroshiro's spaced mode separates every token, punctuation included, so a
 * line ends up as "desu ne , kōen o sanpo shi masho u .".
 */
const SPACE_BEFORE_PUNCTUATION = /\s+([,.;:!?)\]」』])/g;
const SPACE_AFTER_OPENING = /([(\[「『])\s+/g;

function tidyRomaji(raw: string): string {
  return raw
    .replace(SPACE_BEFORE_PUNCTUATION, '$1')
    .replace(SPACE_AFTER_OPENING, '$1')
    .replace(/\s+/g, ' ')
    .trim();
}

interface KuroshiroInstance {
  init(analyzer: unknown): Promise<void>;
  convert(text: string, options: Record<string, string>): Promise<string>;
}

type KuroshiroConstructor = new () => KuroshiroInstance;
type AnalyzerConstructor = new (options: { dictPath: string }) => unknown;

let japanese: Promise<KuroshiroInstance> | null = null;

const VENDOR = {
  kuroshiro: '/vendor/kuroshiro.min.js',
  analyzer: '/vendor/kuroshiro-analyzer-kuromoji.min.js',
};

declare global {
  interface Window {
    Kuroshiro?: KuroshiroConstructor | { default: KuroshiroConstructor };
    KuromojiAnalyzer?: AnalyzerConstructor | { default: AnalyzerConstructor };
  }
}

/** Injects a classic script once; the UMD builds need a real script context. */
function loadScript(src: string): Promise<void> {
  return new Promise((resolve, reject) => {
    if (document.querySelector(`script[src="${src}"]`)) return resolve();
    const s = document.createElement('script');
    s.src = src;
    s.async = true;
    s.onload = () => resolve();
    s.onerror = () => reject(new Error(`Could not load ${src}`));
    document.head.append(s);
  });
}

function umdDefault<T>(value: T | { default: T } | undefined): T | undefined {
  if (!value) return undefined;
  return typeof value === 'function' ? (value as T) : (value as { default: T }).default;
}

/**
 * Browser path: the npm entry points drag kuromoji's zlib.js into the bundle,
 * where top-level `this` is undefined and the dictionary loader dies. The UMD
 * files are copied to /vendor by scripts/fetch-assets.mjs and behave.
 */
async function browserConverter(dictPath: string): Promise<KuroshiroInstance> {
  await loadScript(VENDOR.kuroshiro);
  await loadScript(VENDOR.analyzer);
  const KuroshiroCtor = umdDefault(window.Kuroshiro);
  const AnalyzerCtor = umdDefault(window.KuromojiAnalyzer);
  if (!KuroshiroCtor || !AnalyzerCtor) throw new Error('Japanese romaji libraries did not load');
  const kuroshiro = new KuroshiroCtor();
  await kuroshiro.init(new AnalyzerCtor({ dictPath }));
  return kuroshiro;
}

/**
 * The dictionary path is fixed by the first Japanese call: the analyser is
 * built once and browser callers all pass the same '/kuromoji-dict/'.
 */
function converter(dictPath: string): Promise<KuroshiroInstance> {
  if (!japanese) {
    japanese = (async () => {
      if (typeof window !== 'undefined') return browserConverter(dictPath);
      // Node verification path: real packages, no DOM.
      // @ts-expect-error kuroshiro ships no type declarations.
      const { default: Kuroshiro } = await import('kuroshiro');
      // @ts-expect-error kuroshiro-analyzer-kuromoji ships no type declarations.
      const { default: KuromojiAnalyzer } = await import('kuroshiro-analyzer-kuromoji');
      const kuroshiro = new (Kuroshiro as KuroshiroConstructor)();
      await kuroshiro.init(new (KuromojiAnalyzer as AnalyzerConstructor)({ dictPath }));
      return kuroshiro;
    })();
  }
  return japanese;
}

/**
 * Romanise one transcript line. Returns null for English (nothing to add) and
 * for empty/whitespace input. Rejects if the language library fails to load.
 * opts.dictPath lets Node tests point at the kuromoji dictionary; the browser
 * default is '/kuromoji-dict/'.
 */
export async function romanize(
  text: string,
  lang: SpeechLanguage,
  opts?: { dictPath?: string },
): Promise<Romanization | null> {
  if (lang === 'en' || text.trim() === '') return null;

  if (lang === 'zh') {
    const { pinyin } = await import('pinyin-pro');
    return { text: tidyPinyin(pinyin(text, { toneType: 'symbol' })), kind: 'pinyin' };
  }

  const dictPath = opts?.dictPath ?? DEFAULT_DICT_PATH;
  // Kuroshiro's 'normal' mode returns romaji with no word boundaries at all.
  const kuroshiro = await converter(dictPath.endsWith('/') ? dictPath : `${dictPath}/`);
  const romaji = await kuroshiro.convert(text, {
    to: 'romaji',
    mode: 'spaced',
    romajiSystem: 'hepburn',
  });
  return { text: tidyRomaji(romaji), kind: 'romaji' };
}
