plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    // Chaquopy 只在独立运行时 APK 内应用，不再污染主 App。
    // 该 APK 通过 AIDL Service 向 DockBox 提供 Python 能力，可独立侧载与升级。
    alias(libs.plugins.chaquopy)
}

// 与主 App 使用同一套单调递增 versionCode 策略（app/build.gradle.kts）。
val runtimeVersionName: String = providers.gradleProperty("appVersionName").orNull
    ?.takeIf { it.isNotBlank() } ?: "0.2.1"

fun runtimeSemanticVersionCode(name: String): Int {
    val core = name.trim().removePrefix("v").substringBefore("-").substringBefore("+")
    val parts = core.split(".").map { it.toIntOrNull() ?: 0 }
    val major = parts.getOrElse(0) { 0 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return major * 1_000_000 + minor * 10_000 + patch * 100
}

val runtimeVersionCode: Int = providers.gradleProperty("appVersionCode").orNull
    ?.toIntOrNull() ?: runtimeSemanticVersionCode(runtimeVersionName)

android {
    namespace = "com.sasa.box.runtime.python"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sasa.box.runtime.python"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = runtimeVersionCode
        versionName = runtimeVersionName

        // Chaquopy 的 Python 解释器是原生组件，必须声明 ABI。
        // 只留 arm64-v8a：主 App 不再受此限制。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        val keystoreFile = providers.environmentVariable("DOCKBOX_KEYSTORE_FILE").orNull
        if (!keystoreFile.isNullOrBlank() && file(keystoreFile).isFile) {
            create("dockbox") {
                storeFile = file(keystoreFile)
                storePassword = providers.environmentVariable("DOCKBOX_KEYSTORE_PASSWORD").orNull
                keyAlias = providers.environmentVariable("DOCKBOX_KEY_ALIAS").orNull
                keyPassword = providers.environmentVariable("DOCKBOX_KEY_PASSWORD").orNull
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("dockbox") ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("dockbox") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        buildConfig = false
    }

    // hipy 的 pyc 原封不动放在 src/main/assets/python-assets 下，
    // 由默认 assets 源集打包到 APK 的 assets/python-assets/，
    // 运行时由 ChaquopyPythonRuntime 解压到私有目录再交给 import。
}

chaquopy {
    defaultConfig {
        // 必须与 pyc 的 magic 匹配：a70d0d0a = Python 3.11
        version = "3.11"

        pip {
            install("requests>=2.31,<2.33")
            install("urllib3>=2.0,<2.4")
            install("beautifulsoup4")
            install("lxml")
            install("pycryptodome")
            install("pyquery")
            install("cssselect<1.4.0")
            install("jsonpath-ng")
            install("cachetools<6.0.0")
        }
    }

    sourceSets {
        getByName("main") {
            srcDir("src/main/python")
            srcDir("../pyramid/src/python")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("dockbox_python_runtime_${variant.buildType}.apk")
        }
    }
}

dependencies {
    implementation(project(":runtime-python-api"))
    implementation(libs.gson)
    testImplementation(libs.junit)
}

// 用本机 Python 3.11 跑 bridge / 原版 pyc 验证。
// 需要先装好 requests、bs4、lxml、pycryptodome、pyquery、cssselect、jsonpath-ng、cachetools；
// 可通过 PYTHON311 环境变量指定解释器，默认使用 PATH 里的 python3.11。
tasks.register<Exec>("testPythonBridge") {
    group = "verification"
    description = "Run runtime-python bridge validation with local Python 3.11"
    workingDir = rootProject.projectDir
    val python = providers.environmentVariable("PYTHON311").orElse("python3.11")
    commandLine(python.get(), "runtime-python/src/test/python/test_bridge_runtime.py")
}
