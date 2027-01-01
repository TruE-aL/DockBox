plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // Chaquopy：嵌入式 CPython，作为内置运行时服务（:runtime-python）
    // 全 app 只能有一个模块应用它，见 runtime-python/build.gradle.kts 的说明
    alias(libs.plugins.chaquopy) apply false
}