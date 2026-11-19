# On-device voice-command decisions

Bop uses on-device decision inference where available and a deterministic fallback otherwise. The Laya model can supply calibrated scores; generative GGUF CDMs return constrained action labels without calibrated confidence. A generative result is advisory and requires a visible confirmation chip before an action executes. Dictated prose remains the safe fallback when inference is unavailable or ambiguous.
