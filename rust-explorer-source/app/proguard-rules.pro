# JNA + UniFFI bindings are reached through reflection / native code
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class uniffi.** { *; }
-dontwarn java.awt.**

# SMBJ & SLF4J (SMB2/3 library uses reflection for protocol enums and packet mapping)
-keep class com.hierynomus.** { *; }
-keepclassmembers class * implements com.hierynomus.protocol.commons.EnumWithValue { *; }
-dontwarn com.hierynomus.**
-dontwarn org.slf4j.**

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep class com.example.filexplorer.data.db.** { *; }
-dontwarn androidx.room.**

# Apache Commons Compress & Junrar
-keep class org.apache.commons.compress.** { *; }
-keep class com.github.junrar.** { *; }
-dontwarn org.tukaani.xz.**
