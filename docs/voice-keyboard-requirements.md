# Voice keyboard requirements

These requirements describe Bop's Android voice keyboard. The separate floating mic is out of scope because it uses a different text-insertion path.

The first support baseline is Android API 26 and later, matching the project's current minimum SDK.

Functional requirements define which tasks and recovery paths the keyboard supports. Quality requirements define the conditions that make those tasks safe, trustworthy, accessible, and responsive. Keeping both makes it possible to check not only whether dictation works, but whether people can use and trust it in the contexts this keyboard serves.

## Functional requirements

- Dictation is available from the Bop keyboard when a speech model is ready and microphone permission is available.
- The person starts and stops dictation from the microphone control. Stopping begins transcription.
- A recording session starts while the keyboard is visible and continues if the display turns off. The notification provides Pause, Resume, Stop, and Cancel controls while the keyboard is hidden.
- Pausing stops microphone capture but preserves the captured audio. Resuming continues the same session; Stop transcribes it; Cancel discards it.
- If a system event interrupts capture, or the person dismisses the keyboard or switches apps, Bop pauses capture and preserves the partial recording. When the person returns, Bop offers Resume or Finish and transcribe. Cancel remains available from the notification.
- When transcription finishes while the original text field is unavailable, Bop keeps the transcript until the keyboard can safely insert it. If insertion is no longer possible, the existing clipboard fallback applies.
- For the first requirements baseline, the keyboard promises English dictation only. It does not forcibly disable models that can produce other languages.
- When transcription succeeds, Bop inserts the text at the current insertion point, replacing only a selected range. It does not replace the whole field.
- Bop preserves punctuation and capitalization from the speech model, cleans surrounding whitespace, and adds a separator space only when needed by the text around the insertion point.
- Insertion is immediate after transcription; a separate transcript review step is not part of the flow.
- After insertion, Bop may show up to three close vocabulary matches for a recognized name or specialized term. The person chooses whether to replace the matching word or phrase; Bop never silently changes the transcript.
- A person can add terms directly to their on-device personal vocabulary in Settings or save a term after accepting a vocabulary hint.
- Optional vocabulary packs are downloaded from Settings and cached on-device. The first pack covers developer technologies and software names, including multiword terms and known spelling variants. Packs can be manually refreshed or automatically refreshed weekly on Wi-Fi; automatic updates can be disabled.
- Vocabulary packs retain source and license information. Pack downloads and updates do not send captured audio or transcript text to their sources.
- The keyboard offers Undo for five seconds after transcript insertion. Undo restores any replaced selection and expires sooner if the person edits text, moves the insertion point, or changes fields.
- The person can cancel an active recording without closing the keyboard; cancellation discards the captured speech.
- When no usable text field is available, Bop copies the transcript and clearly tells the person it can be pasted. The transcript remains subject to Android's clipboard lifecycle; Bop does not add a timer or claim it can detect when the text is pasted.
- Bop does not start dictation when the host marks the field as a password field. It does not infer sensitive fields from app names or labels. A request not to personalize from field input is treated as a separate privacy signal, not as proof that a field is a password field.
- The keyboard supports delete and switching to another keyboard. Its action key follows the focused field's requested action (for example Search, Next, Done, or Send), and inserts a line break when no editor action applies.
- When the speech model or microphone permission is unavailable, the keyboard offers a direct route to the relevant Bop setup screen.
- Missing prerequisites, no-speech results, and recording or transcription failures receive plain-language feedback and the next useful action. Raw exception text is not shown.
- A recording session has visible ongoing notification controls and is started only while the keyboard is visible, consistent with Android microphone foreground-service restrictions.
- Recordings are encrypted temporary data stored on-device. They are deleted after transcription, cancellation, or 30 minutes in a paused/interrupted state.
- Recording has a safe maximum active duration, set after memory profiling. Paused time does not count. Reaching the limit stops capture and transcribes the recorded speech with clear feedback.
- A vocabulary pack can inform post-transcription hints for every currently supported speech model. Directly biasing recognition with vocabulary requires a compatible model; the current model catalog does not contain one.

## Quality requirements

- Captured speech, temporary recordings, personal vocabulary, and resulting transcript stay on the device. Network access is used to download speech models and optional vocabulary packs, never to upload speech or transcript text. See Android's [InputType reference](https://developer.android.com/reference/android/text/InputType) and [EditorInfo reference](https://developer.android.com/reference/android/view/inputmethod/EditorInfo#IME_FLAG_NO_PERSONALIZED_LEARNING) for the distinction between password input types and the no-personalized-learning request.
- When a transcript is copied, Bop marks the clipboard item sensitive so Android 13 and later can hide its visual preview. This is a display hint, not clipboard security; see Android's [clipboard guidance](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste) and [ClipDescription reference](https://developer.android.com/reference/android/content/ClipDescription#EXTRA_IS_SENSITIVE).
- Audio remains temporary, encrypted on-device data and is discarded after transcription, cancellation, or 30 minutes paused after an interruption or keyboard dismissal. Bop keeps only the short-lived Undo data needed to restore the previous text. The clipboard fallback is an explicit exception so the person can paste the transcript.
- A vocabulary hint is offered only when a saved term or variant is a close match. Current models do not expose word-level confidence or alternatives through Bop, so hints must not claim to reflect model confidence.
- Text remains legible when the system text size is increased. The keyboard may grow and reduce the app's visible area to preserve legibility.
- At 200% system text size, the layout remains usable and text is not clipped. Every icon action has a meaningful TalkBack label and at least a 48 dp touch target; recording and transcription state changes are announced accessibly.
- Dictation works offline once a speech model is installed.
- The keyboard adapts to phone portrait and landscape, tablets, and foldables using the available window space.
- Measure latency from Stop to visible inserted text, using a five-second utterance and a loaded model on the slowest supported device. Use the 95th percentile and set a numeric target after measuring a baseline.
- Measure recognition quality on representative English speech across accents and noisy environments, then set a numeric word-error-rate target from the baseline.

## Deferred until measurement

- Set the numeric latency target after measuring a baseline on the slowest supported device.
- Set the numeric word-error-rate target after evaluating representative English speech.
- Set the safe maximum recording duration after memory profiling.
- Evaluate post-transcription vocabulary matching against representative technical names, including false suggestions and missed variants.
- If a transducer speech model is added, evaluate sherpa-onnx hotword biasing separately before claiming that vocabulary packs improve raw recognition.
