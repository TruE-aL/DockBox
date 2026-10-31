plugins {
    alias(libs.plugins.android.library)
    // ⚠️ 本模块【不】应用 Chaquopy 插件。
    //
    // 原因：Chaquopy 官方硬约束 —— 全 app 只能有一个模块应用它。
    // 本项目里该名额由 :plugin-video-zero 占用（它需要 Chaquopy 来跑 pyc）。
    //
    // 本模块的定位是：**纯 Python 源码仓库**（明文 .py），
    // 由 :plugin-video-zero 的 Chaquopy 运行时通过 srcDir 引入。
    // 这样既避免插件冲突，又能让重建代码参与实际运行。
    //
    // 若要单独验证本模块，见 reconstruction/README.md 的本地测试方式。
}

android {
    namespace = "com.undcover.freedom.pyramid"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }

    buildTypes {
        debug {
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        // 本模块只打包 Python 源码 assets，没有 Java/Kotlin 代码，
        // 不需要 core library desugaring。
        // （启用它会强制所有依赖方 app 也开启，造成不必要的耦合）
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // 把 Python 源码作为资源打包，供 plugin-video-zero 在运行时读取
    sourceSets {
        getByName("main") {
            assets.srcDirs("src/python")
        }
    }
}

dependencies {
    // 无依赖：本模块只是 Python 源码的容器
}
