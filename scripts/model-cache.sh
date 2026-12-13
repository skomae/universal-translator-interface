#!/bin/sh
# Local model-pack cache for the Android build.
#
# The ASR archives, TTS voices, Bergamot models and the sherpa-onnx library are
# ~1.2 GB, fetched from GitHub Releases and Mozilla's storage bucket, and never
# committed. Every Gradle fetch lands in a cache first — android/models by
# default — so a rebuild, a `git clean -xdf` or a fresh worktree costs no
# download. See "Model packs for local builds" in android/README.md.
#
#   scripts/model-cache.sh list            what is cached, and what is missing
#   scripts/model-cache.sh verify          check cached files (sizes, Bergamot hashes)
#   scripts/model-cache.sh save <serial>   copy the packs out of an installed APK
#
# Override the cache with UNIVERSAL_MODEL_CACHE=/path/to/models.
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
CACHE=${UNIVERSAL_MODEL_CACHE:-$ROOT/android/models}
PKG=${UNIVERSAL_PKG:-com.universaltranslator.app}

# The two Bergamot model files carry sha256 sums in the translations registry;
# the vocab/lex files have none. Gradle checks these too.
BERGAMOT_HASHES="
model.enzh.intgemm.alphas.bin ce4486f728641a36269a245248dcb53405e76d96d9eba68dcb4172f29521e092
model.zhen.intgemm.alphas.bin 3535442962ec8f4a553cc19b206befcac689ee9cddaea44fa91e21527fc30ac2
"

# What a bundled build must have, by cache path. Sizes are the release assets
# (Whisper turbo is only bundled with -PbundleUniversal=true).
REQUIRED="
asr/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2
asr/sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8.tar.bz2
voices/vits-melo-tts-zh_en.tar.bz2
voices/kitten-nano-en-v0_8-int8.tar.bz2
voices/lexicon-en-us.txt
bergamot/model.enzh.intgemm.alphas.bin
bergamot/model.zhen.intgemm.alphas.bin
bergamot/srcvocab.enzh.spm
bergamot/trgvocab.enzh.spm
bergamot/vocab.zhen.spm
bergamot/lex.50.50.enzh.s2t.bin
bergamot/lex.50.50.zhen.s2t.bin
vad/silero_vad.onnx
libs/sherpa-onnx-2.0.3.aar
libs/voicepad-models-0.2.0.aar
"

list() {
    echo "cache: $CACHE"
    if [ ! -d "$CACHE" ]; then
        echo "  (absent: a bundled build downloads every pack)"
        return 1
    fi
    find "$CACHE" -type f ! -name '*.part' -print0 | sort -z |
        xargs -0 ls -l 2>/dev/null | awk '{printf "  %8.1f MB  %s\n", $5 / 1048576, $NF}' |
        sed "s#$CACHE/##"
    echo "  ----"
    du -sh "$CACHE" | awk '{print "  total: " $1}'
    missing=0
    for want in $REQUIRED; do
        [ -f "$CACHE/$want" ] || { echo "  missing: $want"; missing=$((missing + 1)); }
    done
    [ "$missing" -eq 0 ] && echo "  all bundled packs present"
    return 0
}

verify() {
    [ -d "$CACHE" ] || { echo "no cache at $CACHE"; exit 1; }
    status=$(mktemp)
    trap 'rm -f "$status"' EXIT INT TERM
    for want in $REQUIRED; do
        [ -s "$CACHE/$want" ] || { echo "MISSING  $want"; echo bad >>"$status"; }
    done
    echo "$BERGAMOT_HASHES" | while read -r name expected; do
        [ -n "${name:-}" ] || continue
        file="$CACHE/bergamot/$name"
        [ -f "$file" ] || continue
        actual=$(shasum -a 256 "$file" | awk '{print $1}')
        if [ "$actual" = "$expected" ]; then
            echo "ok       bergamot/$name"
        else
            echo "BAD      bergamot/$name (sha256 $actual, expected $expected)"
            echo bad >>"$status"
        fi
    done
    # A stray .part means a build was killed mid-download: it is not usable.
    find "$CACHE" -name '*.part' -print | while read -r part; do
        echo "PARTIAL  $part (delete it)"
        echo bad >>"$status"
    done
    if [ -s "$status" ]; then
        echo "cache is incomplete: see above"
        exit 1
    fi
    echo "cache is complete: $(du -sh "$CACHE" | awk '{print $1}')"
}

save() {
    src=${1:?usage: $0 save <adb-serial | app.apk>}
    tmp=$(mktemp -d)
    trap 'rm -rf "$tmp"' EXIT INT TERM
    if [ -f "$src" ]; then
        apk=$src
        echo "reading $apk"
    else
        command -v adb >/dev/null || { echo "adb not found"; exit 1; }
        remote=$(adb -s "$src" shell pm path "$PKG" | head -1 | sed 's/^package://' | tr -d '\r')
        [ -n "$remote" ] || { echo "$PKG is not installed on $src"; exit 1; }
        echo "pulling $remote"
        adb -s "$src" pull "$remote" "$tmp/base.apk" >/dev/null
        apk=$tmp/base.apk
    fi
    # The APK carries the packs exactly as the build downloaded them: a bundled
    # build stores the .tar.bz2 raw, and Bergamot's files plain.
    mkdir -p "$tmp/packs" "$CACHE/asr" "$CACHE/voices" "$CACHE/bergamot"
    unzip -o -j "$apk" 'assets/models/*' 'assets/voices/*' 'assets/bergamot/*' -d "$tmp/packs" >/dev/null || true
    if ! ls "$tmp"/packs/*.tar.bz2 >/dev/null 2>&1; then
        echo "no bundled packs in $apk (a lite build); nothing to save"
        exit 1
    fi
    for f in "$tmp"/packs/*.tar.bz2; do
        case $(basename "$f") in
            kitten-* | vits-*) mv -f "$f" "$CACHE/voices/" ;;
            *) mv -f "$f" "$CACHE/asr/" ;;
        esac
    done
    for f in "$tmp"/packs/*; do
        [ -f "$f" ] || continue
        case $(basename "$f") in
            lexicon-en-us.txt) mv -f "$f" "$CACHE/voices/" ;;
            config.*.yml) continue ;;   # the build writes these itself
            *.tar.bz2) continue ;;
            *) mv -f "$f" "$CACHE/bergamot/" ;;
        esac
    done
    echo "saved into $CACHE"
    list
}

case ${1:-list} in
    list) list ;;
    verify) verify ;;
    save) shift; save "$@" ;;
    *) sed -n '2,15p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
