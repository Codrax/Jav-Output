// The voice's Android host (engine owner, AudioTrack, model files): bundled by the Javy app.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "jav.output.host"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 26
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    // sherpa-onnx's JNI libraries (scripts/fetch.sh), without its onnxruntime: the app ships voice activation's 1.32.
    sourceSets.getByName("main").jniLibs.directories.add(rootProject.file("libs/android/jni").absolutePath)
    // The English parts of the Kokoro model, copied to app storage on first start (C can't open assets by path).
    sourceSets.getByName("main").assets.directories.add(layout.buildDirectory.dir("voiceAssets").get().asFile.absolutePath)
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    api(project(":core"))
    implementation(libs.androidx.core)
    implementation(libs.coroutines.android)
}

/** English only: the model, voices, tokens, both English lexicons and espeak-ng's English data (~160 MB). */
val stageVoice by tasks.registering(Copy::class) {
    val src = rootProject.file("models/kokoro-int8-multi-lang-v1_0")
    from(src) {
        include("model.int8.onnx", "voices.bin", "tokens.txt", "lexicon-us-en.txt", "lexicon-gb-en.txt")
        include("espeak-ng-data/phon*", "espeak-ng-data/intonations", "espeak-ng-data/en_dict", "espeak-ng-data/lang/**", "espeak-ng-data/voices/**")
    }
    into(layout.buildDirectory.dir("voiceAssets/kokoro"))
}
tasks.named("preBuild") { dependsOn(stageVoice) }
