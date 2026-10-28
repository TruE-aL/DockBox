plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

/**
 * 测试插件（以 APK 形式产出）。
 *
 * 为什么用 application 而不是 library：
 * APK 里天然有 classes.dex，DexClassLoader 可以直接加载 APK 文件，
 * 不需要额外跑 d8 做 jar→dex 转换。这正是 Mihon 源插件的形态，
 * 顺带验证了「Mihon 源 APK 直接加载」这条路径。
 *
 * 它不安装到系统，只是一个被宿主读取的代码容器。
 */
android {
    namespace = "com.sasa.box.plugin.testfilter"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sasa.box.plugin.testfilter"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // 不混淆：插件面向第三方，混淆会让契约类名不可预期
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // 只要 dex，不要资源处理开销
    buildFeatures {
        buildConfig = false
    }

    packaging {
        resources.excludes += setOf("**")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    // ──────────────────────────────────────────────────────────
    // 内核依赖：单仓库用 project，分仓库后改成远程 AAR
    //
    // 这里必须是 compileOnly：本模块产出独立 APK，
    // 由 DexClassLoader 加载，内核类只能由宿主的 classloader 提供。
    // 打进插件里会出现「两个 SasaPlugin 类」导致类型判断失败。
    // ──────────────────────────────────────────────────────────
    if (providers.gradleProperty("sasaKernelFromRepo").orNull == "true") {
        val ver = providers.gradleProperty("sasaKernelVersion").orNull ?: "0.1.0"
        compileOnly("com.sasa.box:sasa-kernel:$ver")
    } else {
        compileOnly(project(":sasa-kernel"))
    }

    compileOnly(libs.kotlinx.coroutines.android)
}