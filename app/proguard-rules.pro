# ══════════════════════════════════════════════════════════════
# 混淆类名隔离：宿主的混淆短类名（默认包 g3 等）会在父加载器优先策略下
# 遮蔽 Mihon 扩展 APK 自身的混淆类（同样叫 g3 等），导致 VerifyError。
# 把所有被重命名的宿主类收拢到独立包，避免与扩展的默认包短名冲突。
# ══════════════════════════════════════════════════════════════
-repackageclasses 'com.sasa.box.r8'

# ══════════════════════════════════════════════════════════════
# 宿主向外部 DEX 插件/Mihon 扩展暴露的 ABI
#
# 插件仓库中声明为 compileOnly 的库由宿主 classloader 提供；Release 的 R8
# 会默认重命名/裁剪这些库的类，导致插件在运行时 NoClassDefFoundError。
# 这里按包精确保留公开 API（类名 + 公开成员描述符），不做全 App 无差别 keep。
# ══════════════════════════════════════════════════════════════

# ── 宿主提供给漫画/小说插件的第三方公开 API ───────────────────
-keep public class com.google.gson.** { public *; }
-keep public class okhttp3.** { public *; }
-keep public class okio.** { public *; }
-keep public class org.jsoup.** { public *; }
-keep public class kotlinx.coroutines.** { public *; }
# 诊断日志可读性：保留协程内部类名（避免取消异常类名被混淆成 i31 等短名）
-keepnames class kotlinx.coroutines.** { *; }
-keep public class androidx.preference.** { public *; }
-keep public class com.whl.quickjs.wrapper.** { public *; }
-keep public class kotlinx.serialization.** { public *; }

# Mihon 扩展的 kotlinx.serialization serializer 通过父 classloader 使用宿主的序列化运行时
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# Kotlin 标准库公开 API 与协程 continuation 内部类由宿主父加载器提供给 Mihon 扩展。
# Release 若裁剪/重命名这些类，扩展里的 g3 extends ContinuationImpl 等会触发 VerifyError。
-keep class kotlin.Metadata { *; }
-keep public class kotlin.** { public *; }
-keep class kotlin.coroutines.jvm.internal.** { *; }
-keep class kotlin.jvm.internal.** { *; }

# QuickJS 封装（Venera JS 源引擎）由漫画插件按类名反射/父加载器使用，不能被裁剪
-keep class com.whl.quickjs.** { *; }

# Mihon 扩展通过父 classloader 使用宿主提供的 zstd 解压支持
-keep class okhttp3.zstd.** { *; }
-keep class com.squareup.zstd.** { *; }

# 明文 HTTP 白名单：通过反射替换 OkHttp 全局 Platform，需保留字段/方法名
-keep class okhttp3.internal.platform.** { *; }
-keep class okhttp3.internal.tls.** { *; }
-keep class okhttp3.internal.ech.** { *; }
-keep class com.sasa.box.network.CleartextPlatformBridge { *; }
-keep class com.sasa.box.network.CleartextAllowlist { *; }

# ── 漫画插件内置阅读器经父加载器使用的 Compose 运行时 ─────────
# 插件以 compileOnly 依赖 Compose；宿主 release 必须保留其公开 API，
# 否则阅读器在 Release 中会因 Compose 类被重命名而崩溃。
-keep public class androidx.compose.runtime.** { public *; }
-keep public class androidx.compose.ui.** { public *; }
-keep public class androidx.compose.foundation.** { public *; }
-keep public class androidx.compose.material3.** { public *; }
-keep public class androidx.compose.material.icons.** { public *; }

# Release androidTest 的 androidx.test runner 会经目标 App classloader 解析
# androidx.tracing.Trace；R8 裁剪掉它会导致 instrumentation 启动即崩溃。
-keep class androidx.tracing.** { *; }

# Release 设备回归测试（MarketPluginRegressionTest）在 R8 下需要与宿主保持相同
# 的类名/成员/调用形态；只保留测试实际调用的公开入口，不影响其他业务裁剪。
-keep class com.sasa.box.plugin.PluginBootstrap { *; }
-keep class com.sasa.box.plugin.PluginBootstrap$* { *; }
-keep class com.sasa.box.plugin.PluginOperationException { *; }
-keep class com.sasa.box.market.MarketRepository { *; }
-keep class com.sasa.box.market.MarketRepository$* { *; }
-keep class com.sasa.box.market.MarketPlugin { *; }
-keep class com.sasa.box.ui.content.SourceRepository { *; }
-keep class com.sasa.box.ui.content.SourceRepository$* { *; }
-keep class com.sasa.box.download.OfflineDownloadStore { *; }
-keep class com.sasa.box.download.OfflineDownloadStore$* { *; }
-keep class com.sasa.box.market.MarketLoadResult { *; }
-keep class com.sasa.box.BuildConfig { *; }
-keep class com.sasa.box.diagnostics.Diagnostics { *; }
-keep class com.sasa.box.diagnostics.DiagnosticEntry { *; }
-keep class com.sasa.box.diagnostics.DiagnosticEnvironment { *; }
-keep class com.sasa.box.diagnostics.DiagnosticLevel { *; }
