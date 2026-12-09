# Third-party notices

Bop-authored code is licensed under the MIT License in [`LICENSE`](LICENSE). Third-party components and models remain under their own terms.

## Components included with or used by the app

- [`sherpa-onnx-1.13.8.aar`](android/app/libs/sherpa-onnx-1.13.8.aar) is from [k2-fsa/sherpa-onnx v1.13.8](https://github.com/k2-fsa/sherpa-onnx/tree/v1.13.8) and is licensed under Apache-2.0. A copy is at [`third_party/licenses/SHERPA-ONNX-APACHE-2.0.txt`](third_party/licenses/SHERPA-ONNX-APACHE-2.0.txt).
- The Sherpa-ONNX AAR includes ONNX Runtime native libraries (version 1.28.2), licensed under MIT. A copy is at [`third_party/licenses/ONNX-RUNTIME-MIT.txt`](third_party/licenses/ONNX-RUNTIME-MIT.txt).
- The app's Gradle dependencies include AndroidX and Google libraries, most under Apache-2.0, plus components under MIT and other licenses. Their versions are declared in [`android/gradle/libs.versions.toml`](android/gradle/libs.versions.toml) and resolved through Gradle. The Gradle dependency graph also includes `io.github.ljcamargo:llamacpp-kotlin:0.4.0`: its published Maven POM declares Apache-2.0 while its upstream repository identifies MIT. This mismatch remains unresolved; inspect the exact artifact and confirm its applicable terms before redistributing a built package.
- Optional Smart Reply uses Google ML Kit. It is governed by [Google's ML Kit Terms](https://developers.google.com/ml-kit/terms), not the MIT license. ML Kit may contact Google for model updates and send performance and utilization metrics. Message text and generated suggestions stay on-device. Bop's optional Accessibility service reads visible text in the active app to find recent messages; suggestions only fill the message field and never send it.

## Model terms and provenance

Model weights are separate works and are downloaded independently. Review the license and source terms shown for each model before use or redistribution. The Moonshine Tiny and Base repositories include the MIT license from Useful Sensors. Gemma is governed by [Google's Gemma Terms of Use](https://ai.google.dev/gemma/terms), and Qwen2.5 is Apache-2.0. All curated Whisper downloads are pinned to Hugging Face revisions; Base and Turbo were pinned to reviewed revisions and file hashes. OpenAI's Whisper weights are MIT, while the Sherpa-ONNX export repositories do not declare a license. The export provenance and redistribution rights still need confirmation before distributing those weights or an APK containing them.

SenseVoice, Laya, and IndicConformer are not supported by the current app because their rights or provenance remain unresolved. They are absent from the catalog and runtime. Files downloaded by older versions may remain on a device, but the current app does not identify or load them. The experimental Hugging Face search is user-review based: results are not curated or pre-cleared by Bop, and users must review each repository's license and terms before downloading.

This source release does not include an APK. Any future APK release must include a complete review of the resolved runtime dependency notices and the terms for any models it bundles.
