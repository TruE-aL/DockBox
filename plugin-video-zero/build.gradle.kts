plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

/**
 * 影视主插件（HOST）：只负责 CatVod / hipy 源的适配与协议转换。
 *
 * 它**不再**应用 Chaquopy，也不打包 Python 运行时：
 * CPython、pyc 与 Python 桥接都在 `:runtime-python` 模块里，
 * 那是宿主的编译期内置运行时服务（不可卸载），本模块只依赖它暴露的
 * PythonRuntimeService 接口。
 */
android {
    namespace = "com.sasa.box.plugin.zero"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":sasa-kernel"))
    implementation(project(":runtime-python"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}
