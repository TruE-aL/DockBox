# QuickJS 封装（Venera JS 源引擎）由漫画插件按类名反射/父加载器使用，不能被裁剪
-keep class com.whl.quickjs.** { *; }
-keep class com.sasa.box.plugin.comic.venera.** { *; }

# 漫画插件（外部 DEX）依赖宿主 classloader 提供的 androidx.preference
-keep class androidx.preference.** { *; }

# Mihon 扩展的 kotlinx.serialization serializer 通过父 classloader 使用宿主的序列化运行时
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# Mihon 扩展通过父 classloader 使用宿主提供的 zstd 解压支持
-keep class okhttp3.zstd.** { *; }
-keep class com.squareup.zstd.** { *; }

# 漫画插件内置阅读器通过宿主 classloader 使用 Compose 运行时；
# 宿主自身不再直接引用这些 API，release 混淆裁剪时需要保留。
-keep class androidx.compose.foundation.pager.** { *; }
-keep class androidx.compose.foundation.gestures.** { *; }
-keep class androidx.compose.ui.input.key.** { *; }
-keep class androidx.compose.ui.platform.ComposeView { *; }
-keep class androidx.compose.ui.platform.ViewCompositionStrategy** { *; }
-keep class androidx.compose.material3.Slider** { *; }
