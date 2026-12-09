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

# ML Kit discovers its components by class name (manifest metadata) at runtime.
# With R8 full mode these classes get renamed/stripped and BarcodeScanning.getClient()
# crashes with a NullPointerException in release builds.
-keep class com.google.mlkit.** { *; }
-keep class * implements com.google.firebase.components.ComponentRegistrar { *; }
-keep class com.google.firebase.components.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
