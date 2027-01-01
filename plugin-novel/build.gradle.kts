plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

/**
 * 小说主插件模块。
 *
 * 以独立 `.sasap` 插件包分发（plugin.json + plugin.apk），不内置进主 APK。
 * 宿主通过 DexClassLoader 加载其中的 `NovelHostPlugin`。
 */
android {
    namespace = "com.sasa.box.plugin.novel"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.sasa.box.plugin.novel"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = 1
        versionName = "2.0.0"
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
        // Rhino 的 NativeDate 使用 java.time；minSdk 24/25 需要脱糖
        isCoreLibraryDesugaringEnabled = true
    }

    // 只要 dex，不要资源处理开销
    buildFeatures {
        buildConfig = false
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }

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

    // 宿主 classloader 已提供：协程、Gson、Jsoup、OkHttp
    compileOnly(libs.kotlinx.coroutines.android)
    compileOnly(libs.gson)
    compileOnly(libs.jsoup)
    compileOnly(libs.okhttp)

    // Legado 规则引擎专属运行期依赖：随 .sasap 打进插件 APK，不占用宿主体积
    implementation(libs.rhino)
    implementation(libs.json.path)
    implementation(libs.jsoup.xpath) {
        // jsoup 由宿主 classloader 提供，避免插件内再打一份
        exclude(group = "org.jsoup")
    }
    implementation(libs.commons.lang3)
    implementation(libs.antlr4.runtime)
    implementation(libs.slf4j.api)
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    testImplementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.gson)
    testImplementation(libs.jsoup)
    testImplementation(libs.okhttp)
    testImplementation(libs.junit)
}

/**
 * 产出可手动导入的 `.sasap` 包（plugin.json + plugin.apk）。
 * 产物：plugin-novel/build/outputs/sasap/plugin-novel.sasap
 */
val packageSasap = tasks.register<Zip>("packageSasap") {
    group = "build"
    description = "Package novel host plugin as .sasap for SAF import"
    dependsOn("assembleDebug")
    archiveFileName.set("plugin-novel.sasap")
    destinationDirectory.set(layout.buildDirectory.dir("outputs/sasap"))
    from(layout.buildDirectory.dir("outputs/apk/debug")) {
        include("*.apk")
        rename { "plugin.apk" }
    }
    from(layout.projectDirectory.file("plugin.json"))
}
