# Mensajes de error y trazas legibles.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# kotlinx.serialization: DTOs @Serializable de fuentes, trackers y ajustes.
-keepclassmembers @kotlinx.serialization.Serializable class dev.hondana.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class dev.hondana.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.hondana.**$$serializer { *; }

# Retrofit: interfaces de API y suspend.
# Las interfaces de API se conservan enteras: R8 en modo completo (AGP 9) las reescribía y el proxy
# de Retrofit fallaba con ClassCastException al crear MalTracker.
-keep interface dev.hondana.**Api { *; }
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>

# Rutas de navegación type-safe (se serializan por nombre).
-keep class dev.hondana.app.ui.*Route { *; }
-keep class dev.hondana.app.ui.*Route$Companion { *; }

# La parte nativa de sherpa-onnx (voces naturales) lee los campos de estas clases por su nombre.
-keep class com.k2fsa.sherpa.onnx.** { *; }

# WorkManager instancia el worker por reflexión.
-keep class dev.hondana.app.data.*Worker { <init>(...); }
-keep class dev.hondana.app.widget.*Worker { <init>(...); }

-dontwarn org.slf4j.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
