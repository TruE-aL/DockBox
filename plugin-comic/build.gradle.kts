plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

/**
 * 漫画主插件模块。
 *
 * 以独立 `.sasap` 插件包分发（plugin.json + plugin.apk），不内置进主 APK。
 * 宿主通过 DexClassLoader 加载其中的 `ComicHostPlugin`。
 *
 * 这个模块的特殊之处：它**必须**提供 `eu.kanade.tachiyomi.*` 包下的类。
 *
 * 原因：Mihon 源插件是编译好的 Kotlin APK，里面的类会
 * `extends eu.kanade.tachiyomi.source.online.HttpSource`、
 * `import eu.kanade.tachiyomi.source.model.SManga`。
 * 当 DexClassLoader 加载这些类时，会通过父加载器（漫画插件的 classloader）去找这些父类。
 * 找不到 → NoClassDefFoundError。
 *
 * 所以我们在漫画模块里重建一套 API 兼容层，包名类名完全一致。
 * 这样 Mihon 源 APK **零修改**即可被加载 —— 这就是"零格式转换"的实现方式。
 */
android {
    namespace = "com.sasa.box.plugin.comic"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sasa.box.plugin.comic"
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
    // 由 DexClassLoader 加载，内核类只能由宿主 classloader 提供。
    // 打进插件里会出现「两个 SasaPlugin 类」导致类型判断失败。
    // ──────────────────────────────────────────────────────────
    if (providers.gradleProperty("sasaKernelFromRepo").orNull == "true") {
        val ver = providers.gradleProperty("sasaKernelVersion").orNull ?: "0.1.0"
        compileOnly("com.sasa.box:sasa-kernel:$ver")
        testImplementation("com.sasa.box:sasa-kernel:$ver")
    } else {
        compileOnly(project(":sasa-kernel"))
        testImplementation(project(":sasa-kernel"))
    }

    // 宿主 classloader 已提供这些库：协程、OkHttp、Jsoup、RxJava、
    // kotlinx-serialization、androidx.preference（扩展用到的 API 类型）
    compileOnly(libs.kotlinx.coroutines.android)
    compileOnly(libs.okhttp)
    compileOnly(libs.jsoup)
    compileOnly(libs.rxjava)
    compileOnly(libs.kotlinx.serialization.json)
    compileOnly(libs.androidx.preference)
    // QuickJS Java 封装：native 库与 QuickJSLoader 在宿主 APK 中初始化，
    // 插件仅通过宿主 classloader 使用 com.whl.quickjs.wrapper.* 类。
    compileOnly(libs.quickjs.wrapper.java)
    testImplementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.okhttp)
    testImplementation(libs.jsoup)
    testImplementation(libs.rxjava)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.androidx.preference)
    testImplementation(libs.quickjs.wrapper.java)
    testImplementation(libs.junit)
}

/**
 * 产出可手动导入的 `.sasap` 包（plugin.json + plugin.apk）。
 * 产物：plugin-comic/build/outputs/sasap/plugin-comic.sasap
 */
val packageSasap = tasks.register<Zip>("packageSasap") {
    group = "build"
    description = "Package comic host plugin as .sasap for SAF import"
    dependsOn("assembleDebug")
    archiveFileName.set("plugin-comic.sasap")
    destinationDirectory.set(layout.buildDirectory.dir("outputs/sasap"))
    from(layout.buildDirectory.dir("outputs/apk/debug")) {
        include("*.apk")
        rename { "plugin.apk" }
    }
    from(layout.projectDirectory.file("plugin.json"))
}
