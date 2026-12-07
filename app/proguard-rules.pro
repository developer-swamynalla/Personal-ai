# kotlinx.serialization (used by core:model for screen JSON)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class dev.personalai.agent.core.model.** {
    *** Companion;
}
-keepclasseswithmembers class dev.personalai.agent.core.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
