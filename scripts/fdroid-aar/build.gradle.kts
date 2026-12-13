// As in the root build: declaring the Kotlin plugin pins the KGP that AGP 9's built-in Kotlin compiles with.
plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}
