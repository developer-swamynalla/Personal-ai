plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "dev.personalai.agent.platform.voice"
    // Compose 1.13 needs Android API 37.1+; 37.2 is the current minor release.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 29
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:model"))
    api(project(":core:voice"))
    // Offline wake-word ("Hey Mitra") recognition. The model is bundled in app assets by
    // tools/fetch-wakeword-model.sh (CI runs it); nothing is downloaded at runtime.
    // Its POM pulls JNA as an AAR (Android native libs included).
    implementation(libs.vosk.android)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
