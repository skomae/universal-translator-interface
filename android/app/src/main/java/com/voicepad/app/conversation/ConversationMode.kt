package com.voicepad.app.conversation

/**
 * How conversation mode translates.
 *
 * - [UNIVERSAL]: anything anyone says is translated into English, whatever
 *   language it is; English itself is never translated.
 * - [PAIRED]: the locked two-language behaviour — English and the other
 *   person's language, each direction — tuned for Chinese.
 */
enum class ConversationMode(val label: String, val description: String) {
    UNIVERSAL("Universal", "Any language into English"),
    PAIRED("Paired", "English ⇄ 中文, fastest and best for Chinese"),
}
