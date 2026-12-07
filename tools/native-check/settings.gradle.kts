// Runs the llama.cpp JNI bridge and LlamaCppEngine on a desktop JVM (no Android needed).
// See tools/native-check/README.md.
pluginManagement {
    repositories { mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories {
        maven("https://repo1.maven.org/maven2")
        mavenCentral()
    }
    versionCatalogs { create("libs") { from(files("../../gradle/libs.versions.toml")) } }
}
rootProject.name = "agent-native-check"
include(":core")
project(":core").projectDir = file("../../core")
listOf("model", "ai").forEach {
    include(":core:$it")
    project(":core:$it").projectDir = file("../../core/$it")
}
