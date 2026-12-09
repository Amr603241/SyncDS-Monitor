# Keep Kotlinx Serialization & Retrofit DTOs
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keep,includedescriptorclasses class com.dataspace.syncds.monitor.data.remote.**$$serializer { *; }
-keepclassmembers class com.dataspace.syncds.monitor.data.remote.** {
    *** Companion;
}
-keepclasseswithmembers class com.dataspace.syncds.monitor.data.remote.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Retrofit
-keepattributes Signature,Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**

# Google Tink crypto
-keep class com.google.crypto.tink.** { *; }
-dontwarn com.google.crypto.tink.**

# Room & Hilt & WorkManager
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class * extends androidx.work.ListenableWorker {
    public <init>(...);
}
-dontwarn com.google.errorprone.annotations.**
