plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The update feed is configured per build:
//   ./gradlew assembleRelease -Pbop.updateManifestUrl=https://example.com/bop/manifest.json
// When unset, the in-app updater shows a "not configured" state instead of calling the network.
val updateManifestUrl: String = providers.gradleProperty("bop.updateManifestUrl")
    .orNull
    ?.trim()
    .orEmpty()
val escapedUpdateManifestUrl = updateManifestUrl.replace("\\", "\\\\").replace("\"", "\\\"")
val releaseKeystorePath = System.getenv("BOP_KEYSTORE_PATH")

// CI can derive the build number from a tag instead of editing this file per release.
val versionCodeOverride = providers.gradleProperty("bop.versionCode").orNull?.toIntOrNull()
val versionNameOverride = providers.gradleProperty("bop.versionName").orNull?.trim()


android {
    namespace = "org.bop.dictation"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.bop.dictation"
        minSdk = 26
        targetSdk = 35
        versionCode = versionCodeOverride ?: 5
        versionName = versionNameOverride ?: "0.2.3"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters.addAll(listOf("arm64-v8a", "armeabi-v7a", "x86_64"))
        }

        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$escapedUpdateManifestUrl\"")
    }

    signingConfigs {
        if (!releaseKeystorePath.isNullOrBlank()) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("BOP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("BOP_KEY_ALIAS")
                keyPassword = System.getenv("BOP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        jvmToolchain(17)
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }

    // sherpa-onnx and ONNX Runtime expose the same native library. Keep one copy in the APK;
    // sherpa-onnx 1.13.8 bundles ONNX Runtime 1.28.x, matching the Java API dependency above.
    packaging {
        jniLibs {
            pickFirsts += "**/libonnxruntime.so"
        }
    }
}

dependencies {
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.activity.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.work.runtime.ktx)
    implementation(libs.mlkit.smart.reply)
    implementation(libs.onnxruntime.android)
    implementation(libs.llamacpp.android)
    implementation(files("libs/sherpa-onnx-1.13.8.aar"))

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.truth)
    testImplementation(libs.coroutines.test)
}
