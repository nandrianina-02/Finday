# Sauvegarde locale (kotlinx.serialization) : les sérialiseurs générés sont
# retrouvés par réflexion sur l'objet compagnon.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.finday.app.**$$serializer { *; }
-keepclassmembers class com.finday.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.finday.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# libwebrtc : appelée par JNI, ses classes ne doivent ni être renommées ni retirées.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
