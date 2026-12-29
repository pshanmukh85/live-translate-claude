-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
}

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.livetranslate.translation.**$$serializer { *; }
-keepclassmembers class com.example.livetranslate.translation.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.livetranslate.translation.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn kotlinx.atomicfu.**
-dontwarn org.slf4j.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

-keep class com.google.mlkit.nl.translate.** { *; }
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.mlkit.common.model.** { *; }
-dontwarn com.google.mlkit.**

-keepclasseswithmembernames class * {
    native <methods>;
}

-keepclassmembers enum com.example.livetranslate.data.ProviderType {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-dontwarn dagger.hilt.**
-dontwarn javax.inject.**
