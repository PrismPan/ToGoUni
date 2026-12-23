# Keep Room entities, Tink/DataStore serialized DTOs, and Kotlinx Serialization classes.
-keep,includedescriptorclasses class com.togouni.core.**$$serializer { *; }
-keepclassmembers class com.togouni.core.** {
    *** Companion;
}
-keepclasseswithmembers class com.togouni.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.togouni.core.data.local.** { *; }
