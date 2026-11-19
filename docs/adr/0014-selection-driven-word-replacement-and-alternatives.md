# Selection-driven word replacement and alternative suggestions

Bop will provide real-time, on-device alternative word suggestions whenever a user highlights or selects text (1–3 words) in any text field.

1. **Selection Detection & Debouncing**: Selection updates received via `onUpdateSelection` are debounced by 100 milliseconds and processed on `Dispatchers.Default` to prevent UI jitter during text handle dragging.
2. **Multi-Source Candidate Pipeline**: Suggestions are ranked on-device across three sources:
   - A curated acoustic and phonetic confusion table for common speech recognition homophones and sound-alikes (e.g., *their/there*, *weather/whether*, *affect/effect*).
   - The on-device `VocabularyRepository` (personal terms and developer packs) for technical jargon and domain terms.
   - Android's native spellchecker for orthographic corrections.
3. **Replacement & Replace-All Semantics**: Tapping a candidate pill immediately commits the replacement to the active selection range via `InputConnection.commitText()`. Long-pressing a candidate pill triggers case-preserving, whole-word boundary (`\b`) replacement across the entire text field.
4. **Learning Flywheel**: Following a replacement, an ephemeral feedback action allows the user to persist the `(misheard -> replacement)` mapping into their personal dictionary so future dictations auto-correct the term.
5. **Targeted Micro-Redictation**: When text is selected and the user taps the microphone button, Bop enters an in-place micro-redictation mode (`"Replacing: '<word>'"`), replacing only the selected target upon speech completion.
