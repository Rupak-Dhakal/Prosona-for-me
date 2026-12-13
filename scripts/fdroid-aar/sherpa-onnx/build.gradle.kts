// com.k2fsa.sherpa.onnx 2.0.3: the Kotlin API exactly as upstream's own AAR project selects it
// (android/SherpaOnnxAar/sherpa_onnx/src/main/java, symlinks into sherpa-onnx/kotlin-api) + our arm64-v8a natives.
plugins {
    alias(libs.plugins.android.library)
}

val thirdPartySrc: String = providers.gradleProperty("prosona.thirdPartySrc").get()
val jniStage: String = providers.gradleProperty("prosona.jniStage").get()

android {
    namespace = "com.k2fsa.sherpa.onnx"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        // As the vendored AAR declares; the natives themselves target the app's minSdk (26).
        minSdk = 21
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.named("main") {
        kotlin.directories.add("$thirdPartySrc/sherpa-onnx/android/SherpaOnnxAar/sherpa_onnx/src/main/java")
        jniLibs.directories.add("$jniStage/sherpa-onnx")
    }
}
