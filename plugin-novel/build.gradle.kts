plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.sasa.box.plugin.novel"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21) } }

dependencies {
    implementation(project(":sasa-kernel"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.gson)
    implementation(libs.jsoup)
    implementation(libs.okhttp)
    // Legado 规则引擎：Rhino JS + JsonPath + XPath
    implementation(libs.rhino)
    implementation(libs.json.path)
    implementation(libs.jsoup.xpath)
    implementation(libs.commons.lang3)
    implementation(libs.antlr4.runtime)
    implementation(libs.slf4j.api)
    testImplementation(libs.junit)
}
