import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// Everything lives in commonMain with no JVM-only calls. Adding iOS, desktop or web later
// means declaring another target here (iosArm64(), wasmJs { browser() }, ...).
kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    sourceSets {
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
