# Hybrid parsing and action confirmation

Bop keeps structural formatting deterministic and uses a decision model only to classify utterances that contain command candidates. When a neural model proposes a voice action, Bop presents a temporary action chip and waits for the person's confirmation; it does not treat a generated label or raw model score as calibrated authority. If model inference is unavailable, the deterministic fallback handles known commands and leaves ambiguous text as dictated prose.
