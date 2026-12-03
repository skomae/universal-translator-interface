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
    UNIVERSAL("Any → English", "Western languages and Chinese, all into English."),
    PAIRED("中文 ⇄ English", "Two-way. Each of you reads the other's language."),
}
