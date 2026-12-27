# dexlib2 / baksmali / smali are driven reflectively in a few places
-keep class org.jf.** { *; }
# apksig
-keep class com.android.apksig.** { *; }
# apktool
-keep class org.apktool.** { *; }
# PdfBox-Android ships its own font resources; keep its public API surface
-keep class com.tom_roush.** { *; }
# JNI core is invoked from Kotlin via JNI — keep the entry object
-keep class com.npreplica.manager.filemanager.NativeHash { *; }
# Shizuku AIDL service interface + generated stub (loaded in Shizuku's process)
-keep class com.npreplica.manager.shizuku.** { *; }
-keep class com.npreplica.manager.filemanager.ShellUserService { *; }
-dontwarn org.bouncycastle.**
-dontwarn com.github.junrar.**
# slf4j-api (transitive of dexlib2/smali) looks up org.slf4j.impl.StaticLoggerBinder
# reflectively; Android ships no binder, so LoggerFactory falls back to a NOP logger.
-dontwarn org.slf4j.**
# commons-compress compressor backends this app does not use (optional deps, not
# on the classpath): LZ4 framing and Snappy. Their code paths are not reachable
# from ArchiveUtil (ZIP/TAR/GZ/BZ2/XZ/7Z/RAR only).
-dontwarn org.lz4.**
-dontwarn org.xerial.snappy.**
