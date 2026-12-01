/**
 * On-device English translation for the web demo.
 *
 * Android ships a translation model per language too; in the browser the
 * cheapest thing that actually works is MarianMT "opus-mt" through
 * transformers.js (onnxruntime-web), 8-bit encoder + decoder. English ASR plus
 * a small zh→en / ja→en model gives roughly the same product as a multilingual
 * speech model, without a second Whisper.
 *
 * One pipeline per language is built lazily on first use and kept for the
 * lifetime of the page; inference is serialised because two generations at
 * once on the same WASM heap is the fastest way to run out of memory.
 */

import type { TranslationPipeline } from '@huggingface/transformers';

export type TranslateLanguage = 'zh' | 'ja';

/** One step of the one-time model download. progress is 0..1, or -1 while unknown. */
export interface TranslateProgress {
  progress: number;
  file?: string;
}

export interface TranslationModelInfo {
  id: string;
  label: string;
  sizeMB: number;
}

type ProgressListener = (p: TranslateProgress) => void;

const MODELS: Record<TranslateLanguage, TranslationModelInfo> = {
  zh: { id: 'Xenova/opus-mt-zh-en', label: 'Opus-MT zh→en', sizeMB: 120 },
  ja: { id: 'Xenova/opus-mt-ja-en', label: 'Opus-MT ja→en', sizeMB: 120 },
};

/** The on-device English translator used for a source language. */
export function translationModel(lang: TranslateLanguage): TranslationModelInfo {
  return MODELS[lang];
}

/* -------------------------------------------------------------------------- */
/* Runtime configuration                                                      */
/* -------------------------------------------------------------------------- */

/**
 * Node's onnxruntime build has no "wasm" device name (it exposes cpu/webgpu/
 * coreml), so the same module can be exercised from a script. In a browser this
 * is always 'wasm'.
 */
const DEVICE = typeof window === 'undefined' ? 'cpu' : 'wasm';

let configured: Promise<void> | undefined;

/** Mirror src/asr.ts before any pipeline exists. */
function configureRuntime(): Promise<void> {
  configured ??= (async () => {
    // Point onnxruntime's WASM runtime at our own /ort directory, as asr.ts
    // does, so the app needs no CDN. In Node there is no /ort route, so the
    // package default is used instead.
    const ort = await import('onnxruntime-web');
    try {
      const wasm: any = (ort as any).env?.wasm;
      if (wasm) {
        if (typeof window !== 'undefined') wasm.wasmPaths = '/ort/';
        wasm.numThreads = 1;
        wasm.proxy = false;
      }
    } catch {
      /* older transformers builds: nothing to configure */
    }

    const { env } = await import('@huggingface/transformers');
    env.allowLocalModels = false;
    // The Cache API is what makes the download one-time in a browser; Node has
    // no such cache and transformers.js throws if asked for it there.
    if (typeof caches !== 'undefined') env.useBrowserCache = true;

    // One thread and no memory arena keeps the WASM heap small — the difference
    // between loading and "RangeError: Out of memory" on an iPhone.
    try {
      const wasm: any = (env.backends.onnx as any)?.wasm;
      if (wasm) {
        wasm.numThreads = 1;
        wasm.proxy = false;
        if (typeof window !== 'undefined' && !wasm.wasmPaths) wasm.wasmPaths = '/ort/';
      }
    } catch {
      /* older transformers builds: nothing to configure */
    }
  })();
  return configured;
}

/* -------------------------------------------------------------------------- */
/* Pipeline loading                                                           */
/* -------------------------------------------------------------------------- */

interface Loader {
  promise: Promise<TranslationPipeline>;
  listeners: Set<ProgressListener>;
}

const loaders = new Map<TranslateLanguage, Loader>();

/**
 * Build (or join) the pipeline for a language. Concurrent callers share one
 * load; each still receives the download progress events that remain.
 */
function loadPipeline(lang: TranslateLanguage, onProgress?: ProgressListener): Promise<TranslationPipeline> {
  let loader = loaders.get(lang);
  if (!loader) {
    const listeners = new Set<ProgressListener>();
    const promise = createPipeline(lang, listeners).catch((err) => {
      // A failed download must not poison every later attempt.
      loaders.delete(lang);
      throw err;
    });
    loader = { promise, listeners };
    loaders.set(lang, loader);
    promise.then(
      () => listeners.clear(),
      () => listeners.clear(),
    );
  }
  if (onProgress) loader.listeners.add(onProgress);
  return loader.promise;
}

async function createPipeline(lang: TranslateLanguage, listeners: Set<ProgressListener>): Promise<TranslationPipeline> {
  await configureRuntime();
  const { pipeline } = await import('@huggingface/transformers');

  // Aggregate across files exactly like src/asr.ts: sum of loaded over sum of
  // total, so the bar reflects the whole download, not the current file.
  const totals = new Map<string, { loaded: number; total: number }>();
  let last = -2;
  const emit = (file?: string, force = false) => {
    let l = 0;
    let t = 0;
    for (const v of totals.values()) {
      l += v.loaded;
      t += v.total;
    }
    const progress = t > 0 ? Math.min(1, l / t) : -1;
    if (!force && progress === last) return;
    last = progress;
    for (const fn of listeners) fn({ progress, file });
  };

  const pipe = (await pipeline('translation', MODELS[lang].id, {
    device: DEVICE,
    dtype: 'q8',
    // Smaller peak heap while the sessions are built.
    session_options: {
      enableCpuMemArena: false,
      enableMemPattern: false,
      executionMode: 'sequential',
    },
    progress_callback: (event: any) => {
      const file = event?.file;
      if (!file) return;
      if (event.status === 'progress') {
        totals.set(file, { loaded: event.loaded ?? 0, total: event.total ?? 0 });
        emit(file);
      } else if (event.status === 'done') {
        const known = totals.get(file);
        const total = known?.total ?? event.total ?? 0;
        totals.set(file, { loaded: total, total });
        emit(file);
      }
    },
  })) as TranslationPipeline;

  // Cached models can finish without a usable final progress event; make sure
  // the caller's bar lands on 1 (and does not fire twice).
  if (last !== 1) emit(undefined, true);

  return pipe;
}

/* -------------------------------------------------------------------------- */
/* Inference                                                                  */
/* -------------------------------------------------------------------------- */

/** One promise chain for both languages: never two generations at once. */
let queue: Promise<unknown> = Promise.resolve();

function enqueue<T>(job: () => Promise<T>): Promise<T> {
  const run = queue.then(job, job);
  queue = run.then(
    () => undefined,
    () => undefined,
  );
  return run;
}

const CACHE_LIMIT = 64;
const cache = new Map<string, string>();

function cacheGet(key: string): string | undefined {
  const hit = cache.get(key);
  if (hit === undefined) return undefined;
  // Refresh recency: the oldest entry is simply the first key.
  cache.delete(key);
  cache.set(key, hit);
  return hit;
}

function cacheSet(key: string, value: string): void {
  cache.set(key, value);
  while (cache.size > CACHE_LIMIT) {
    const oldest = cache.keys().next();
    if (oldest.done) break;
    cache.delete(oldest.value);
  }
}

/**
 * Translate one finished transcript line into English. Loads the ONNX model on
 * first use, serialises calls, and caches recent results. Rejects on failure.
 */
export async function translateToEnglish(
  text: string,
  lang: TranslateLanguage,
  onProgress?: (p: TranslateProgress) => void,
): Promise<string> {
  const source = text.trim();
  if (!source) return '';

  const key = `${lang}\u0000${source}`;
  const cached = cacheGet(key);
  if (cached !== undefined) return cached;

  const pipe = await loadPipeline(lang, onProgress);

  return enqueue(async () => {
    // A second call may have filled the cache while this one queued.
    const again = cacheGet(key);
    if (again !== undefined) return again;

    const out: any = await pipe(source, { max_new_tokens: 256 });
    const first = Array.isArray(out) ? out[0] : out;
    const translation = String(first?.translation_text ?? '').trim();
    cacheSet(key, translation);
    return translation;
  });
}
