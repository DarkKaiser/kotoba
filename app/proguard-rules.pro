# Kotoba R8 / ProGuard rules
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod

# Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# kotlinx.serialization
-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.darkkaiser.kotoba.**$$serializer { *; }
-keepclassmembers class com.darkkaiser.kotoba.** { *** Companion; }
-keepclasseswithmembers class com.darkkaiser.kotoba.** { kotlinx.serialization.KSerializer serializer(...); }
