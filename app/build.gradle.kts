import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/**
 * DockBox 主程序。
 *
 * 定位：**一个极简的插件宿主**。
 * 自身只包含：
 * - 内核（:sasa-kernel）
 * - 插件加载与安装
 * - 一个 Compose 界面骨架
 *
 * 一切内容能力都由插件提供。所以这里的依赖刻意压到最少。
 */
android {
    namespace = "com.sasa.box"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sasa.box"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "0.1.0"
        multiDexEnabled = true

        // Chaquopy 的 Python 解释器是原生组件。
        // 插件应用 Chaquopy 时，ABI 必须在**最终 application 模块**声明，
        // 否则打包时找不到 .so（library 模块里的 abiFilters 只影响它自己）。
        // 见 plugin-video-zero/build.gradle.kts 的说明。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            output.outputFileName.set("dockbox_${variant.buildType}.apk")
        }
    }
}

dependencies {
    implementation(project(":sasa-kernel"))
    implementation(project(":plugin-comic"))
    implementation(project(":plugin-novel"))
    implementation(project(":plugin-video-zero"))
    // 归零box Python 明文重建源码（连同 assets 一起打包，运行时可读取）
    implementation(project(":pyramid"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.gson)

    // 内容消费层：视频/音频播放器
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.datasource)
    implementation(libs.media3.ui)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)

    // 主题：与 AVBox 相同的 Material You 取色实现
    implementation(libs.materialkolor)

    // Compose BOM：统一管理 compose 各库版本
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)

    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.compose.ui.tooling.preview)
}

// ────────────────────────────────────────────────────────────────
// 把测试插件 APK 打进 assets，首次启动释放到插件目录
// ────────────────────────────────────────────────────────────────

val testPluginId = "addon.video.testfilter"
val generatedAssetsDir = layout.buildDirectory.dir("generated/testPluginAssets")

val copyTestPluginAssets = tasks.register<Copy>("copyTestPluginAssets") {
    dependsOn(":plugin-test-filter:assembleDebug")
    val apkDir = rootProject.layout.projectDirectory.dir("plugin-test-filter/build/outputs/apk/debug")
    from(apkDir) {
        include("*.apk")
        rename { "plugin.apk" }
    }
    into(generatedAssetsDir.map { it.dir("plugins/$testPluginId") })
}

val genTestPluginManifest = tasks.register("genTestPluginManifest") {
    outputs.dir(generatedAssetsDir.map { it.dir("plugins/$testPluginId") })
    doLast {
        val dir = generatedAssetsDir.get().asFile.resolve("plugins/$testPluginId")
        dir.mkdirs()
        File(dir, "plugin.json").writeText(
            """
            {
              "id": "$testPluginId",
              "name": "测试去广告",
              "version": "1.0.0",
              "kind": "ADDON",
              "parentId": "host.comic",
              "extensionPointId": "content.filter",
              "description": "验证 DEX 插件跨 classloader 装载链路",
              "author": "DockBox",
              "engine": "dex",
              "entryClass": "com.sasa.box.plugin.testfilter.TestFilterPlugin",
              "minKernel": "1.0.0"
            }
            """.trimIndent(),
            Charsets.UTF_8,
        )
    }
}

val buildTestPluginAssets = tasks.register("buildTestPluginAssets") {
    dependsOn(copyTestPluginAssets, genTestPluginManifest)
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        // 用 configureEach 避免任务尚未注册时报 UnknownTaskException
        tasks.matching { it.name == "merge${name}Assets" }.configureEach {
            dependsOn(buildTestPluginAssets)
        }
    }
}

android {
    sourceSets.getByName("main") {
        assets.directories += generatedAssetsDir.get().asFile.absolutePath
    }
}