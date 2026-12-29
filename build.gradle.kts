plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.google.services) apply false
    alias(libs.plugins.crashlytics) apply false
}

// Runs every pure-Kotlin unit test without needing the Android SDK's emulator.
tasks.register("coreTest") {
    group = "verification"
    description = "Runs the unit tests of all shared core modules."
    dependsOn(
        ":core:math:jvmTest",
        ":core:scan:jvmTest",
        ":core:theme:jvmTest",
        ":core:domain:jvmTest",
        ":core:parsing:jvmTest",
        ":core:data:jvmTest",
    )
}
