# Keep Kotlinx Serialization models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.odaq.maps.data.model.**$$serializer { *; }
-keepclassmembers class com.odaq.maps.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.odaq.maps.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep MapLibre Native JNI callbacks
-keep class org.maplibre.android.** { *; }
-dontwarn org.maplibre.android.**

# Keep Room entities & DAOs
-keep class com.odaq.maps.data.local.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.google.errorprone.annotations.**
