# kotlinx.serialization: keep generated serializers of our DTOs.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keep,includedescriptorclasses class de.techkev.inventa.**$$serializer { *; }
-keepclassmembers class de.techkev.inventa.** {
    *** Companion;
}
-keepclasseswithmembers class de.techkev.inventa.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Retrofit service interfaces
-keep,allowobfuscation interface de.techkev.inventa.data.api.InventaApi
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
