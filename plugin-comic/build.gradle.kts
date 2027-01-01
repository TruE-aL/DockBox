plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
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
        compose = true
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

    // 宿主 classloader 已提供这些库/资源：协程、OkHttp、Jsoup（随内置小说插件进入宿主）、
    // androidx.preference（依赖宿主资源表）、Compose 运行时（插件内置阅读器只编译期引用）。
    compileOnly(libs.kotlinx.coroutines.android)
    compileOnly(libs.okhttp)
    compileOnly(libs.jsoup)
    compileOnly(libs.androidx.preference)
    compileOnly(platform(libs.androidx.compose.bom))
    // Compose 各库的 POM 把 runtime 等依赖标为 runtime scope，
    // compileOnly 不会自动带入，需要显式列出编译器/源码用到的构件。
    compileOnly("androidx.compose.runtime:runtime")
    compileOnly("androidx.compose.runtime:runtime-saveable")
    compileOnly(libs.androidx.compose.ui)
    compileOnly("androidx.compose.ui:ui-graphics")
    compileOnly("androidx.compose.ui:ui-text")
    compileOnly("androidx.compose.ui:ui-unit")
    compileOnly("androidx.compose.ui:ui-geometry")
    compileOnly(libs.androidx.compose.foundation)
    compileOnly("androidx.compose.foundation:foundation-layout")
    compileOnly("androidx.compose.material:material-icons-core")
    compileOnly(libs.androidx.compose.material3)
    compileOnly(libs.androidx.compose.material.icons.extended)
    // 漫画插件专属运行期依赖：随 .sasap 打进插件 APK，不再占用宿主体积
    implementation(libs.rxjava)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.serialization.json.okio) {
        // okio 由宿主 OkHttp 提供，避免插件里再带一份旧版本
        exclude(group = "com.squareup.okio")
    }
    implementation(libs.okhttp.brotli) {
        // OkHttp 核心由宿主 classloader 提供，只把 brotli 拦截器打进插件
        exclude(group = "com.squareup.okhttp3")
    }
    implementation(libs.okhttp.logging) {
        exclude(group = "com.squareup.okhttp3")
    }
    // QuickJS Java 封装：native 库与 QuickJSLoader 在宿主 APK 中初始化，
    // 插件仅通过宿主 classloader 使用 com.whl.quickjs.wrapper.* 类。
    compileOnly(libs.quickjs.wrapper.java)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation("androidx.compose.runtime:runtime")
    testImplementation("androidx.compose.runtime:runtime-saveable")
    testImplementation(libs.androidx.compose.ui)
    testImplementation("androidx.compose.ui:ui-graphics")
    testImplementation("androidx.compose.ui:ui-text")
    testImplementation("androidx.compose.ui:ui-unit")
    testImplementation("androidx.compose.ui:ui-geometry")
    testImplementation(libs.androidx.compose.foundation)
    testImplementation("androidx.compose.foundation:foundation-layout")
    testImplementation("androidx.compose.material:material-icons-core")
    testImplementation(libs.androidx.compose.material3)
    testImplementation(libs.androidx.compose.material.icons.extended)
    testImplementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.okhttp)
    testImplementation(libs.jsoup)
    testImplementation(libs.rxjava)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.kotlinx.serialization.json.okio)
    testImplementation(libs.okhttp.brotli)
    testImplementation(libs.okhttp.logging)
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
