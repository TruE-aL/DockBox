plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    `maven-publish`
}

/**
 * DockBox 内核。
 *
 * 这是**唯一**需要跨仓库分发的模块：插件仓库要依赖它才能编译。
 *
 * 发布方式有两种，任选其一：
 * 1. GitHub Packages（推荐，主仓库 Actions 自动发）
 *    implementation("com.sasa.box:sasa-kernel:0.1.0")
 * 2. JitPack（零配置，从 git tag 自动构建）
 *    implementation("com.github.TruE-aL.DockBox:sasa-kernel:0.1.0")
 */
android {
    namespace = "com.sasa.box.kernel"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    // 用 api 而非 implementation：插件编译时需要看到这些类型
    // （ContentSource 签名里用不到，但 SourceConfig.extra 等是 Map<String,String>
    //  这类标准库类型，而 coroutines 的 suspend 需要运行时可解析）
    api(libs.kotlinx.coroutines.android)
    api(libs.gson)
    api(libs.okhttp)

    // Ed25519 验签：minSdk 24 不能依赖 API 33+ 的系统 Ed25519，使用 BouncyCastle lightweight API
    implementation(libs.bouncycastle)

    testImplementation(libs.junit)
}

// ────────────────────────────────────────────────────────────────
// 发布配置
//
// 通过环境变量控制：
//   GITHUB_ACTOR / GITHUB_TOKEN  → 发到 GitHub Packages
//   sasaVersion                  → 版本号，默认取 gradle.properties 里的值
// ────────────────────────────────────────────────────────────────

val sasaVersion: String = (findProperty("sasaVersion") as String?) ?: "0.1.0"

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                groupId = "com.sasa.box"
                artifactId = "sasa-kernel"
                version = sasaVersion

                pom {
                    name.set("DockBox Kernel")
                    description.set("DockBox 插件内核：插件树、扩展点、DEX 加载器")
                    url.set("https://github.com/TruE-aL/DockBox")
                    licenses {
                        license {
                            name.set("AGPL-3.0")
                            url.set("https://www.gnu.org/licenses/agpl-3.0.txt")
                        }
                    }
                }
            }
        }

        repositories {
            maven {
                name = "GitHubPackages"
                url = uri("https://maven.pkg.github.com/TruE-aL/DockBox")
                credentials {
                    username = System.getenv("GITHUB_ACTOR") ?: (findProperty("gpr.user") as String?)
                    password = System.getenv("GITHUB_TOKEN") ?: (findProperty("gpr.key") as String?)
                }
            }
        }
    }
}