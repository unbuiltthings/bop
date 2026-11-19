# Streamlined floating capsule voice keyboard with Apple Liquid Glass design, adaptive capture, popover menu, and gesture scrubbing

The Bop voice keyboard adopts an Apple HIG-grounded **Liquid Glass** floating console architecture. The keyboard presents a 54dp floating stadium capsule console crafted from smoked frosted glass with a top-lit specular hairline gradient border, flanked by an interactive candidate strip and rendered over a transparent window layer to float directly above the app without visual nesting. Controls remain in strictly invariant positions across all session states—preserving user muscle memory—while secondary tools and model switching are consolidated into a native floating `PopupWindow` anchored above the keyboard without altering the IME window height.

Interim speech streams directly into the focused field as a native composing transcript (`setComposingText`) and commits via manual tap or optional relaxed neural VAD silence endpointing.

### Key Architectural & UX Capabilities

1. **Apple Liquid Glass Floating Stadium Console (~54dp)**:
   - *Material & Specular Hairline*: Smoked frosted glass (`Color(0xDC1A1D24)`) with physical top-lit refraction border (`Brush.verticalGradient(listOf(Color(0x60FFFFFF), Color(0x18FFFFFF), Color(0x06FFFFFF)))`) and soft elevation shadow (`8.dp`).
   - *Transparent Root Surface & Window*: Window background and Compose root surface are transparent, removing the rectangular bounding box so the pill floats cleanly above the wallpaper/underlying application.
   - *Micro-Tactile Spring Scale Physics*: Interactive chips and buttons feature spring-scale physics (`.glassPressable()`, scaling to 0.93f with `Spring.DampingRatioMediumBouncy`) for crisp haptic and visual responsiveness.
   - *Left Anchor*:
     - `[ EN ]` Language/Menu chip: Frosted glass capsule with subtle border; one-tap trigger opening the floating `PopupWindow` model menu.
     - `[ ⌨️ ]` Keyboard switcher: Circular glass button providing instant return to the system keyboard.
   - *Center Stage (Trackpad & Live State)*:
     - Invariant horizontal text reflecting live engine state: `"Speak now"` (idle), `"Listening…"` (recording with a clean pulsing red capture dot indicator), `"Paused"`, or `"Transcribing…"`.
     - Dual-purpose cursor trackpad: horizontal drag across the center scrubs the text cursor (`setSelection`) with fine tactile feedback.
   - *Right Anchor*:
     - `[ ⌫ ]` Backspace:
       - **Quick Tap**: Deletes single character (or cancels if recording).
       - **Light Hold**: Holding down the backspace key continuously deletes word by word (~200ms cadence) with granular tactile haptic ticks (`TextHandleMove`).
       - **Left Swipe Scrub**: Dragging left progressively scrubs words (1 word per 30dp) with live count display (`"Delete N words"`) in the center stage.
       - **Complete Swipe (Clear All)**: Dragging across the capsule past 135dp snaps into Clear All mode (`"Release to clear all"` in warning red with `DeleteSweep` icon) with heavy haptic confirmation (`LongPress`). Releasing clears all text in the focused field. Dragging back to origin safely cancels without deleting.
     - `( 🎙️ )` Circular Mic Action Button: Tactile 42dp circle with multi-layer breathing radial glow aura during active capture (`Color(0xFFFF3B30)` pulsing halo).
2. **Native Floating Popup Menu (`PopupWindow`)**:
   - Spawns as a detached Android `PopupWindow` floating above the stadium console rather than resizing the IME window.
   - Hosts secondary actions without crowding the primary thumb zone:
     - ⚙️ **Settings**: Instant jump to Bop dashboard.
     - 📋 **Show clipboard / Paste**: One-tap commit of system clipboard text.
     - ⏱ **Auto-commit on silence toggle**: Real-time switch between manual tap-to-stop and 2.5s hands-free silence endpointing.
     - 🌐 **Model & Language selector**: Installed on-device models with checkmarks indicating the active acoustic model, plus a link to the full catalog sheet.
     - Automatically dismisses on tap outside, back press, or IME hide/finish.
3. **Persistent AI Agent Quick-Phrases Strip**:
   - Compact horizontal lane sitting directly above the capsule pill with frosted glass chips (`Color(0x1CFFFFFF)` fill, `0.6dp` hairline border).
   - Instant 1-tap insertion of repetitive steer prompts (`"Yes"`, `"Let's do it"`, `"Proceed"`, `"Looks good"`, `"Commit and push"`).
   - Inline `[⭐ Save: <transcript>]` chip with vibrant amber star badge (`Color(0xFFFFD60A)`) persists recent utterances into on-device storage. Long-press removes any phrase.
4. **Native System Navigation Bar Dismissal**:
   - Relies on Android's native system navigation bar down chevron (`⌵`) without redundant duplicate down-arrow buttons inside the keyboard canvas.
5. **Tactile Haptic Feedback**:
   - Granular haptic ticks on capture toggle, backspace gesture scrub thresholds, and chip selections.
