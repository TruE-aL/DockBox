plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

/**
 * DockBox 设计系统模块：Calm（移植自 Breeze，MPL-2.0）。
 *
 * 只包含主题令牌、组件与画廊，不依赖 sasa-kernel / 任何业务逻辑。
 * 宿主 implementation 引入；插件可 compileOnly 共享宿主 classloader 里的类。
 *
 * Portions derived from Breeze (MPL-2.0) and Mihon (Apache-2.0).
 */
android {
    namespace = "com.sasa.box.ui.calm"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        // sasa-ui 是宿主向外部 DEX 插件暴露的 Compose UI ABI 容器：保留公开 Calm API
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    api(platform(libs.androidx.compose.bom))
    api(libs.androidx.compose.ui)
    api(libs.androidx.compose.foundation)
    api(libs.androidx.compose.material3)
    api(libs.androidx.compose.material.icons.extended)
    api(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.robolectric.nativeruntime)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}

// 截图测试与 Robolectric NATIVE 图形：预取 SDK 34 与 native runtime，离线运行避免测试时拉 Maven Central。
val robolectricDeps by configurations.creating
dependencies {
    robolectricDeps("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    robolectricDeps(libs.robolectric.nativeruntime)
}

val robolectricDepsDir = layout.buildDirectory.dir("robolectric-deps")
val copyRobolectricDeps = tasks.register<Copy>("copyRobolectricDeps") {
    from(robolectricDeps)
    into(robolectricDepsDir)
}

val screenshotsBaselineDir = layout.projectDirectory.dir("src/test/resources/screenshots")
val screenshotsOutputDir = layout.buildDirectory.dir("outputs/screenshots")

tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricDeps)
    systemProperty("robolectric.offline", "true")
    systemProperty("robolectric.dependency.dir", robolectricDepsDir.get().asFile.absolutePath)
    systemProperty("screenshots.baselineDir", screenshotsBaselineDir.asFile.absolutePath)
    systemProperty("screenshots.outputDir", screenshotsOutputDir.get().asFile.absolutePath)
    systemProperty(
        "screenshots.record",
        providers.gradleProperty("screenshots.record").orNull ?: "false",
    )
}

val sasaUiVersion: String = (findProperty("sasaUiVersion") as String?) ?: "0.1.0"

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                groupId = "com.sasa.box"
                artifactId = "sasa-ui"
                version = sasaUiVersion
                pom {
                    name.set("DockBox UI")
                    description.set("DockBox Calm 设计系统组件库")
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
