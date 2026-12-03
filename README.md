# Universal Translator Interface

Two-way live speech translation, on the phone: open the app and it is already
listening; each utterance is transcribed on-device, translated into the other
language, shown in big text for face-to-face conversation, read aloud, and
mirrored to Even Realities G1 glasses. Chinese is shown with pinyin over each
character, so a reader who cannot read Mandarin can still follow it and learn
the sounds.

- [`android/`](android/README.md) — the Android app (`applicationId`
  `com.universaltranslator.app`; sherpa-onnx speech models, ML Kit translation,
  G1 glasses).
- `web/`, `linux/` and `docs/` are the upstream VoicePad sources this fork was
  made from; they are not part of Universal and have not been changed.
- [`MANIFESTO.md`](MANIFESTO.md) — the upstream product's commitments.
