# sasa-ui 是宿主向外部 DEX 插件（compileOnly）暴露的 Compose UI ABI。
# 即使目前没有跨 DEX 反射，公开 Calm API 的类名/成员仍需在 Release R8 中保留，
# 避免未来插件经父加载器引用时因重命名/裁剪出现 NoClassDefFoundError。
-keep public class com.sasa.box.ui.calm.** { public *; }
-keep class com.sasa.box.ui.calm.Calm$* { *; }
-keep class com.sasa.box.ui.calm.CalmColors { *; }
-keep class com.sasa.box.ui.calm.CalmMetrics { *; }
-keep class com.sasa.box.ui.calm.CalmShadowLayer { *; }
-keep class com.sasa.box.ui.calm.SeedPalette { *; }
-keep public class com.sasa.box.ui.calm.bridge.** { public *; }
-keep class com.sasa.box.ui.calm.bridge.PluginThemeSnapshot { *; }
-keep class com.sasa.box.ui.calm.bridge.DockBoxPluginThemes { *; }
-keepattributes *Annotation*, InnerClasses, Signature
