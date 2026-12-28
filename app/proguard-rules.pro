# Keep Kotlinx Serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class cn.edu.haust.**$$serializer { *; }
-keepclassmembers class cn.edu.haust.** {
    *** Companion;
}
-keepclasseswithmembers class cn.edu.haust.** {
    kotlinx.serialization.KSerializer serializer(...);
}
