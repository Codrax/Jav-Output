plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)

    jvm()

    android {
        namespace = "jav.output.core"
        compileSdk { version = release(37) { minorApiLevel = 1 } }
        minSdk = 26
    }

    sourceSets {
        commonMain.dependencies {
            api(libs.coroutines.core)
            api(libs.serialization.json)
            implementation(libs.ktor.server.core)
            implementation(libs.ktor.server.cio)
            implementation(libs.ktor.server.websockets)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.coroutines.test)
        }
        // sherpa-onnx (scripts/fetch.sh): the PC's Java API + its native libraries, the AAR's Kotlin API on Android.
        jvmMain.dependencies {
            api(files(rootProject.file("libs/sherpa-onnx-jvm-1.13.8.jar")))
            runtimeOnly(files(rootProject.file("libs/sherpa-onnx-native-lib-linux-x64-1.13.8.jar")))
        }
        getByName("androidMain").dependencies {
            api(files(rootProject.file("libs/android/classes.jar")))
        }
    }
}
