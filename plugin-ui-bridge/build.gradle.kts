plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

/**
 * 插件主题桥接：只包含从宿主 MaterialTheme.colorScheme 派生的不可变快照。
 *
 * 不依赖 Compose / Android / sasa-kernel；原生 View 插件可 `compileOnly` 共享（运行时由宿主提供）。
 * 宿主 `app` 的 `DockBoxTheme` 通过 SideEffect 把当前 ColorScheme 映射后写入 `DockBoxPluginThemes`。
 */
android {
    namespace = "com.sasa.box.ui.bridge"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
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
    testImplementation(libs.junit)
}
