# Room & Kotlin Serialization / Coroutines rules
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-dontwarn kotlinx.coroutines.**
