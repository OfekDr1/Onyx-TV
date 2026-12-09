# Retrofit service methods are resolved reflectively from their annotations.
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response

# kotlinx.serialization: generated serializers for the DTOs in this module.
-keepclassmembers class com.meridian.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.meridian.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.meridian.data.**$$serializer { *; }

# SMB export (smbj): its protocol classes are found by name, and its event bus finds @Handler methods by annotation.
-keep class com.hierynomus.** { *; }
-keep class net.engio.mbassy.** { *; }
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}

-dontwarn org.xmlpull.v1.**
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.**
-dontwarn net.engio.mbassy.**
# smbj's Kerberos (SPNEGO) authenticator refers to the JDK's GSS-API, which Android does not ship.
-dontwarn org.ietf.jgss.**
