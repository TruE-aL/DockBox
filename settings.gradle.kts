import org.gradle.api.initialization.resolve.RepositoriesMode

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.aliyun.com/repository/public")
        maven("https://maven.aliyun.com/repository/releases")
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        // 仅 Robolectric / Roborazzi 走 Google 的 Maven Central 镜像，规避仓库 429 限流。
        maven {
            name = "GoogleMavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            content {
                includeGroup("org.robolectric")
                includeGroup("io.github.takahirom.roborazzi")
            }
        }
        google()
        mavenCentral()
        maven("https://maven.aliyun.com/repository/public")
        maven("https://maven.aliyun.com/repository/releases")

        // DockBox 内核的远程分发源。
        // 分仓库后插件从这里拉 sasa-kernel，而不是 project(":sasa-kernel")。
        // 只在提供了凭据时才注册，避免本地无凭据时构建失败。
        val gprUser = System.getenv("GITHUB_ACTOR")
            ?: providers.gradleProperty("gpr.user").orNull
        val gprKey = System.getenv("GITHUB_TOKEN")
            ?: providers.gradleProperty("gpr.key").orNull
        if (gprUser != null && gprKey != null) {
            maven {
                name = "DockBoxKernel"
                url = uri("https://maven.pkg.github.com/TruE-aL/DockBox")
                credentials {
                    username = gprUser
                    password = gprKey
                }
                content {
                    includeGroup("com.sasa.box")
                }
            }
        }
    }
}

rootProject.name = "DockBox"

// 内核：不含任何内容能力，可被多个前端复用
include(":sasa-kernel")

// 插件主题桥接：只含从 MaterialTheme.colorScheme 派生的不可变快照（零 Compose 依赖）
include(":plugin-ui-bridge")

// Python 运行时：轻量 API/AIDL 契约模块
include(":runtime-python-api")
// 独立侧载的 Python 运行时 APK（Chaquopy 只在这里应用，不再打进主 App）
include(":runtime-python")

// 主程序：插件宿主 + UI 骨架
include(":app")

// 内容主插件（host.comic / host.novel）已迁出到独立仓库 TruE-aL/DockBox-plugins，
// 从 GitHub Packages 拉取 com.sasa.box:sasa-kernel:0.1.0 构建，不再随主仓编译。

// 影视模块：归零box (peekpro) 逆向还原，依赖内置 Python 运行时服务跑 hipy 源
include(":plugin-video-zero")
// Python 运行时源码：归零box 明文重建（不含 Chaquopy 插件，见其 build.gradle.kts）
include(":pyramid")
// 示例子插件：验证 DEX 跨 classloader 装载
include(":plugin-test-filter")
// 示例主插件：验证外部 DEX HOST 热插拔（安装/卸载即时生效）
include(":plugin-test-host")
