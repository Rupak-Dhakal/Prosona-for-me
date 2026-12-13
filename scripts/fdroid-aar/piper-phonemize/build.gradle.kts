// com.github.csukuangfj.piper.phonemize 1.6.1: upstream's Kotlin API + our arm64-v8a natives. Unlike upstream's AAR
// there is no espeak-ng-data asset: Prosona installs it from each imported Piper voice package.
plugins {
    alias(libs.plugins.android.library)
}

val thirdPartySrc: String = providers.gradleProperty("prosona.thirdPartySrc").get()
val jniStage: String = providers.gradleProperty("prosona.jniStage").get()

android {
    namespace = "com.github.csukuangfj.piper.phonemize"
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        minSdk = 21
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.named("main") {
        kotlin.directories.add("$thirdPartySrc/piper-phonemize/kotlin-api")
        jniLibs.directories.add("$jniStage/piper-phonemize")
    }
}
