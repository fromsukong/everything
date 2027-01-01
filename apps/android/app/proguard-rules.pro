# Preserve kotlinx.serialization metadata for R8 release builds.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.fromsukong.everything.data.**$$serializer { *; }
-keepclassmembers class com.fromsukong.everything.data.** {
    *** Companion;
}
-keepclasseswithmembers class com.fromsukong.everything.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room entities/DAOs are generated at compile time, keep constructor signatures clean.
-keep class * extends androidx.room.RoomDatabase { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# PdfBox-Android references optional desktop AWT/ImageIO/XML and logging classes.
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.**
-dontwarn org.apache.commons.logging.**
