plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "dev.personalai.agent.core.llm"
    // Compose 1.13 needs Android API 37.1+; 37.2 is the current minor release.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 29
        ndk {
            // Phones are arm64; x86_64 is for the emulator.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DANDROID_STL=c++_shared")
                // Optional: build only for newer ARM cores (dot-product / int8 matmul instructions),
                // e.g. -Pagent.armArch=armv8.2-a+dotprod+fp16. Faster on those phones, but the app
                // then crashes on older cores (Cortex-A53/A55 without dotprod). Default: baseline ARMv8.
                // See docs/PERFORMANCE.md.
                (project.findProperty("agent.armArch") as String?)?.let { arguments += "-DGGML_CPU_ARM_ARCH=$it" }
                cppFlags += listOf("-O3")
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":core:ai"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
