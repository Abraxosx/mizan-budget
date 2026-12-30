import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

val keystorePath: String? = System.getenv("MIZAN_KEYSTORE")

android {
    namespace = "app.mizan.watch"
    compileSdk = 36
    defaultConfig {
        // Phone and watch only talk to each other with the same name and the same signature.
        applicationId = "app.mizan.budget"
        minSdk = 26
        targetSdk = 35
        versionCode = 1_000_018
        versionName = "2.3.1"
    }
    signingConfigs {
        if (keystorePath != null) create("release") { storeFile = file(keystorePath); storePassword = System.getenv("MIZAN_KEYSTORE_PASSWORD"); keyAlias = System.getenv("MIZAN_KEY_ALIAS"); keyPassword = System.getenv("MIZAN_KEY_PASSWORD") }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

dependencies {
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.expression)
    implementation(libs.play.services.wearable)
    implementation(libs.androidx.concurrent.futures)
}
