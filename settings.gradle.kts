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
        google()
        mavenCentral()
        maven("https://maven.aliyun.com/repository/public")
        maven("https://maven.aliyun.com/repository/releases")
    }
}

rootProject.name = "sasaBox"

// 内核：不含任何内容能力，可被多个前端复用
include(":sasa-kernel")

// 主程序：插件宿主 + UI 骨架
include(":app")

// 内容模块插件
include(":plugin-comic")

// 示例子插件：验证 DEX 跨 classloader 装载
include(":plugin-test-filter")