# Post-ASR cleanup and vocabulary suggestions

## Status

Accepted for implementation. Gemma 3 270M is wired through llama.cpp, but its cleanup quality, device latency, peak memory, and license obligations still require validation.

## Decision

Insert the speech recognizer's transcript before running any language-model inference. When an optional cleanup model is installed, it may propose removal of fillers, repeated words, and false starts, and may use saved vocabulary variants to suggest a canonical spelling. The suggestion replaces only the just-inserted transcript and only after the person accepts it. Do not describe the model's output as calibrated or apply it silently.

The model uses only the transcript and saved vocabulary terms supplied for that request. It must not use surrounding field contents. If the model is absent, incompatible, too slow, or produces no usable suggestion, leave the inserted text and existing vocabulary hints available.

## Consequences

- Keyboard insertion remains immediate and independent of model load or generation time.
- A shared GGUF runtime loads one generative model at a time for cleanup and voice-command decisions.
- Deterministic cleanup remains available in non-keyboard transcription flows.
- Gemma remains runnable but unvalidated until representative device and quality review is complete.

## Related decisions

- ADR 0003 — On-device vocabulary hints and packs
- ADR 0004 — Optional post-insertion transcript cleanup
- ADR 0006 — On-device model runtimes
- ADR 0007 — Deterministic voice commands before cleanup
- ADR 0011 — On-device voice-command decisions
- ADR 0017 — Curated Hugging Face model registry and experiments
