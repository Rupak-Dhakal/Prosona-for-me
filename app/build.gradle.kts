// AGP 9 compiles Kotlin itself (built-in Kotlin); the KGP version is pinned by the root build.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Release signing is driven only by the GitHub release workflow's four RELEASE_* env vars. With any of them unset or
// blank (F-Droid, local builds) the release stays unsigned and Gradle writes app-release-unsigned.apk exactly as before.
val releaseSigningEnv: Map<String, String> =
    listOf("RELEASE_KEYSTORE_FILE", "RELEASE_KEYSTORE_PASSWORD", "RELEASE_KEY_ALIAS", "RELEASE_KEY_PASSWORD")
        .associateWith { System.getenv(it).orEmpty() }
val signRelease: Boolean = releaseSigningEnv.values.all { it.isNotBlank() }

// Release QA (docs/qa/release-qa.md): `-PreleaseQa` runs only app.dinle.qa.*, on the JVM or on an emulator. Without it those
// tests are compiled (so they cannot rot) but never run: they report product findings, not build health.
val releaseQa: Boolean = providers.gradleProperty("releaseQa").isPresent
val releaseQaDir: Provider<Directory> = layout.buildDirectory.dir("release-qa")

android {
    namespace = "app.dinle"
    // PLAN A13 says 36; the pinned (latest stable) AndroidX/Compose AARs require compiling against 37.1.
    // compileSdk only widens the API surface at build time; targetSdk stays 36, so runtime behavior is unchanged.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        // v1.5.4 rebrand: the installed app is Prosona (app.prosona). The Kotlin namespace above stays app.dinle, so
        // R, BuildConfig, packages and the relative component names in the manifest do not move.
        applicationId = "app.prosona"
        minSdk = 26
        targetSdk = 36
        versionCode = 17
        versionName = "1.7.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments[if (releaseQa) "package" else "notPackage"] = "app.dinle.qa"
        ndk { abiFilters += "arm64-v8a" }
    }

    // One set of Compose checks, run by Robolectric (src/test) and by the emulator (src/androidTest).
    sourceSets {
        getByName("test") { kotlin.directories.add("src/sharedTest/java") }
        getByName("androidTest") { kotlin.directories.add("src/sharedTest/java") }
    }

    signingConfigs {
        if (signRelease) {
            create("release") {
                storeFile = file(releaseSigningEnv.getValue("RELEASE_KEYSTORE_FILE"))
                storePassword = releaseSigningEnv.getValue("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = releaseSigningEnv.getValue("RELEASE_KEY_ALIAS")
                keyPassword = releaseSigningEnv.getValue("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            // Installs as app.prosona.debug next to the release / F-Droid app.prosona: a separate package, so the two
            // never clash over signatures or data. The launcher label "Prosona Debug" comes from src/debug/res.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            // x86_64 only for the debug emulator (PLAN A13); merged with defaultConfig's filter.
            ndk { abiFilters += "x86_64" }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signRelease) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true // VoiceTestPanel is debug-only
    }

    packaging {
        jniLibs {
            // sherpa's C/C++ API wrappers; the Kotlin API only loads libsherpa-onnx-jni.so (+ onnxruntime).
            excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
        }
    }

    androidResources {
        // piper-phonemize bundles espeak-ng-data as assets; we use the copy from the imported Piper package instead.
        ignoreAssetsPatterns += "<dir>espeak-ng-data"
    }

    testOptions {
        // PlaybackEngine logs through android.util.Log; JVM unit tests get the no-op stubs.
        unitTests.isReturnDefaultValues = true
        // Robolectric needs the merged resources; every other JVM test keeps the plain stubs.
        unitTests.isIncludeAndroidResources = releaseQa
        unitTests.all { test ->
            if (releaseQa) {
                test.filter.includeTestsMatching("app.dinle.qa.*")
                test.maxHeapSize = "3g"
                test.systemProperty("releaseQa.out", releaseQaDir.get().asFile.path)
                listOf("releaseQa.probes", "releaseQa.langs").forEach { key ->
                    providers.gradleProperty(key).orNull?.let { test.systemProperty(key, it) }
                }
                test.outputs.upToDateWhen { false }
            } else {
                test.filter.excludeTestsMatching("app.dinle.qa.*")
            }
        }
    }

    // v1.5.2 (IzzyOnDroid / F-Droid): no Google-encrypted dependency metadata block in the APK signing block or the
    // bundle; it is unreadable to anyone but Google Play and the reproducible-build checks flag it.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    // Play: keep all UI languages in the base APK; a language split would leave the in-app picker without their strings.
    bundle {
        language { enableSplit = false }
    }

    lint {
        // Turkish-I safety: an implicit-locale case conversion is a bug, not a style issue.
        error += "DefaultLocale"
        warningsAsErrors = false
    }
}

// v1.1 spec §3.3: Room writes each schema version to app/schemas/; DinleMigrationsTest checks MIGRATION_1_2 against it.
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    // PLAN Phase 3. Vendored: neither is on Maven Central. sherpa-onnx ≥ 2.0 dropped espeak-ng, so Piper text
    // is phonemized by piper-phonemize (GPL-3.0, bundles espeak-ng) and passed to sherpa as phoneme codepoints.
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation(files("libs/piper-phonemize-v1.6.1.aar"))
    implementation(libs.commons.compress)

    // PLAN Phase 4: MediaSessionService + SimpleBasePlayer (notification, foreground service, media buttons).
    implementation(libs.media3.session)

    // v1.6 spec §4.1: text extraction, outline and page-1 thumbnail of imported PDFs. Pure Java, no native code.
    implementation(libs.pdfbox.android)

    // v1.7.1 security: lift vulnerable transitive runtime versions without adding direct dependencies. A constraint
    // only takes part when something already pulls the module in, so the APK gains no new library.
    constraints {
        // pdfbox-android 2.0.27.0 pulls 1.72 of all three; one catalog version keeps them aligned (mixed BouncyCastle
        // versions fail at runtime with NoSuchMethodError / LinkageError).
        val bouncyCastleReason = "Security: BouncyCastle 1.72 from pdfbox-android has OSV advisories fixed in 1.87"
        implementation(libs.bouncycastle.bcprov) { because(bouncyCastleReason) }
        implementation(libs.bouncycastle.bcpkix) { because(bouncyCastleReason) }
        implementation(libs.bouncycastle.bcutil) { because(bouncyCastleReason) }
        implementation(libs.guava) { because("Security: Guava 33.3.1-android from media3-common, GHSA-xxph-c9ww-hj94") }
    }

    // v1.7.2 security: build-time tool classpaths that the root buildscript constraints cannot reach. AGP's lint runtime
    // (androidLintTool) pulls the same BouncyCastle/Guava/commons-lang3/httpclient as the plugin classpath, and the Room
    // compiler on KSP's processor classpath pulls Guava 33.2.1-jre. Neither is packaged into the APK; constraints only
    // raise modules that are already there. The -jre Guava is right here: these run on the build JVM, not on Android.
    val buildTimeReason = "Security: vulnerable transitive build-tool versions (Dependabot alerts on settings.gradle.kts)"
    val buildTimeConstraints = listOf(
        libs.buildscript.bcprov,
        libs.buildscript.bcpkix,
        libs.buildscript.bcutil,
        libs.buildscript.guava,
        libs.buildscript.commons.lang3,
        libs.buildscript.httpclient,
    )
    configurations
        .matching {
            // ksp<Variant>KotlinProcessorClasspath (KSP) and _agp_internal_<variant>_kspClasspath (AGP's copy of it).
            it.name == "androidLintTool" ||
                (it.name.startsWith("ksp") && it.name.endsWith("ProcessorClasspath")) ||
                it.name.endsWith("_kspClasspath")
        }
        .configureEach {
            val configurationName: String = name
            buildTimeConstraints.forEach { constraint -> constraints.add(configurationName, constraint) { because(buildTimeReason) } }
        }

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.commons.compress)

    // Release QA only (PLAN §1.1 A16, test classpaths): Compose semantics, the Accessibility Test Framework, Robolectric.
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.robolectric) {
        // CDDL or GPL-2.0-only, which the dependency review refuses. The same javax.annotation classes under EPL-2.0:
        exclude(group = "javax.annotation", module = "javax.annotation-api")
    }
    testRuntimeOnly(libs.jakarta.annotation.api)
    testImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.compose.ui.test.accessibility)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
