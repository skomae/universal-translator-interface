# Pins

Shared by the Android app (which leads) and the Windows app. Keep both in step.

## Conversation pins

A conversation is a note in `notes.json`. Pinning it sets two fields that were already in the schema:

| Field | Meaning |
|---|---|
| `pinned` | true while pinned |
| `pinnedAt` | epoch ms when pinned, null when not; pinned conversations list most recently pinned first |

`starred` / `starredAt` stay separate: a star means "keep this recording" (retention never deletes it).
Pinned conversations also keep their recording.

## Phrase pins

`pins.json`, beside `notes.json`: a JSON array, newest first, written whole and atomically
(`pins.json.tmp` then rename; the previous file is kept as `pins.json.bak` and read if the main one is corrupt).

```json
{
  "id": "uuid",
  "noteId": "the conversation's note id, or null",
  "turnIndex": 3,
  "original": "多少钱？",
  "language": "zh",
  "translation": "How much is it?",
  "target": "en",
  "romanization": "duō shǎo qián",
  "pinnedAt": 1765600000000
}
```

- A pin keeps its own copy of the text, so it outlives its conversation being deleted or trimmed.
- `turnIndex` is the turn's position among that conversation's blank-line-separated blocks; null if unknown.
- `translation` and `target` are null when there was no translation.
- `romanization` is pinyin (or other Latin letters) for whichever side is not in Latin letters,
  the original first: for an English turn translated into Chinese it is the pinyin of the translation.
- The same words are pinned once: two pins are the same when their (original, translation) match,
  case- and whitespace-insensitive, in either order. Pinning existing words is a no-op; toggling unpins them.
- Unknown fields are ignored when reading, so either app can add one.
- From history, where a turn carries no language codes, they are guessed from the script:
  kana → `ja`, Chinese characters → `zh`, mostly Latin → `en`, otherwise `und`.

## Pin browser

History has two tabs, Conversations and Pinned. Pinned lists phrases (newest first), then pinned
conversations. One search box filters both: it matches either side of a phrase, its pinyin, and pinyin
typed without tone marks or spaces ("nihao" finds "nǐ hǎo"). Tapping a phrase shows it full screen,
the non-English side large with its pinyin, with buttons to say either side and to open its conversation.
