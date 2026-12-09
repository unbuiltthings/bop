# Bop

Bop is an Android voice keyboard. Speak into any text field and Bop transcribes on the device using a speech model you choose.

## Download

Grab the latest signed APK from [GitHub Releases](https://github.com/unbuiltthings/bop/releases/latest) and open it on your Android device to install.

## Features

- Android input method with dictation and text insertion
- On-device speech recognition, with downloadable model choices
- Optional floating microphone and accessibility-based text insertion
- Voice commands, vocabulary hints, transcript cleanup, and audio-file transcription
- Optional APK updates for direct distribution

## Build

Requirements: JDK 17 and Android SDK 36. Set `ANDROID_HOME` or create an untracked `android/local.properties` with your SDK path.

```bash
cd android
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

The debug APK is written to `android/app/build/outputs/apk/debug/app-debug.apk`.

## Releases

Pushing a `v*` tag builds, tests, signs, and publishes an APK through GitHub Actions. See [Releasing Bop](docs/releasing.md) for the pipeline and the required signing secrets.

## Set up Bop

Install the APK, open Bop, grant microphone access, and follow the setup card to enable the Bop keyboard in Android settings. Download and activate a speech model before dictating. The floating microphone and accessibility integration are optional and require separate Android permissions.

## Models and privacy

Speech recognition and language-model inference run on the device. Bop can contact Hugging Face to search for and download models, and can contact the configured update feed for APK updates. Model weights are downloaded separately and may have their own terms; check each model card and license before using or redistributing a model. See [the model registry](model-registry.md) for the current catalog and support notes.

## Project details

- Application ID: `org.bop.dictation`
- Main application: `BopApplication`
- Voice keyboard: `BopVoiceImeService`
- Release properties: `bop.versionCode`, `bop.versionName`, `bop.updateManifestUrl`
- Signing environment variables: `BOP_KEYSTORE_PATH`, `BOP_KEYSTORE_PASSWORD`, `BOP_KEY_ALIAS`, `BOP_KEY_PASSWORD`

OTA updates are configured per build. See [APK updates](docs/ota-updates.md) for setup and release instructions. Never commit signing keys or passwords.

## License

Bop's original source code is licensed under the MIT License; see [LICENSE](LICENSE). Third-party libraries, bundled binaries, and downloaded models are governed by their own licenses; see [third-party notices](THIRD_PARTY_NOTICES.md).
