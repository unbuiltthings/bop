# Evaluate voice commands before transcript cleanup

Bop evaluates voice commands against the recognizer's original transcript before any cleanup model runs. Structural formatting remains deterministic. Neural CDM output can suggest an action, but generative output is not treated as calibrated and requires explicit confirmation before executing the action. This prevents cleanup from changing the text used to classify command intent.
