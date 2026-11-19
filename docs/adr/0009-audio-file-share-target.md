# Audio file transcription via Android share target

Bop will declare an Android `ACTION_SEND` intent filter for audio MIME types, enabling people to share pre-recorded audio files and voice notes directly to Bop for local, on-device transcription. While Bop is primarily an interactive voice keyboard and floating overlay, transcribing recorded messages (such as WhatsApp voice notes or system recordings) is a frequent requirement. Processing these through the existing on-device speech engine allows users to transcribe external audio without sending data to third-party cloud services.
