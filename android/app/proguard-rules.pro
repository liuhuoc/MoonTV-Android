# ============================================================
# UniFFI / JNA 绑定保护
# 生成类 com.moontv.core.* 通过 JNA 按方法名查找 native 函数，
# 一旦被混淆/移除，运行时会报 UnsatisfiedLinkError / NoSuchMethodError
# ============================================================
-keep class com.moontv.core.** { *; }
-keep interface com.moontv.core.** { *; }

# JNA 反射依赖：函数/结构体/回调必须保留原名与成员
-keep class com.sun.jna.** { *; }
-keep interface com.sun.jna.** { *; }
-keep class * implements com.sun.jna.Library { *; }
-keep class * extends com.sun.jna.Structure { *; }
-keep class * extends com.sun.jna.Callback { *; }
-dontwarn com.sun.jna.**

# Kotlin 协程 / Compose 反射入口
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}

# APK 体积：移除 Kotlin 元数据与日志
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkNotNull(java.lang.Object, java.lang.String);
}
-dontwarn kotlinx.coroutines.**

# 保留注解与签名（Compose / Media3 需要）
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes Exceptions
