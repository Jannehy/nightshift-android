# The answers of the server and of the demo are read by generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.jannehy.nightshift.core.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.jannehy.nightshift.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Security-crypto brings Tink, which mentions classes only its own build needs.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
