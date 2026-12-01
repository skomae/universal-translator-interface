# VoicePad — manifesto

**The shortest path from a thought in your head to text you can use — in any
language, on any device, with nothing leaving the machine.**

VoicePad is not a recorder with a transcript attached. It is a capture tool:
you open it, you talk, and useful text is already there — searchable,
translatable, and impossible to lose.

---

## The problem we refuse to live with

Voice notes are where thoughts go to die. You record, you never listen again,
and the audio is a dead end: no text, no context, no search, no way to find the
one thing you said three weeks ago. The apps that do transcribe make you upload
your voice, wait, pay, or fight a settings screen before you can speak.

And the failure that hurts most is silent. You talk for twenty minutes into a
Bluetooth headset that was never connected, or a model crashed, or the OS killed
the app — and you find out afterwards, with nothing to show for it but a
recording of a quiet room.

Meanwhile the dictation we do have is deliberately crippled. System voice
keyboards time out, send your speech to a server, refuse to punctuate, or stop
listening the moment you think. They are built to be a footnote to a text field,
not a way to think out loud.

VoicePad exists to make all of that impossible.

### What it replaces

- **Voice-notes apps** that record audio you will never listen to again.
- **System dictation** that is cloud-tethered, time-limited and unable to keep
  up with you — and half-baked voice input methods bolted onto other apps.
- **Cloud transcription services** that turn your voice into an upload.
- **Translation apps** you have to open, type into, and hand across a table.

---

## The promise

**Ten commitments.** Each one is testable, and each one outranks any feature
below it.

1. **Opening the app is recording.** Zero taps before capture. The first word is
   never missed, because there is no window in which the app is "getting ready".
   Models download in the background; text catches up; the microphone does not
   wait.

2. **On-device by default. Offline is the normal case.** Speech recognition,
   voice detection and translation all run on the phone. The network is needed
   exactly once — the first model download — and never again: after setup,
   airplane mode, a subway, a foreign SIM or a dead hotspot change nothing. You
   are not dependent on the internet to think out loud, and your commute is
   where the app is most useful. "Nothing leaves this device" is a measured
   claim, not a slogan — the web build counts every byte it sends and alarms if
   a request carries a body while recording.

3. **Nothing is ever lost.** Audio is written to disk as it arrives, the note's
   transcription state is explicit (recording → pending → transcribing →
   done/failed), failed work is retried automatically and by hand, and a
   recording interrupted by a crash or a killed app is repaired on next launch.
   A model failure costs you time, never content.

4. **You always know what is being recorded.** The active microphone is visible,
   named, and chosen deliberately — built-in, wired, USB, Bluetooth — and if it
   disappears the app switches automatically to a working one and tells you it
   did, instead of recording silence. Level is visible while you speak. No session
   ends with "I thought it was on".

5. **Text arrives while you are still talking.** Silence is trimmed before it
   reaches the model, pauses split utterances, and each finished sentence is
   committed as its own bubble. You read what you said, in pieces, as you say
   the next thing — and every bubble keeps its revision history, so an edit
   never destroys the original.

6. **Meaning survives the language barrier.** Live translation of each finished
   utterance and the sentence in progress; romanisation and pinyin for scripts
   you can't read; who said what, labelled per speaker; a two-way conversation
   mode where each person reads their own language in text large enough to share
   a table. Near-real-time, on-device, with the phone as a private subtitle track
   when the other person shouldn't see the screen.

7. **One surface, deep engine.** One screen, one record button, one list of
   notes. Every capability — models, diarisation, translation, archive,
   compression — is available without being in the way. Settings exist for the
   exceptions; the default path needs none of them.

8. **Banish the keyboard.** Voice is not a second-class way to write. Everything
   you would otherwise type one-handed — notes, messages, documents, a memo to
   yourself on a train — should be sayable, transcribed, translated and put
   where it belongs, without a system voice keyboard that times out, uploads your
   speech or stops listening when you pause to think. The text must be able to
   leave the app too: the Linux build already types finished notes into whatever
   window is focused, and Android must be able to do the same over Bluetooth HID.
   If you have to reach for a keyboard to finish a thought, we have failed at the
   one job.

9. **Editing is teaching, not correcting.** Every note can be edited, and the
   original stays in its revision history. But an edit should also make the next
   take better: new words — names, jargon, place names, the way you actually
   talk — are offered to be saved into a personal vocabulary that feeds both
   recognition and the language model, so the app stops mishearing the same thing
   twice. VoicePad doesn't waste your time on the first pass, and it doesn't
   waste it again on the second.

10. **Native where it counts, not lowest-common-denominator everywhere.**
   Cross-platform is a promise about *your* device, not about identical
   screenshots. Android gets a foreground service, a live notification, an OLED
   theme and Bluetooth HID output; Linux gets a GTK 4 app that types into any
   window and a Flatpak that needs no OS layering; iOS gets launch-capture,
   widgets and system share; the web gets installability and offline-first
   caching. Each platform's audience gets the thing that platform is actually
   good at.

---

## Why it beats the alternatives

Same list everywhere — this is the comparison the product has to keep winning,
not one-time marketing.

| | Cloud voice-notes app | Subscription transcription | **VoicePad** |
| --- | --- | --- | --- |
| Text appears | after the upload finishes | after the upload finishes | **while you are still speaking** |
| Needs a connection | yes | yes | **only for the first model download** |
| Original words recoverable | if the upload succeeded | if you kept the audio | **always — audio plus every revision, on the device** |
| Wrong microphone | you find out afterwards | you find out afterwards | **detected, switched automatically, and told to you** |
| Several speakers | premium tier, if at all | minutes-based | **included, on-device, by voice or by channel** |
| Anything to re-record | often, when a take fails | often, when a take fails | **no — a failed take is repaired, not repeated** |
| Cost | monthly | per minute, monthly | **nothing to pay** |
| Where your voice goes | their servers | their servers | **nowhere** |

If a competitor ever matches a row, the answer is not to copy their cloud — it is
to widen the gap on the rows they structurally can't match: offline, real-time,
free, and yours.

---

## The bar

A feature is done when:

- **Capture test:** cold launch → audio being recorded, no interaction.
- **Crash test:** kill the process mid-sentence → the audio is recovered and
  transcribed with no user action.
- **Mic test:** unplug or disconnect the selected input mid-recording → the app
  visibly notices, switches to a working mic, and says so.
- **Offline test:** airplane mode → record, transcribe, translate (with packs
  installed), search, play, export. Everything but the first download works.
- **Wrong-language test:** speech in a language the selected model doesn't
  understand → the app says so and offers the model that does.
- **Re-record test:** a failed or interrupted take is recovered — nothing you
  said has to be said twice.
- **Edit test:** change a word in a note → the original stays in history, and the
  new word is offered to be saved for next time.
- **One-hand test:** the whole capture-and-read loop works with a thumb.
- **Silence test:** no fabricated text on quiet stretches, ever.

If a change makes any of these worse, it does not ship, however good it looks.

---

## Where the project stands

| Surface | Branch | State |
| --- | --- | --- |
| **Android** | `main` | Shipped: eight on-device models in three families plus two auto-routing modes, Silero VAD split/trim, live and auto translation, conversation mode with speaker diarisation (1-mic voiceprint or multi-channel), archive/compression, revisions, full-text search, mic picker with automatic failover, OLED theme, live notification. |
| **Linux (GTK 4)** | `main` | Shipped: same capture-first flow and sherpa-onnx models, VAD split/trim, live preview, auto-split, crash-safe notes, Opus compression, and dictation into any window through GNOME's RemoteDesktop portal; Flatpak for Fedora Atomic. No translation, conversation mode or speaker labels (no ML Kit on Linux). |
| **iOS** | `ios/android-parity` (not merged) | Same capture-first behaviour and model set via FluidAudio/WhisperKit, translation, pinyin, dictionary/word breakdown, widget, background recording. |
| **Web (PWA)** | `feat/web-demo` | Live at <https://voicepad.fr1.x0t.cc>: record, live text, split, notes, pin/search, JSON export, installable, offline, measured "0 B sent". Translation deliberately absent. |
| **Even G1 glasses** | `feat/g1-glasses` | Conversation mode rendered as a 5×40 private subtitle track; vendored Basis BLE protocol with fixes. |
| **Keyboard output + LLM rewrite** | `claude/android-keyboard-llm` | Plan only: Bluetooth HID typing into any host, optional on-device LLM presets. |
| **Offline first-run / model folder** | `claude/model-preload` | Plan/branch: pre-download models on first run, copy models to a user folder so reinstalls don't re-download. |
| **Personal vocabulary** | — | Not started. Today an edit fixes one note; nothing yet offers to teach the recogniser the word. |

---

## Priorities

Ordered. The P0 list is the project; everything below it is what happens when
P0 is solid.

### P0 — the promises we can currently break

1. **Durability everywhere.** Android has crash repair; the web build doesn't
   (OPFS streaming with torn-header recovery is still open), and background-tab
   recording stops when the tab is suspended. A capture tool that loses a
   session is not a capture tool.
2. **Microphone truth.** Make the "which mic is live" indicator unmissable on
   every surface, and add an active check that the input is producing signal —
   warn before the session is wasted, not after.
3. **Translation where it is missing.** On the web, Bergamot worked on desktop
   but killed iOS dictation by taking the page's WASM memory, so it needs a
   model-swap / release design before it returns. On Linux there is no ML Kit at
   all — which makes it the easiest place to prove offline translation, since
   desktop memory is not the constraint. Until then both builds are honestly
   single-language.
4. **Merge iOS to `main`.** Two shipping apps in the same repository, one of
   them stranded on a branch, is a maintenance debt that grows every week.

### P1 — the reasons to choose VoicePad over a recorder

5. **Dictation into anything:** Bluetooth HID keyboard output so a note can be
   typed into a laptop, tablet or another phone with no cable, no account and no
   copy-paste — the concrete form of "banish the keyboard".
6. **Personal vocabulary:** words you edit in are offered to be saved, and saved
   words feed both the recogniser and the LLM. Not built yet; it is the difference
   between an app that transcribes you and an app that learns you.
7. **On-device LLM pre-filter:** cleanup, punctuation, casing and style presets
   (keep as-is, clean up, formal, friendly, bullets) running on the phone between
   transcript and output. Planned in the keyboard branch; must stay optional and
   must never touch the audio.
8. **Meetings and the moments you can't miss:** long-form sessions, speaker
   labels, pause-tolerant splitting, and export that survives a call with a
   doctor, a lecture, or a hands-free workshop.
9. **Glasses as a subtitle track:** private, glanceable translation for the
   wearer while the phone faces the other person.
10. **Web parity where it is cheap:** speaker labels and translation once the
   model-swap design exists; archive/compression when notes grow.

### P2 — leverage, not obligation

11. Bundled/preloaded models and a user model folder so first run needs no
    network at all.
12. Cross-platform word breakdown / dictionary (iOS has it; it is a
    differentiator for language learners).
13. Share-sheet and automation surface: a note should be one gesture from
    anywhere.

---

## How we describe it

One source of truth for store listings, the intro bubble and the README. If a
claim isn't here, it doesn't go in the copy.

**One line:** Talk. It's text, translated, and it never leaves your phone.

**Store bullets:**

- **Open it and speak** — recording starts before you touch anything.
- **Works with no signal** — the models live on your phone; the internet is
  needed once, then never again. Subways, flights and foreign SIMs included.
- **Never lose a note** — every recording is saved as it happens and repaired
  after a crash; failed transcription retries itself.
- **You always know which mic is live** — and the app warns you before a
  dead headset eats a session.
- **Translate as you talk** — live two-way conversation mode, on-device, with
  the phone laid flat between you.
- **Dictate into anything** — send the text to your laptop or another device as
  keystrokes, instead of fighting a system voice keyboard.
- **Never type again** — notes, messages and memos, said once, edited never.
- **Learns your words** — fix a name or a piece of jargon once and the app offers
  to remember it.
- **Multi-speaker, included** — who said what, on-device, no per-minute tier.
- **Free, and no account** — no subscription, no upload, no analytics on your
  voice.
- **Private by construction** — the audio and the transcript never leave the
  phone.

**Never say:** "AI-powered" as the selling point, "100% accurate", "human-level
transcription", or anything that implies a server round trip is part of normal
use. Say *on-device*, *offline*, *nothing leaves your phone* — and mean it.

---

## Non-goals

- **No account, no sign-in, no cloud requirement.** Sync may come later as an
  opt-in extra; it will never be the price of admission.
- **No audio upload by default.** Not for transcription, not for "quality", not
  for analytics.
- **No setup wall.** A first-run wizard that stands between the user and the
  record button is a bug.
- **No feature that adds a tap before capture.**
- **No lowest-common-denominator UI.** Sharing behaviour, not pixels.
- **No subscription on capture or on your own notes.**
- **No benchmark-chasing.** Transcript accuracy matters only as far as it makes
  real rooms, accents and languages usable.

---

## How we keep ourselves honest

- **Taps before capture: 0.** If it isn't 0, the release is broken.
- **Notes lost: 0.** Any report of a lost session is a P0, regardless of cause.
- **Wrong-mic sessions: 0 unnoticed.** The app must always know and say what it
  is hearing.
- **Translation lag: ≤ one pause.** A finished sentence is translated before the
  next one finishes.
- **Network calls after setup: 0.** Once the models are on the device, capture,
  transcription, translation and reading notes work with no connection at all.
- **Bytes leaving the device while recording: 0.**

Every roadmap argument gets settled against the ten commitments above, in
order. Simplicity is not a style preference here — it is the product.
