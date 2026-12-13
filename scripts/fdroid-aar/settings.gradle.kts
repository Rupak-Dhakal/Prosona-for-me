// F-Droid from-source build only (scripts/fdroid-build-libs.sh): packages the natives built from third_party_src/
// into the two AARs app/build.gradle.kts already consumes. Not part of the app build; local development keeps using
// the vendored app/libs/*.aar.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
    // The app's catalog, so AGP and Kotlin stay on the versions pinned in Phase 1.
    versionCatalogs {
        create("libs") { from(files("../../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "prosona-fdroid-aar"
include(":sherpa-onnx", ":piper-phonemize")
