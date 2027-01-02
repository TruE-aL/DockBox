import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val appVersionName: String = providers.gradleProperty("appVersionName").orNull
    ?.takeIf { it.isNotBlank() } ?: "0.3.0"

/**
 * 单调递增的 versionCode：major*1_000_000 + minor*10_000 + patch*100。
 * v0.2.0 → 20000，v0.2.1 → 20100，v0.3.0 → 30000，保证热修复高于 v0.2.0。
 * runtime-python 使用同一公式（见 runtime-python/build.gradle.kts 与 PythonRuntimeProbe）。
 */
fun semanticVersionCode(name: String): Int {
    val core = name.trim().removePrefix("v").substringBefore("-").substringBefore("+")
    val parts = core.split(".").map { it.toIntOrNull() ?: 0 }
    val major = parts.getOrElse(0) { 0 }
    val minor = parts.getOrElse(1) { 0 }
    val patch = parts.getOrElse(2) { 0 }
    return major * 1_000_000 + minor * 10_000 + patch * 100
}

val appVersionCode: Int = providers.gradleProperty("appVersionCode").orNull
    ?.toIntOrNull() ?: semanticVersionCode(appVersionName)

val androidTestBuildType: String = providers.gradleProperty("androidTestBuildType").orNull
    ?.takeIf { it.isNotBlank() } ?: "debug"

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
        versionCode = appVersionCode
        versionName = appVersionName
        multiDexEnabled = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Chaquopy 已拆分到独立侧载的运行时 APK（:runtime-python），
        // 主 App 不再包含 CPython 原生库。
        // QuickJS 与 zstd-kmp 的 Android AAR 均提供 arm64-v8a / armeabi-v7a / x86 / x86_64，
        // 保留 x86_64 以便 CI 用免费 emulator runner 跑 instrumented 冒烟。
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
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

    // CI 默认跑 debug 冒烟；Release ABI 设备回归通过 -PandroidTestBuildType=release 切换。
    testBuildType = androidTestBuildType

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("dockbox") ?: signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // 正式发布由 CI Secrets 提供固定签名；未配置时退回 debug 签名，
            // 仅用于本地/模拟器验证 Release 混淆产物，不影响正式发布签名流程。
            signingConfig = signingConfigs.findByName("dockbox") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            testProguardFiles("test-proguard-rules.pro")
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

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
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
    implementation(project(":plugin-ui-bridge"))
    // Python 运行时服务契约（AIDL + 接口），实际运行时在独立侧载 APK 中
    implementation(project(":runtime-python-api"))
    implementation(project(":plugin-video-zero"))

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.gson)
    // Mihon 扩展运行期依赖（由宿主 classloader 提供给外部漫画插件）：
    // - zstd-kmp 需要随已安装 APK 分发 native 库，部分真实扩展会直接引用 okhttp3.zstd.Zstd
    // - jsoup 同时供漫画/小说插件使用
    // - androidx.preference 依赖宿主资源表，不能放进无资源的 DEX 插件
    // - kotlinx-serialization：lifecycle-viewmodel-compose 会传递带入旧版 core（1.7.x），
    //   而真实 Mihon 扩展用较新的编译器插件生成 serializer；父加载器优先加载宿主里的旧版 core
    //   会触发 GeneratedSerializer.typeParametersSerializers() 的 AbstractMethodError。
    //   这里显式对齐 plugin-comic 的版本，保证宿主/插件/扩展看到同一份 core + json。
    // - QuickJS native 库不能从可写数据目录 dlopen，只能随已安装 APK 分发；
    //   漫画插件专属的 rxjava / brotli/logging 等已移到 plugin-comic 自身
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp.zstd)
    implementation(libs.jsoup)
    implementation(libs.androidx.preference)
    // Venera JS 源引擎：宿主提供 QuickJS native 与 Java 封装，漫画插件经父 classloader 使用
    implementation(libs.quickjs.wrapper.android)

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
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.androidx.compose.ui.tooling.preview)

    // JVM 单测：市场索引解析 / 过滤 / 依赖闭包 / HTTP 缓存与下载校验
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.robolectric.nativeruntime)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    androidTestImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
}

// Robolectric 离线运行：预取 SDK 34 的 android-all-instrumented，避免测试时访问 Maven Central。
val robolectricDeps by configurations.creating
dependencies {
    robolectricDeps("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    robolectricDeps(libs.robolectric.nativeruntime)
}

val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val copyRobolectricDeps = tasks.register<Copy>("copyRobolectricDeps") {
    from(robolectricDeps)
    into(robolectricDepsDir)
}

val screenshotsBaselineDir = layout.projectDirectory.dir("src/test/resources/screenshots")
val screenshotsOutputDir = layout.buildDirectory.dir("outputs/screenshots")

tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricDeps)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
    systemProperty("screenshots.baselineDir", screenshotsBaselineDir.asFile.absolutePath)
    systemProperty("screenshots.outputDir", screenshotsOutputDir.get().asFile.absolutePath)
    systemProperty(
        "screenshots.record",
        providers.gradleProperty("screenshots.record").orNull ?: "false",
    )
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

// 示例 HOST 插件：验证外部 DEX 主插件的安装 / 卸载热插拔
val testHostPluginId = "host.test"
val generatedHostAssetsDir = layout.buildDirectory.dir("generated/testHostPluginAssets")

val copyTestHostAssets = tasks.register<Copy>("copyTestHostAssets") {
    dependsOn(":plugin-test-host:assembleDebug")
    from(rootProject.layout.projectDirectory.dir("plugin-test-host/build/outputs/apk/debug")) {
        include("*.apk")
        rename { "plugin.apk" }
    }
    from(rootProject.layout.projectDirectory.file("plugin-test-host/plugin.json"))
    into(generatedHostAssetsDir.map { it.dir("plugins/$testHostPluginId") })
}

val buildTestHostAssets = tasks.register("buildTestHostAssets") {
    dependsOn(copyTestHostAssets)
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar { it.uppercase() }
        // 用 configureEach 避免任务尚未注册时报 UnknownTaskException
        tasks.matching { it.name == "merge${name}Assets" }.configureEach {
            dependsOn(buildTestPluginAssets, buildTestHostAssets)
        }
    }
}

android {
    sourceSets.getByName("main") {
        assets.directories += generatedAssetsDir.get().asFile.absolutePath
        assets.directories += generatedHostAssetsDir.get().asFile.absolutePath
    }
}