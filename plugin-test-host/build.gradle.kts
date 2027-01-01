plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

/**
 * 测试用主插件（HOST），以独立 APK 形式产出，用于验证：
 * 磁盘 DEX → DexClassLoader → 内核安装 → 导航动态出现 → 卸载后清理。
 *
 * 和 plugin-test-filter 一样不安装到系统，只是宿主读取的代码容器。
 */
android {
    namespace = "com.sasa.box.plugin.testhost"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sasa.box.plugin.testhost"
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
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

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
    // 必须 compileOnly：内核类由宿主 classloader 提供
    compileOnly(project(":sasa-kernel"))
    compileOnly(libs.kotlinx.coroutines.android)
}

/**
 * 产出可手动导入的 `.sasap` 包（plugin.json + plugin.apk）。
 * 产物：plugin-test-host/build/outputs/sasap/plugin-test-host.sasap
 */
val packageSasap = tasks.register<Zip>("packageSasap") {
    group = "build"
    description = "Package host test plugin as .sasap for SAF import"
    dependsOn("assembleDebug")
    archiveFileName.set("plugin-test-host.sasap")
    destinationDirectory.set(layout.buildDirectory.dir("outputs/sasap"))
    from(layout.buildDirectory.dir("outputs/apk/debug")) {
        include("*.apk")
        rename { "plugin.apk" }
    }
    from(layout.projectDirectory.file("plugin.json"))
}
