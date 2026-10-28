# sasa-kernel 对外接口必须保留，插件通过反射/全限定名跨 classloader 引用
-keep public class com.sasa.box.kernel.** { public *; }
-keep interface com.sasa.box.kernel.** { *; }

# 插件实现类由 DexClassLoader 反射实例化，保留入口
-keep class * implements com.sasa.box.kernel.plugin.SasaPlugin { *; }
-keep class * implements com.sasa.box.kernel.source.ContentSource { *; }
-keep class * implements com.sasa.box.kernel.source.SourceFactory { *; }

# 数据模型保持字段名，Gson 序列化依赖
-keepclassmembers class com.sasa.box.kernel.model.** {
    <fields>;
    <init>(...);
}