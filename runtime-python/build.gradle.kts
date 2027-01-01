plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    // Chaquopy：嵌入式 CPython，与归零box 同款方案。
    //
    // ⚠️ 重要约束（来自 Chaquopy 官方文档）：
    //   "The Chaquopy plugin can only be used in one module per app:
    //    either in the app module, or in exactly one library module."
    //
    // 本模块的定位是「内置运行时服务」，不是插件：
    //   1. CPython 解释器与 pyc 在编译期打进 APK
    //   2. 不参与插件树，不能被安装 / 卸载 / 启停
    //   3. 通过 PythonRuntimeService 暴露给 HOST 插件（如 host.video）
    //
    // 代价：abiFilters 必须由宿主 app 的 defaultConfig 声明
    //       （Chaquopy 会读取最终 application 模块的 ABI 设置）。
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "com.sasa.box.runtime.python"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()

        // Chaquopy 的 Python 解释器是原生组件，必须声明 ABI。
        // 只留 arm64-v8a：每多一个 ABI 会多几 MB。
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // hipy 的 pyc 原封不动放在 src/main/assets/python-assets 下，
    // 由默认 assets 源集打包到 APK 的 assets/python-assets/，
    // 运行时由 ChaquopyPythonRuntime 解压到私有目录再交给 import。
}

chaquopy {
    defaultConfig {
        // 必须与 pyc 的 magic 匹配：a70d0d0a = Python 3.11
        // 版本不符时 marshal 解析会失败（IndexError / bad marshal data）
        version = "3.11"

        pip {
            // ── 说明 ─────────────────────────────────────────────
            // 原封不动照抄归零box 的 requirements.txt 会失败：
            // Chaquopy 只支持有 Android wheel 的包，且必须是 arm64-v8a。
            //
            // 已剔除的包及其替代方案（都不影响功能）：
            //   ujson   → hipy 的 htmlParser.pyc 里有 `try: import ujson
            //             except ImportError: import json` 的降级分支，
            //             用标准库 json 即可，只是稍慢
            //   json5   → 解析带注释的 JSON5，源不常用；需要时用纯 Python 版
            //   jinja2  → 模板引擎，hipy 源极少用；用到再说
            //
            // 保留的包都已确认有 Android wheel 或为纯 Python：
            // ─────────────────────────────────────────────────────
            install("requests>=2.31,<2.33")   // 纯 Python
            install("urllib3>=2.0,<2.4")      // 纯 Python
            install("beautifulsoup4")          // 纯 Python
            install("lxml")                    // 原生，Chaquopy 有预编译 wheel
            install("pycryptodome")            // 原生，Chaquopy 有预编译 wheel
            install("pyquery")                 // 纯 Python（依赖 lxml）
            install("cssselect<1.4.0")         // 纯 Python
            install("jsonpath-ng")             // 纯 Python，提供 JSONPath 查询
            // 注意：hipy 源码 import 的是 `jsonpath`（老包，无 Android wheel）。
            // 我们在 src/main/python/jsonpath.py 放了一个 shim，
            // 把 jsonpath-ng 的能力包装成 hipy 期望的 jsonpath(expr, data) 形式。
            install("cachetools<6.0.0")        // 纯 Python，hipy 用来做缓存
        }
    }

    sourceSets {
        getByName("main") {
            // 运行时桥接代码（zero_bridge.py / jsonpath.py）
            srcDir("src/main/python")

            // ── 归零box Python 层的明文重建（从 :pyramid 引入）──
            //
            // 把原本只有 pyc 的 base/spider、base/htmlParser、base/localProxy
            // 用行为等价的明文 .py 重建出来，作为兼容性兜底。
            srcDir("../pyramid/src/python")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    api(project(":sasa-kernel"))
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
