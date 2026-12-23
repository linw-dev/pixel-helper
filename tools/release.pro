# Preserve names and entry points used by Android, app_process, Binder and Shizuku.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,InnerClasses,EnclosingMethod,Signature
-keep,allowoptimization class cn.lin.wificalling.** { *; }
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
# Kotlin's nullability annotations are compile-time metadata only.
-dontwarn org.jetbrains.annotations.NotNull
-dontwarn org.jetbrains.annotations.Nullable
