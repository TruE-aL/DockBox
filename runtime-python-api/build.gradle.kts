plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

/**
 * Python 运行时 API 契约模块（轻量，不包含 Chaquopy）。
 *
 * 主 App、影视插件与独立运行时 APK 都依赖本模块：
 * - 对外保持 PythonRuntimeService 接口不变
 * - 通过 AIDL（IPythonRuntime）跨进程调用独立运行时 APK
 * - 不依赖 sasa-kernel，避免运行时 APK 不小心打包内核
 */
android {
    namespace = "com.sasa.box.runtime.python.api"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        aidl = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(libs.gson)
}
