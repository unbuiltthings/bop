package org.bop.dictation.models

object ModelCatalog {

    val MOONSHINE_TINY = ModelMetadata(
        id = "sherpa-onnx-moonshine-tiny-en-int8",
        name = "Moonshine Tiny (Int8)",
        architecture = ModelArchitecture.MOONSHINE,
        version = "2024-10-28",
        languages = listOf("English"),
        minRamMb = 1000,
        recommendedRamMb = 2000,
        downloadSizeMb = 65,
        ramUsageMb = 85,
        relativeSpeed = "Ultra Fast (~30ms)",
        description = "Supported Sherpa-ONNX speech model. The Bop registry is selective; browse Hugging Face for more compatible experimental speech models.",
        files = listOf(
            ModelFileInfo(
                filename = "preprocess.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-tiny-en-int8/resolve/main/preprocess.onnx",
                sizeBytes = 5_000_000L
            ),
            ModelFileInfo(
                filename = "encode.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-tiny-en-int8/resolve/main/encode.int8.onnx",
                sizeBytes = 32_000_000L
            ),
            ModelFileInfo(
                filename = "uncached_decode.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-tiny-en-int8/resolve/main/uncached_decode.int8.onnx",
                sizeBytes = 28_000_000L
            ),
            ModelFileInfo(
                filename = "tokens.txt",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-tiny-en-int8/resolve/main/tokens.txt",
                sizeBytes = 600_000L
            )
        )
    )

    val MOONSHINE_BASE = ModelMetadata(
        id = "sherpa-onnx-moonshine-base-en-int8",
        name = "Moonshine Base (Int8)",
        architecture = ModelArchitecture.MOONSHINE,
        version = "2024-10-28",
        languages = listOf("English"),
        minRamMb = 2500,
        recommendedRamMb = 4000,
        downloadSizeMb = 145,
        ramUsageMb = 175,
        relativeSpeed = "Fast (~70ms)",
        description = "Supported Sherpa-ONNX speech model. The Bop registry is selective; browse Hugging Face for more compatible experimental speech models.",
        files = listOf(
            ModelFileInfo(
                filename = "preprocess.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-base-en-int8/resolve/main/preprocess.onnx",
                sizeBytes = 5_000_000L
            ),
            ModelFileInfo(
                filename = "encode.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-base-en-int8/resolve/main/encode.int8.onnx",
                sizeBytes = 72_000_000L
            ),
            ModelFileInfo(
                filename = "uncached_decode.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-base-en-int8/resolve/main/uncached_decode.int8.onnx",
                sizeBytes = 68_000_000L
            ),
            ModelFileInfo(
                filename = "tokens.txt",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-base-en-int8/resolve/main/tokens.txt",
                sizeBytes = 600_000L
            )
        )
    )

    val WHISPER_BASE = ModelMetadata(
        id = "sherpa-onnx-whisper-base-int8",
        name = "Whisper Base (Int8)",
        architecture = ModelArchitecture.WHISPER,
        version = "v1.0",
        languages = listOf("English", "Spanish", "French", "German", "Hindi", "99+ Languages"),
        minRamMb = 3000,
        recommendedRamMb = 6000,
        downloadSizeMb = 145,
        ramUsageMb = 160,
        relativeSpeed = "Moderate (~180ms)",
        description = "Supported Sherpa-ONNX speech model. The Bop registry is selective; browse Hugging Face for more compatible experimental speech models.",
        files = listOf(
            ModelFileInfo(
                filename = "base-encoder.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/bb53ee204431c90d314c1cc08d28d23e5b7927cc/base-encoder.int8.onnx",
                sizeBytes = 45_000_000L,
                sha256 = "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11"
            ),
            ModelFileInfo(
                filename = "base-decoder.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/bb53ee204431c90d314c1cc08d28d23e5b7927cc/base-decoder.int8.onnx",
                sizeBytes = 95_000_000L,
                sha256 = "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d"
            ),
            ModelFileInfo(
                filename = "base-tokens.txt",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/bb53ee204431c90d314c1cc08d28d23e5b7927cc/base-tokens.txt",
                sizeBytes = 850_000L,
                sha256 = "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"
            )
        ),
        huggingFaceRepo = "csukuangfj/sherpa-onnx-whisper-base",
        revision = "bb53ee204431c90d314c1cc08d28d23e5b7927cc",
        license = "MIT (OpenAI Whisper weights; Sherpa-ONNX export repository has no declared license)"
    )

    val WHISPER_TINY = ModelMetadata(
        id = "sherpa-onnx-whisper-tiny-int8",
        name = "Whisper Tiny (Int8)",
        architecture = ModelArchitecture.WHISPER,
        version = "65176e2",
        languages = listOf("English", "Spanish", "French", "German", "Hindi", "99+ Languages"),
        minRamMb = 1500,
        recommendedRamMb = 3000,
        downloadSizeMb = 99,
        ramUsageMb = 135,
        relativeSpeed = "Fast",
        description = "Supported multilingual Whisper Tiny model in Sherpa-ONNX int8 format. A smaller recognition option for compatible devices.",
        files = listOf(
            ModelFileInfo("tiny-encoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/65176e2deb88badc814a94058666cadccc29b61c/tiny-encoder.int8.onnx", 12_937_772L, "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434"),
            ModelFileInfo("tiny-decoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/65176e2deb88badc814a94058666cadccc29b61c/tiny-decoder.int8.onnx", 89_855_401L, "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925"),
            ModelFileInfo("tiny-tokens.txt", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-tiny/resolve/65176e2deb88badc814a94058666cadccc29b61c/tiny-tokens.txt", 816_730L)
        ),
        huggingFaceRepo = "csukuangfj/sherpa-onnx-whisper-tiny",
        revision = "65176e2deb88badc814a94058666cadccc29b61c",
        license = "MIT (OpenAI Whisper weights; Sherpa-ONNX export repository has no declared license)"
    )

    val WHISPER_SMALL_EN = ModelMetadata(
        id = "sherpa-onnx-whisper-small-en-int8",
        name = "Whisper Small English (Int8)",
        architecture = ModelArchitecture.WHISPER,
        version = "d9533f6",
        languages = listOf("English"),
        minRamMb = 4000,
        recommendedRamMb = 6000,
        downloadSizeMb = 358,
        ramUsageMb = 500,
        relativeSpeed = "Moderate",
        description = "Supported English-only Whisper Small model in Sherpa-ONNX int8 format. Larger download and memory use than Whisper Base.",
        files = listOf(
            ModelFileInfo("small.en-encoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small.en/resolve/d9533f69affd85061aee349af7fea5cb2996dbbe/small.en-encoder.int8.onnx", 112_442_483L, "8bdac288f369aa94ee2194059238c465ed82ea9d47ee8fa4a8c0a891873e462f"),
            ModelFileInfo("small.en-decoder.int8.onnx", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small.en/resolve/d9533f69affd85061aee349af7fea5cb2996dbbe/small.en-decoder.int8.onnx", 262_223_042L, "710ccf890e10f3faa15f51ec346081a2723c9f3adb6e4da81c6573a5a6f877fb"),
            ModelFileInfo("small.en-tokens.txt", "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-small.en/resolve/d9533f69affd85061aee349af7fea5cb2996dbbe/small.en-tokens.txt", 835_554L)
        ),
        huggingFaceRepo = "csukuangfj/sherpa-onnx-whisper-small.en",
        revision = "d9533f69affd85061aee349af7fea5cb2996dbbe",
        license = "MIT (OpenAI Whisper weights; Sherpa-ONNX export repository has no declared license)"
    )

    val WHISPER_TURBO = ModelMetadata(
        id = "sherpa-onnx-whisper-turbo-int8",
        name = "Whisper Large-v3-Turbo (Int8)",
        architecture = ModelArchitecture.WHISPER,
        version = "v3",
        languages = listOf("English", "Spanish", "French", "German", "Hindi", "99+ Languages"),
        minRamMb = 6000,
        recommendedRamMb = 12000,
        downloadSizeMb = 820,
        ramUsageMb = 850,
        relativeSpeed = "Moderate (~400ms)",
        description = "Supported Sherpa-ONNX speech model. The Bop registry is selective; browse Hugging Face for more compatible experimental speech models.",
        files = listOf(
            ModelFileInfo(
                filename = "turbo-encoder.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/2ca6ff69fc878651b770880507669577ac41c2ff/turbo-encoder.int8.onnx",
                sizeBytes = 430_000_000L,
                sha256 = "b02dcdf54f348741e93fe732b67d933c8dcb6735655f710640143081db38878b"
            ),
            ModelFileInfo(
                filename = "turbo-decoder.int8.onnx",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/2ca6ff69fc878651b770880507669577ac41c2ff/turbo-decoder.int8.onnx",
                sizeBytes = 390_000_000L,
                sha256 = "20accd02388482eb3a46bd615631adfdc85e1eb2c7db9ea3f02a40ffe6b81547"
            ),
            ModelFileInfo(
                filename = "turbo-tokens.txt",
                downloadUrl = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-turbo/resolve/2ca6ff69fc878651b770880507669577ac41c2ff/turbo-tokens.txt",
                sizeBytes = 1_000_000L,
                sha256 = "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126"
            )
        ),
        huggingFaceRepo = "csukuangfj/sherpa-onnx-whisper-turbo",
        revision = "2ca6ff69fc878651b770880507669577ac41c2ff",
        license = "MIT (OpenAI Whisper weights; Sherpa-ONNX export repository has no declared license)"
    )

    // ── GGUF command model (ADR 0011 / ADR 0013) ──────────────────────────────
    /**
     * Qwen2.5-0.5B-Instruct quantised to Q4_K_M GGUF via llama.cpp.
     * Used as a constrained-decoding CDM: grammar constrains output to
     * `{"action":"<ID>","confidence":<0-1>}` so generative overhead is minimal.
     *
     * Download: 491,400,032 bytes. Generated action labels are uncalibrated and
     * must be presented for confirmation before an action executes.
     */
    val CDM_QWEN05B_Q4 = ModelMetadata(
        id = "bop-cdm-qwen2.5-0.5b-instruct-q4_k_m",
        name = "Qwen2.5-0.5B CDM (Q4)",
        architecture = ModelArchitecture.LIGHTWEIGHT_SLM,
        version = "2.5",
        languages = listOf("English"),
        minRamMb = 4000,
        recommendedRamMb = 6000,
        downloadSizeMb = 469,
        ramUsageMb = 640,
        relativeSpeed = "Background generation",
        description = "Supported Qwen2.5 GGUF CDM. Generates a constrained action label for explicit user confirmation; raw model output is not treated as calibrated confidence.",
        files = listOf(
            ModelFileInfo(
                filename = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
                downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                sizeBytes = 491_400_032L,
                sha256 = "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
            )
        ),
        purpose = ModelPurpose.VOICE_COMMANDS,
        ggufPromptFamily = GgufPromptFamily.QWEN2,
        huggingFaceRepo = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
        revision = "9217f5db79a29953eb74d5343926648285ec7e67",
        license = "Apache-2.0"
    )

    // ── Transcript cleanup SLM alternatives (ADR 0004 / ADR 0016) ────────────

    /**
     * Gemma-3-270M-IT quantised to Q4_0 GGUF. The transcript is inserted before
     * this model proposes optional cleanup or saved-vocabulary corrections.
     *
     * Download: 241,574,944 bytes. Must not block text insertion.
     */
    val CLEANUP_GEMMA270M_Q4 = ModelMetadata(
        id = "bop-cleanup-gemma-3-270m-q4",
        name = "Gemma 3 270M Cleanup (Q4)",
        architecture = ModelArchitecture.CLEANUP_SLM,
        version = "3.0",
        languages = listOf("English"),
        minRamMb = 4000,
        recommendedRamMb = 6000,
        downloadSizeMb = 231,
        ramUsageMb = 320,
        relativeSpeed = "Background generation",
        description = "Supported Gemma 3 270M GGUF cleanup model. Generates an optional review suggestion after the original transcript is inserted. Requires a 64-bit device.",
        files = listOf(
            ModelFileInfo(
                filename = "gemma-3-270m-it-Q4_0.gguf",
                downloadUrl = "https://huggingface.co/unsloth/gemma-3-270m-it-GGUF/resolve/c90975dbd40c0c7b275fefaae758c3415c906238/gemma-3-270m-it-Q4_0.gguf",
                sizeBytes = 241_574_944L,
                sha256 = "e479ea2962bdcdc7e6321b91148b9ac2f516f649e0921412561d4936aadef158"
            )
        ),
        purpose = ModelPurpose.TRANSCRIPT_CLEANUP,
        ggufPromptFamily = GgufPromptFamily.GEMMA3,
        huggingFaceRepo = "unsloth/gemma-3-270m-it-GGUF",
        revision = "c90975dbd40c0c7b275fefaae758c3415c906238",
        license = "Gemma Terms of Use"
    )

    val ALL_MODELS = listOf(
        MOONSHINE_TINY,
        MOONSHINE_BASE,
        WHISPER_BASE,
        WHISPER_TINY,
        WHISPER_SMALL_EN,
        WHISPER_TURBO
    )

    val ALL_DECISION_MODELS = listOf(
        CDM_QWEN05B_Q4
    )

    val ALL_CLEANUP_MODELS = listOf(
        CLEANUP_GEMMA270M_Q4
    )

    val ALL_DOWNLOADABLE_MODELS = ALL_MODELS + ALL_DECISION_MODELS + ALL_CLEANUP_MODELS

    fun findById(id: String): ModelMetadata? =
        ALL_DOWNLOADABLE_MODELS.find { it.id == id }
}
