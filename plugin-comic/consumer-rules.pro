# Mihon 兼容层必须完整保留：第三方源 APK 通过全限定名引用这些类
-keep class eu.kanade.tachiyomi.** { *; }
-keep interface eu.kanade.tachiyomi.** { *; }
-keepclassmembers class eu.kanade.tachiyomi.** { *; }

# 第三方源实现类由 DexClassLoader 反射实例化
-keep class * extends eu.kanade.tachiyomi.source.HttpSource { *; }
-keep class * implements eu.kanade.tachiyomi.source.Source { *; }
-keep class * implements eu.kanade.tachiyomi.source.CatalogueSource { *; }

# 数据模型字段名保持，源用反射/序列化访问
-keepclassmembers class eu.kanade.tachiyomi.source.model.** {
    <fields>;
    <init>(...);
}