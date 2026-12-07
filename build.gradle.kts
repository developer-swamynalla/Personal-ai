plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// Hilt/Dagger 2.61 bring kotlin-metadata-jvm 2.3.x, which cannot read classes compiled by
// Kotlin 2.5 ("Provided Metadata instance has version 2.5.0"). Use the matching version.
subprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin" && requested.name == "kotlin-metadata-jvm") {
                useVersion("2.5.0")
                because("Kotlin 2.5 class metadata")
            }
        }
    }
}
