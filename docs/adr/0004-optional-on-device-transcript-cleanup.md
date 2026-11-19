# Optional post-insertion transcript cleanup

Bop inserts the speech recognizer's text immediately, then may use an on-device language model to suggest removing fillers, repeated words, false starts, or applying a saved-vocabulary spelling. The model never silently replaces text: a person reviews and accepts a suggestion. When the model is unavailable, deterministic cleanup remains available to flows that use it; model inference must not delay insertion.
