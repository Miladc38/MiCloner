# ARSCLib uses reflection-free code but loads framework tables via Class.getResourceAsStream;
# keep it whole to be safe (it is the cloning engine core).
-keep class com.reandroid.** { *; }
-dontwarn com.reandroid.**
# apksig: keep signer/verifier and JCA-facing classes.
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**
# Our engine is small; keep it readable in stack traces.
-keep class com.milad.micloner.engine.** { *; }
-keepattributes SourceFile,LineNumberTable
-dontwarn org.xmlpull.v1.**
-dontwarn javax.annotation.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# v1.2.0: the data helper classes are bundled as a separate dex asset; inside Mi Cloner only the pure-Java
# parts (Tar/Index/Json) are used, keep them readable.
-keep class com.milad.micloner.stub.** { *; }
-dontwarn com.milad.micloner.stub.**
# Shizuku + hidden API bypass (reflection on framework classes).
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn rikka.**

# v1.5.0 #58 zstd-jni: the native codec reads/writes Java fields and calls methods by name (JNI) → keep it whole.
-keep class com.github.luben.zstd.** { *; }
-dontwarn com.github.luben.zstd.**
# libsu (v1.5.0 #89) uses reflection for its service/shell internals.
-keep class com.topjohnwu.superuser.** { *; }
-dontwarn com.topjohnwu.superuser.**

-keepclasseswithmembernames class * { native <methods>; }
# v1.7.0 loader mode: the loader dex is a separate asset; inside Mi Cloner only its name constants are read.
-keep class com.milad.micloner.loader.** { *; }
-dontwarn com.milad.micloner.loader.**

# v1.7.7 dex-level code patches: smali/dexlib2 (BSD-3-Clause) + its Guava dependency
-keep class com.android.tools.smali.dexlib2.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.checkerframework.**
-dontwarn javax.annotation.**
-dontwarn com.google.common.**
