package com.voicepad.app.conversation

/**
 * How conversation mode translates.
 *
 * - [UNIVERSAL]: anything anyone says is translated into English, whatever
 *   language it is; English itself is never translated.
 * - [PAIRED]: the locked two-language behaviour — English and the other
 *   person's language, each direction — tuned for Chinese.
 * - [BUMP]: the same two-language rule, but the other person is on their own
 *   phone. Each phone listens to its own wearer, sends what they said, and
 *   speaks the other phone's turn in the wearer's language, in their own
 *   earphones. Pairing is a room code over a relay; nothing about the
 *   conversation leaves the two phones.
 */
enum class ConversationMode(val label: String, val description: String) {
    UNIVERSAL("Any → English", "Western languages and Chinese, all into English."),
    PAIRED("中文 ⇄ English", "Two-way. Each of you reads the other's language."),
    BUMP("Two phones", "One phone each, a room code to pair. Each of you hears the other in your own earphones."),
}
