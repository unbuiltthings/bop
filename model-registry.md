# Bop Model Registry

This is the current registry snapshot. The app stores the curated entries in [`ModelCatalog.kt`](android/app/src/main/java/org/bop/dictation/models/ModelCatalog.kt). Hugging Face search in Bop is an experimental lane: language tasks accept public GGUF repositories whose architecture is `qwen2` or `gemma3`; speech accepts public Sherpa-ONNX Whisper exports with a compatible encoder, decoder, and token file.

## Support states

| State | Meaning |
|---|---|
| **Experimental** | Runtime-compatible community model. Quality, license, memory, and latency have not been reviewed. |
| **Runnable** | Bop has an inference path for this model and its files are pinned and downloadable. Quality and device performance are not yet validated. |
| **Validated** | Runtime, license, output quality, memory use, and performance have been reviewed for the intended devices. No model is currently marked validated. |

## Voice command models

| Model | Runtime | Download | State | Behavior |
|---|---|---:|---|---|
| Qwen2.5-0.5B Instruct (Q4_K_M) | llama.cpp / GGUF | 469 MiB | Runnable | Constrained action-label generation. Model output is not calibrated; proposed actions require confirmation in the keyboard. |

The old DistilBERT catalog entry linked an SST-2 sentiment checkpoint rather than a Bop command classifier. It is no longer offered as a downloadable decision model.

## Transcript cleanup models

| Model | Runtime | Download | State | Behavior |
|---|---|---:|---|---|
| Gemma 3 270M Instruct (Q4_0) | llama.cpp / GGUF | 231 MiB | Runnable | After the transcript is inserted, proposes a whole-transcript cleanup for disfluencies or saved-vocabulary variants. The person chooses whether to apply it. |

Raw ASR text is inserted first. Deterministic cleanup remains available for paths without the language model. The GGUF runtime is shared and loads one generative model at a time to limit memory use.

## Speech-to-text selection

The speech catalog is a curated subset of compatible Sherpa-ONNX models, not an exhaustive STT listing. It currently offers:

- Moonshine Tiny and Base
- Whisper Tiny, Base, Small English, and Large-v3 Turbo

SenseVoice, IndicConformer, and Laya are not supported by the current app. They are absent from its catalog and runtime. Old downloaded files may remain on a device, but Bop does not identify or load them. People can search Hugging Face for compatible Sherpa-ONNX Whisper exports and install them as experiments. Bop checks for the Whisper encoder, decoder, and token files, pins the Hub revision, and uses Sherpa-ONNX for inference. Other speech architectures and arbitrary Transformers checkpoints still need an appropriate Bop runtime adapter and file layout.

## Hugging Face search boundaries

Search results are limited to compatible public model repositories. Language results use GGUF files with Qwen 2 or Gemma 3 architecture and a selected single-file quantization. Speech results use tagged Sherpa-ONNX Whisper repositories with a compatible encoder, decoder, and tokens file set. Results are pinned to a Hub revision and use file SHA-256 when Hugging Face provides one. Gated repositories, split language-model GGUFs, unsupported architectures, and incompatible speech layouts are excluded.

Experimental status is not a license approval or a quality claim. The model card and license must be reviewed before treating an experiment as a curated runnable entry. Hugging Face search is user-review based; results are not approved or pre-cleared by Bop. Whisper Base and Turbo downloads are pinned to reviewed revisions and verified with file hashes, but their Sherpa-ONNX export repositories do not declare a license, so Bop does not redistribute their weights. `VALIDATED` remains unused until device measurements and task-quality review are recorded.

## Implementation map

| Capability | Implementation |
|---|---|
| Sherpa-ONNX speech recognition | `SpeechEngine` |
| GGUF generation for CDM and cleanup | `GgufInferenceRuntime` using `llamacpp-kotlin` |
| Deterministic cleanup and model suggestions | `TranscriptCleanupEngine` |
| Hugging Face search and metadata checks | `HuggingFaceModelRepository` |
| User-selected experiment persistence | `ExperimentalModelStore` |
| Downloads and SHA-256 verification | `ModelDownloader` |

## Validation still needed

- Measure Qwen and Gemma load time, generation latency, peak memory, and thermal behavior on representative 64-bit mid-range and flagship phones.
- Evaluate CDM intent quality on representative voice commands and dictated prose. Keep confirmation required until a calibrated command model is validated.
- Evaluate cleanup precision against a transcript corpus, including names, vocabulary variants, negation, and false starts.
- Review model and runtime license obligations before release.
- Test Hugging Face experiments against gated, large, missing-license, malformed, split-file, and unsupported-architecture repositories.
- Measure Whisper Tiny and Small performance on target devices.
