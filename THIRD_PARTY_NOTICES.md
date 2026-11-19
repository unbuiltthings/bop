# Third-party notices

Bop is licensed under the MIT License in [`LICENSE`](LICENSE). The following files and assets bundled with the Android app have separate licenses:

- [`sherpa-onnx-1.13.8.aar`](android/app/libs/sherpa-onnx-1.13.8.aar) is from [k2-fsa/sherpa-onnx v1.13.8](https://github.com/k2-fsa/sherpa-onnx/tree/v1.13.8) and is licensed under Apache-2.0. A copy of that license is at [`third_party/licenses/SHERPA-ONNX-APACHE-2.0.txt`](third_party/licenses/SHERPA-ONNX-APACHE-2.0.txt).
- The AAR includes ONNX Runtime native libraries. Sherpa-ONNX v1.13.8 uses ONNX Runtime 1.28.2; its MIT license is at [`third_party/licenses/ONNX-RUNTIME-MIT.txt`](third_party/licenses/ONNX-RUNTIME-MIT.txt).

The app also resolves libraries declared in [`android/gradle/libs.versions.toml`](android/gradle/libs.versions.toml). Their licenses and any transitive dependency notices should be reviewed before redistributing an APK. Model weights downloaded by the app are separate works; check the license and terms for each model before use or redistribution.
