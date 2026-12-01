/**
 * Copies the browser assets the demo serves itself (so it works offline and
 * needs no CDN): the Silero VAD model from the Android app, onnxruntime's WASM
 * runtime files, and the kuromoji dictionary used for Japanese romaji. Run
 * automatically by `pnpm install`/`pnpm build`.
 */
import { copyFileSync, mkdirSync, readdirSync, existsSync, statSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = dirname(fileURLToPath(import.meta.url)) + '/..';
const pub = join(root, 'public');
const ortDir = join(root, 'ort');
mkdirSync(join(pub), { recursive: true });
mkdirSync(ortDir, { recursive: true });

// 1. Silero VAD — the exact file the Android app bundles.
const vadSrc = join(root, '../android/app/src/main/assets/silero_vad.onnx');
if (existsSync(vadSrc)) {
  copyFileSync(vadSrc, join(pub, 'silero_vad.onnx'));
  console.log('copied silero_vad.onnx from the Android app');
} else {
  console.warn('Android silero_vad.onnx not found — leaving existing copy');
}

// 2. Bergamot translator worker (model files come from scripts/fetch-models.mjs).
const bergamotSrc = join(root, 'node_modules/@browsermt/bergamot-translator/worker');
if (existsSync(bergamotSrc)) {
  const dst = join(root, 'bergamot');
  mkdirSync(dst, { recursive: true });
  for (const f of readdirSync(bergamotSrc)) copyFileSync(join(bergamotSrc, f), join(dst, f));
  console.log('copied bergamot worker to bergamot/');
}

// 3. onnxruntime-web WASM runtime (glue + binaries).
const ortDist = join(root, 'node_modules/onnxruntime-web/dist');
if (existsSync(ortDist)) {
  let n = 0;
  for (const f of readdirSync(ortDist)) {
    if (/^ort-wasm.*\.(wasm|mjs|js)$/.test(f)) {
      copyFileSync(join(ortDist, f), join(ortDir, f));
      n++;
    }
  }
  console.log(`copied ${n} onnxruntime-web files to ort/`);
} else {
  console.warn('onnxruntime-web not installed yet');
}

// 4. kuromoji's dictionary and the two UMD libraries that read it, for
// Japanese romaji. 17 MB of dictionary is fetched only when the user picks
// 日本語, and the UMD builds are used instead of the npm entry points because
// kuromoji's bundled zlib.js assumes a classic script (top-level `this`), which
// an ES-module import breaks with "Cannot use 'in' operator ... in undefined".
const vendor = join(pub, 'vendor');
mkdirSync(vendor, { recursive: true });
const umd = [
  ['kuroshiro', 'dist/kuroshiro.min.js', 'kuroshiro.min.js'],
  ['kuroshiro-analyzer-kuromoji', 'dist/kuroshiro-analyzer-kuromoji.min.js', 'kuroshiro-analyzer-kuromoji.min.js'],
];
for (const [pkg, from, to] of umd) {
  const src = join(root, 'node_modules', pkg, from);
  if (existsSync(src)) {
    copyFileSync(src, join(vendor, to));
    console.log(`copied ${to} to vendor/`);
  } else {
    console.warn(`${pkg} not installed yet — Japanese romaji will be unavailable`);
  }
}

const kuromojiDict = join(root, 'node_modules/kuromoji/dict');
if (existsSync(kuromojiDict)) {
  const dst = join(pub, 'kuromoji-dict');
  mkdirSync(dst, { recursive: true });
  let n = 0;
  for (const f of readdirSync(kuromojiDict)) {
    const src = join(kuromojiDict, f);
    const out = join(dst, f);
    if (existsSync(out) && statSync(out).size === statSync(src).size) continue;
    copyFileSync(src, out);
    n++;
  }
  console.log(n > 0 ? `copied ${n} kuromoji dictionary files` : 'kuromoji dictionary already in place');
} else {
  console.warn('kuromoji not installed yet — Japanese romaji will be unavailable');
}
