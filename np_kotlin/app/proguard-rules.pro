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
