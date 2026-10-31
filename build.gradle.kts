plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // Chaquopy：嵌入式 CPython（归零box 同款，用于跑 hipy 的 Python 源生态）
    // 全 app 只能有一个模块应用它，见 plugin-video-zero/build.gradle.kts 的说明
    alias(libs.plugins.chaquopy) apply false
}