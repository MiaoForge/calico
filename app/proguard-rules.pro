# ProGuard / R8 rules for Calico Ledger

# Kotlinx Serialization generated serializers and companions
-keepattributes *Annotation*, InnerClasses
-keepattributes Signature, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations
-keepclassmembers class com.calicoledger.** {
    *** Companion;
}
-keepclasseswithmembers class com.calicoledger.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,allowobfuscation,allowshrinking interface kotlinx.serialization.KSerializer
-keep class com.calicoledger.core.model.** { *; }
-keep class com.calicoledger.core.ai.** { *; }
-keep class com.calicoledger.app.update.** { *; }

# Retrofit service interfaces and generic signatures
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Room database, entities, DAOs and generated implementations
-keep class com.calicoledger.core.database.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# OkHttp / Retrofit / ML Kit safe dontwarn rules
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn com.google.mlkit.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
