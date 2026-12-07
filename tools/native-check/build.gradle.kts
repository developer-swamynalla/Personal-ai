plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

// Compile the Android module's Kotlin sources directly (they use no Android APIs).
sourceSets["main"].kotlin.srcDir("../../core/llm/src/main/kotlin")
sourceSets["test"].kotlin.srcDir("../../core/llm/src/test/kotlin")

dependencies {
    implementation(project(":core:ai"))
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.test {
    val lib = providers.gradleProperty("llamaLibDir").orNull
    val model = providers.gradleProperty("model").orNull
    if (lib != null) systemProperty("java.library.path", lib)
    if (model != null) systemProperty("agent.model", model)
    testLogging { showStandardStreams = true; events("passed", "skipped", "failed") }
}
