// Builds and tests only the pure-Kotlin core modules, without the Android Gradle Plugin.
// Useful where Google's Maven repository is unreachable:  ./gradlew -p tools/jvm-check test
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        maven("https://repo1.maven.org/maven2")
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "agent-jvm-check"

include(":core")
project(":core").projectDir = file("../../core")
listOf("model", "security", "ai", "orchestration", "memory", "perception", "execution", "voice").forEach { name ->
    include(":core:$name")
    project(":core:$name").projectDir = file("../../core/$name")
}
