# Keep generated kotlinx.serialization serializers for persisted settings and layer configs.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keepclassmembers class **$$serializer {
    *;
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.rpbritton.mapapp.core.model.**$$serializer { *; }

# Keep MapLibre native bindings and Room generated implementation names.
-keep class org.maplibre.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn org.maplibre.**

# OkHttp/Okio optional platforms.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn java.beans.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
