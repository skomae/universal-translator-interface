package com.voicepad.app.llm

/**
 * Small on-device instruction-following models for the text transformer.
 * All run as Q4_K_M GGUF via llama.cpp. [downloadSizeMb] is the real size of
 * the Q4_K_M file; [inferenceRamGb] is an approximate peak-RAM budget (weights
 * + KV cache + activations) used only for device guidance.
 */
enum class LlmChoice(
    val displayName: String,
    val shortName: String,
    val fileName: String,
    val downloadUrl: String,
    val downloadSizeMb: Int,
    val inferenceRamGb: Double,
    /** One-line plain-English note for the picker: what it's for, when to pick it. */
    val explainer: String,
    /** True for models that would otherwise spend the whole reply thinking. */
    val noThinking: Boolean = false,
) {
    /**
     * Liquid AI's edge-first hybrid: 16 layers, 32k context, under 1 GB of RAM,
     * no thinking mode to wait for. Strong instruction following for its size,
     * which is what a rewrite needs.
     */
    LFM2_5_1_2B(
        "LFM2.5 1.2B Instruct",
        "LFM2.5 1.2B",
        "LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
        "https://huggingface.co/LiquidAI/LFM2.5-1.2B-Instruct-GGUF/resolve/main/LFM2.5-1.2B-Instruct-Q4_K_M.gguf",
        731,
        1.0,
        "A fast hybrid that follows rewrite instructions well, with no thinking wait.",
    ),
    QWEN_0_5B(
        "Qwen2.5 0.5B Instruct",
        "Qwen 0.5B",
        "qwen2.5-0.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        469,
        0.6,
        "Smallest and fastest — for quick clean-ups on any phone.",
    ),
    GEMMA_3_1B(
        "Gemma 3 1B it",
        "Gemma 1B",
        "gemma-3-1b-it-Q4_K_M.gguf",
        "https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
        769,
        0.9,
        "A middle size with better rewriting quality than the 0.5B.",
    ),
    QWEN_1_5B(
        "Qwen2.5 1.5B Instruct",
        "Qwen 1.5B",
        "qwen2.5-1.5b-instruct-q4_k_m.gguf",
        "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        1066,
        1.2,
        "The most accurate; the biggest download.",
    ),
    /** Qwen3.5's small tier: multilingual, Apache 2.0, thinks by default so the engine closes it. */
    QWEN3_5_0_8B(
        "Qwen3.5 0.8B Instruct",
        "Qwen3.5 0.8B",
        "Qwen3.5-0.8B-Q4_K_M.gguf",
        "https://huggingface.co/PalatineVision/Qwen3.5-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
        533,
        0.8,
        "The newest small model: multilingual, and quick once thinking is off.",
        noThinking = true,
    ),
    QWEN3_5_2B(
        "Qwen3.5 2B Instruct",
        "Qwen3.5 2B",
        "Qwen3.5-2B-Q4_K_M.gguf",
        "https://huggingface.co/PalatineVision/Qwen3.5-GGUF/resolve/main/Qwen3.5-2B-Q4_K_M.gguf",
        1280,
        1.6,
        "Qwen3.5's larger tier: better rewrites than the 0.8B, more RAM.",
        noThinking = true,
    );

    val approximateSize: String get() = "~$downloadSizeMb MB download"
}
