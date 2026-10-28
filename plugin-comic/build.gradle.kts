plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

/**
 * 漫画主插件模块。
 *
 * 这个模块的特殊之处：它**必须**提供 `eu.kanade.tachiyomi.*` 包下的类。
 *
 * 原因：Mihon 源插件是编译好的 Kotlin APK，里面的类会
 * `extends eu.kanade.tachiyomi.source.online.HttpSource`、
 * `import eu.kanade.tachiyomi.source.model.SManga`。
 * 当 DexClassLoader 加载这些类时，会通过父加载器（宿主）去找这些父类。
 * 找不到 → NoClassDefFoundError。
 *
 * 所以我们在漫画模块里重建一套 API 兼容层，包名类名完全一致。
 * 这样 Mihon 源 APK **零修改**即可被加载 —— 这就是"零格式转换"的实现方式。
 */
android {
    namespace = "com.sasa.box.plugin.comic"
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
    // ──────────────────────────────────────────────────────────
    // 内核依赖：单仓库开发用 project，分仓库后改成远程 AAR
    //
    // 切换方式：在 gradle.properties 里设
    //   sasaKernelFromRepo=true
    // 并把版本号填进 sasaKernelVersion
    //
    // 注意这里是 implementation 而不是 compileOnly：
    // plugin-comic 目前是**编译进主 APK** 的模块（不是外部 DEX 插件），
    // 内核类由 :app 提供，通过 implementation 正常传递即可。
    // 若将来改成独立 DEX 插件，必须换成 compileOnly。
    // ──────────────────────────────────────────────────────────
    if (providers.gradleProperty("sasaKernelFromRepo").orNull == "true") {
        val ver = providers.gradleProperty("sasaKernelVersion").orNull ?: "0.1.0"
        implementation("com.sasa.box:sasa-kernel:$ver")
    } else {
        implementation(project(":sasa-kernel"))
    }

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
    testImplementation(libs.junit)
}