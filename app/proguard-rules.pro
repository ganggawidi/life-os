# Room & Kotlin Serialization / Coroutines rules
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn kotlinx.coroutines.**

# Tink isolates these optional API 37/extension classes behind its platform check.
# Keep the guarded implementations separate so R8 cannot inline them into callers.
-dontwarn android.crypto.hpke.Hpke
-dontwarn android.crypto.hpke.Message
-keep,allowobfuscation class com.google.crypto.tink.hybrid.internal.XWingHpkeConscryptDecrypt$AndroidXWingHpkeDecryptImpl { *; }
-keep,allowobfuscation class com.google.crypto.tink.hybrid.internal.XWingHpkeConscryptEncrypt$AndroidXWingHpkeEncryptImpl { *; }

# Keep JNI bridge methods for Rust Quantum Shield native library (libzt_pqc.so)
-keep class com.personal.lifeos.vpn.QuantumNativeBridge { *; }
