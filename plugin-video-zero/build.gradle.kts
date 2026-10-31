plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    // Chaquopy：嵌入式 CPython，与归零box 同款方案。
    //
    // ⚠️ 重要约束（来自 Chaquopy 官方文档）：
    //   "The Chaquopy plugin can only be used in one module per app:
    //    either in the app module, or in exactly one library module."
    //
    // 我们选择放在这个 library 模块里，而不是 app 模块，理由：
    //   1. Python 运行时是 video-zero 模块的私有实现细节
    //   2. 保持 app 模块干净（app 只做宿主 + UI）
    //   3. 分仓库时，这个模块可以带 Chaquopy 一起独立
    //
    // 代价：abiFilters 必须由宿主 app 的 defaultConfig 声明
    //       （Chaquopy 会读取最终 application 模块的 ABI 设置）。
    alias(libs.plugins.chaquopy)
}

android {
    namespace = "com.sasa.box.plugin.zero"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()

        // Chaquopy 的 Python 解释器是原生组件，必须声明 ABI。
        // 文档说 library 模块里也必须有这个设置（否则报
        // "Chaquopy requires ndk.abiFilters"）。
        //
        // 只留 arm64-v8a：
        //   * 用户目标明确是手机端（排除 TV/模拟器）
        //   * 每多一个 ABI 会多几 MB，且 Python 3.12+ 已不支持 32 位
        //   * 若需要模拟器调试，临时加 "x86_64" 即可
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    sourceSets {
        getByName("main") {
            // hipy 的 pyc 原封不动打进 assets（不做任何转换）
            // 这里放的是「运行时资源」，不是 Python 源码
            assets.srcDirs("src/main/python-assets")
        }
    }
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
            // 我们自己的 Python 桥接代码（非 hipy 的 pyc）
            srcDir("src/main/python")

            // ── 归零box Python 层的明文重建（从 :pyramid 引入）──
            //
            // 这是本项目的核心成果：把原本只有 pyc 的 7 个模块中的
            // base/spider、base/htmlParser、base/localProxy 用行为等价的
            // 明文 .py 重建出来，从而摆脱对原作者字节码的依赖。
            //
            // 详见 zerobox-reverse 仓库的 reconstruction/ 目录。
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
    implementation(project(":sasa-kernel"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
}