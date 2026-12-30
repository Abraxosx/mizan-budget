import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
    alias(libs.plugins.baselineprofile)
}

// Crashlytics is optional: it only switches on when you add your own google-services.json.
val hasFirebase = file("google-services.json").exists()
if (hasFirebase) {
    apply(plugin = libs.plugins.google.services.get().pluginId)
    apply(plugin = libs.plugins.crashlytics.get().pluginId)
}

val keystorePath: String? = System.getenv("MIZAN_KEYSTORE")

android {
    namespace = "app.mizan.budget"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.mizan.budget"
        minSdk = 26
        targetSdk = 36
        versionCode = 16
        versionName = "2.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("boolean", "HAS_FIREBASE", "$hasFirebase")
        // The optional account server. Both values are public by design; the rules in docs/account.sql protect the data.
        // Another server is used when both variables are set for the build.
        fun plain(name: String, usual: String) = "\"" + System.getenv(name).orEmpty().trim().ifEmpty { usual }.filter { it.isLetterOrDigit() || it in ":/._-" } + "\""
        buildConfigField("String", "ACCOUNT_URL", plain("MIZAN_ACCOUNT_URL", "https://pzvhszaotmgmhmcpwogh.supabase.co"))
        buildConfigField("String", "ACCOUNT_KEY", plain("MIZAN_ACCOUNT_KEY", "sb_publishable_H7eBGo-EcbhRTF7v-jWhFQ_STf6gvYQ"))
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("MIZAN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MIZAN_KEY_ALIAS")
                keyPassword = System.getenv("MIZAN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // CI signs with your key when it is provided and with the debug key otherwise.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // Native libraries (SQLCipher, MediaPipe, ML Kit) are large, so the APKs are split per ABI.
    splits {
        abi {
            // An app bundle splits by processor on its own, and AGP refuses to build one while APK splits are on.
            isEnable = gradle.startParameter.taskNames.none { it.contains("bundle", ignoreCase = true) }
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.maxHeapSize = "3g"
            it.testLogging {
                events("failed")
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }
    sourceSets {
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
        // Unit tests read the assets of the debug build.
        getByName("debug").assets.srcDir("$projectDir/schemas")
    }
    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.foundation.ExperimentalFoundationApi",
            "androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "androidx.compose.animation.ExperimentalSharedTransitionApi",
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
            "kotlinx.coroutines.FlowPreview",
        )
    }
}

// Strong skipping is on by default since Kotlin 2.0.20. The reports help to spot unstable types.
composeCompiler {
    if (providers.gradleProperty("mizan.composeReports").isPresent) {
        reportsDestination = layout.buildDirectory.dir("compose_reports")
        metricsDestination = layout.buildDirectory.dir("compose_reports")
    }
}

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(project(":core:math"))
    implementation(project(":core:scan"))
    implementation(project(":core:theme"))
    implementation(project(":core:domain"))
    implementation(project(":core:parsing"))
    implementation(project(":core:data"))

    implementation(libs.androidx.core)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.work)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.metrics)

    implementation(platform(libs.compose.bom))
    implementation(libs.bundles.compose)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.room.paging)
    ksp(libs.room.compiler)
    implementation(libs.androidx.sqlite)
    implementation(libs.sqlcipher)
    implementation(libs.paging.runtime)
    implementation(libs.paging.compose)

    implementation(libs.tink.android)
    implementation(libs.zxing.core)
    implementation(libs.koin.android)
    implementation(libs.koin.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.play)
    implementation(libs.kotlinx.collections.immutable)

    implementation(libs.mlkit.text)
    implementation(libs.mlkit.scanner)
    implementation(libs.mlkit.barcode)
    implementation(libs.tesseract)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mediapipe.genai)
    implementation(libs.play.services.auth)
    implementation(libs.play.services.blockstore)
    implementation(libs.play.services.wearable)
    if (hasFirebase) {
        implementation(platform(libs.firebase.bom))
        implementation(libs.firebase.crashlytics)
    }

    baselineProfile(project(":benchmark"))

    testImplementation(libs.junit)
    testImplementation(kotlin("test"))
    testImplementation(libs.robolectric)
    testImplementation(libs.turbine)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext)
    testImplementation(libs.room.testing)
    testImplementation(libs.androidx.sqlite.framework)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.uiautomator)
    androidTestImplementation(kotlin("test"))
}
