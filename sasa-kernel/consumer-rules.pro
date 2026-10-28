# 供依赖方(app)使用的保留规则。插件实现类不能被混淆掉。
-keep public class com.sasa.box.kernel.** { public *; }
-keep interface com.sasa.box.kernel.** { *; }
-keepclassmembers class com.sasa.box.kernel.model.** {
    <fields>;
    <init>(...);
}