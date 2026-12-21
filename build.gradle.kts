// v1.7.2 security: raise vulnerable transitive artifacts on the Gradle plugin classpath (all from AGP 9.5.3, which is
// the latest stable 9.5.x). Constraints only raise versions and add no dependency; build-time only, never in the APK.
// httpclient is absent on purpose: this classpath already resolves 4.5.14 (patched).
buildscript {
    dependencies {
        constraints {
            classpath(libs.buildscript.bcprov)
            classpath(libs.buildscript.bcpkix)
            classpath(libs.buildscript.bcutil)
            classpath(libs.buildscript.guava)
            classpath(libs.buildscript.jose4j)
            classpath(libs.buildscript.commons.lang3)
            classpath(libs.buildscript.jdom2)
        }
    }
}

// Declaring the Kotlin plugins here pins the KGP version that AGP 9's built-in Kotlin uses.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}
