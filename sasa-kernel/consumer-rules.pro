# ──────────────────────────────────────────────────────────────
# 宿主 ↔ 外部 DEX 插件 ABI（内核契约）
#
# 外部 .sasap 插件以 compileOnly 方式依赖内核，运行时通过父 classloader
# 解析宿主的 `com.sasa.box.kernel.*`。R8 即使保留了成员名，也可能重命名
# 成员描述符里引用的类型（例如 DefaultConstructorMarker 被改成 defpackage.me0），
# 必须把公开契约及其签名涉及的 Kotlin 运行库类型一起精确保留。
# ──────────────────────────────────────────────────────────────

# 内核公开类/接口及公开成员（含默认参数合成构造器）
-keep public class com.sasa.box.kernel.** { public *; }
-keep interface com.sasa.box.kernel.** { *; }
-keepclassmembers class com.sasa.box.kernel.** {
    public <init>(...);
    public <fields>;
}

# Kotlin 编译器生成/运行库类型（出现在公开签名或字节码调用中）：
# - DefaultConstructorMarker：Kotlin 默认参数合成构造器
# - Continuation / CoroutineContext / jvm.internal.SuspendLambda：suspend 契约与状态机
# - FunctionN：HostCustomScreen / ContentPayload 回调 lambda
# - Result / Pair / Unit：内核公开 API 签名
-keep public class kotlin.** { public *; }
-keep class kotlin.jvm.internal.** { *; }
-keep class kotlin.coroutines.** { *; }
-keep class kotlin.jvm.functions.** { *; }
-keep class kotlin.Result { *; }
-keep class kotlin.Result$Failure { *; }
-keep class kotlin.Pair { *; }
-keep class kotlin.Triple { *; }
-keep class kotlin.Unit { *; }
