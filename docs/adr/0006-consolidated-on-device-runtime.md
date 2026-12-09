# On-device model runtimes

Bop uses Sherpa-ONNX and ONNX Runtime for speech recognition, and llama.cpp for generative GGUF tasks such as command labeling and transcript suggestions. The GGUF runtime is shared by CDM and cleanup and holds one generative model at a time to limit native binary duplication and peak memory. A single runtime is not appropriate for every model family: ONNX acoustic models and GGUF language models keep their specialized loaders. Laya decision-model support was removed when unresolved rights and provenance were found during the publication review.
