# 插件仓库模板

> 这份文档描述 sasaBox 分仓库后的**插件仓库**结构。
> 主仓库保持 `:sasa-kernel` + `:app`，插件仓库独立维护各内容模块。

## 一、为什么要分

| 维度 | 单仓库 | 分仓库 |
|---|---|---|
| 主 APK 体积 | 含所有模块 | 只含内核 + 宿主 |
| 发版节奏 | 改一个源就要重发主程序 | 插件独立发版 |
| 第三方贡献 | 要 fork 整个主仓库 | 只需 fork 插件仓库 |
| CI 额度 | 共用 2000 分钟/月 | 各自 2000 分钟/月 |
| 内核接口稳定性 | 可以随便改 | 必须发版，需谨慎 |

**分仓库的代价**：内核接口一旦变动，插件仓库要跟着改依赖版本。
所以分仓库的前提是**内核接口基本稳定**。

## 二、插件仓库结构

```
sasaBox-plugins/
├── settings.gradle.kts
├── build.gradle.kts
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
├── market.json                      ← 插件市场索引
├── plugin-comic/                    漫画模块（主插件）
├── plugin-video/                    影视模块（主插件）
├── plugin-novel/                    小说模块（主插件）
├── plugin-music/                    音乐模块（主插件）
├── addon-translate/                 翻译子插件（挂 host.comic/novel）
├── addon-adblock/                   去广告子插件
└── .github/workflows/build.yml      构建并发布各插件包
```

## 三、settings.gradle.kts

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()

        // 方式 A：GitHub Packages（推荐）
        maven {
            url = uri("https://maven.pkg.github.com/TruE-aL/DockBox")
            credentials {
                username = System.getenv("GITHUB_ACTOR")
                password = System.getenv("GITHUB_TOKEN")
            }
        }

        // 方式 B：JitPack（零配置备选）
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "sasaBox-plugins"
include(":plugin-comic")
include(":plugin-video")
include(":plugin-novel")
include(":plugin-music")
include(":addon-translate")
include(":addon-adblock")
```

## 四、插件模块的 build.gradle.kts

```kotlin
plugins {
    alias(libs.plugins.android.library)   // 内置模块用 library
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.sasa.box.plugin.comic"
    compileSdk = 37

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    // ★ 关键：内核从远程仓库拿，不是 project(":sasa-kernel")
    compileOnly("com.sasa.box:sasa-kernel:0.1.0")
    // 或 JitPack：
    // compileOnly("com.github.TruE-aL.DockBox:sasa-kernel:0.1.0")

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.jsoup)
}
```

### 为什么是 `compileOnly` 而不是 `implementation`

插件最终会打进主 APK 的 `assets`，由 `DexClassLoader` 加载。
如果插件里也打进了 `SasaPlugin` 类的副本，就会出现：

```
宿主 classloader 里的 SasaPlugin  ≠  插件 classloader 里的 SasaPlugin
→ instance is SasaPlugin 判断为 false
→ 插件装载失败
```

所以内核类**必须**由宿主的 classloader 提供，插件只编译期引用。

## 五、market.json

```json
{
  "schemaVersion": 2,
  "updatedAt": "2027-01-02T00:00:00Z",
  "kernel": {
    "version": "1.0.0",
    "downloadUrl": "https://github.com/TruE-aL/DockBox/releases/latest"
  },
  "plugins": [
    {
      "id": "host.comic",
      "name": "漫画模块",
      "kind": "HOST",
      "contentType": "COMIC",
      "version": "1.6.0",
      "engine": "dex",
      "url": "https://github.com/TruE-aL/DockBox-plugins/releases/download/v1.0.0/plugin-comic-1.6.0.sasap",
      "size": 1843200,
      "sha256": "<64 位小写十六进制，安装时强制匹配>",
      "minKernel": "1.0.0",
      "parentId": null,
      "extensionPointId": null,
      "dependsOn": [],
      "permissions": ["network", "webview"],
      "signature": "ed25519:<可选展示标识>",
      "pubkeyId": "618343aac77a05df",
      "abis": ["arm64-v8a", "armeabi-v7a", "x86_64"],
      "extensionPoints": [
        {
          "id": "translate",
          "name": "翻译",
          "contract": "com.sasa.box.kernel.extension.StandardExtensions$Translator",
          "maxBindings": 1,
          "optional": true
        }
      ],
      "userTitle": "看漫画",
      "userBenefit": "装上后可以直接导入 Mihon 和 Legado 的漫画源",
      "userSteps": "1. 安装 2. 打开漫画标签 3. 导入源",
      "userNeed": "不需要另外配置",
      "group": "recommend",
      "icon": "https://…/comic.png"
    },
    {
      "id": "addon.comic.translate.baidu",
      "name": "百度翻译",
      "kind": "ADDON",
      "version": "1.0.0",
      "engine": "dex",
      "url": "https://…/addon.comic.translate.baidu-1.0.0.sasap",
      "size": 51200,
      "sha256": "…",
      "minKernel": "1.0.0",
      "parentId": "host.comic",
      "extensionPointId": "translate",
      "dependsOn": [],
      "permissions": ["network"],
      "extensionPoints": [],
      "userTitle": "看生肉不用愁",
      "userBenefit": "把日文漫画对白翻译成中文",
      "userSteps": "装上即可，在阅读页点翻译按钮",
      "userNeed": "需要百度翻译 API Key（免费申请）",
      "group": "optional"
    }
  ]
}
```

`minKernel` 是分仓库后**最关键**的字段：内核升级后据此拒绝加载不兼容的旧插件。

应用内市场默认读取 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`。schema 要点：

- 顶层 `schemaVersion`（当前支持 1..2）、`updatedAt`、可选 `kernel`；`plugins[]` 每项必需 `id/name/kind/version/url/sha256`。
- `url` 可以是绝对地址或相对索引所在目录的路径；下载与安装阶段都会强制校验 `sha256`（64 位十六进制）。
- `abis` 可选；非空时按设备 `Build.SUPPORTED_ABIS` 过滤。`minKernel` 按内核版本过滤。
- `permissions` / `signature` / `pubkeyId` 用于确认页与风险提示；包内 `SIGNATURE` 才是实际验签依据（规范见 `code-wiki/05-plugins.md` 5.5）。
- 插件包格式统一为 `.sasap`（`plugin.json` + `plugin.apk`/`classes.dex` + 资源），不再发布裸 `.apk` 作为插件包。
- 签名：CI 若配置 Secret `DOCKBOX_PLUGIN_SIGNING_KEY`（PKCS#8 PEM Ed25519），构建时用 `tools/sign-sasap` 为插件包追加 `SIGNATURE`；默认 `pubkeyId=618343aac77a05df`，公钥在 `DockBox-plugins/keys/plugin_signing_public.pem`。

## 六、构建与发布流程

### 主仓库（sasaBox）

```yaml
# .github/workflows/publish-kernel.yml
name: Publish Kernel
on:
  push:
    tags: ['v*']

jobs:
  publish:
    runs-on: ubuntu-latest
    permissions:
      contents: read
      packages: write
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 21 }
      - name: Publish to GitHub Packages
        run: ./gradlew :sasa-kernel:publish
        env:
          GITHUB_ACTOR: ${{ github.actor }}
          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
          ORG_GRADLE_PROJECT_sasaVersion: ${{ github.ref_name }}
```

### 插件仓库（sasaBox-plugins）

```yaml
# .github/workflows/build.yml
name: Build Plugins
on:
  push:
    branches: [main]
  workflow_dispatch:

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 21 }
      - name: Build all plugins
        run: ./gradlew assembleRelease
        env:
          GITHUB_ACTOR: ${{ github.actor }}
          GITHUB_TOKEN: ${{ secrets.GITHUB_TOKEN }}
      - uses: actions/upload-artifact@v4
        with:
          name: plugins
          path: '*/build/outputs/apk/release/*.apk'
```

## 七、迁移步骤（分仓库时执行）

1. 主仓库打 tag `v0.1.0`，Actions 自动把 `:sasa-kernel` 发到 GitHub Packages
2. 新建仓库 `TruE-aL/sasaBox-plugins`
3. 把 `plugin-comic` / `plugin-test-filter` 目录整体复制过去
4. 改依赖：`project(":sasa-kernel")` → `"com.sasa.box:sasa-kernel:0.1.0"`
5. 主仓库删掉 `plugin-*` 模块，`app` 改为从远程拉内核 AAR
6. 插件仓库 Actions 构建，产物作为 Release 附件
7. `market.json` 指向插件仓库的 Release 下载地址

## 八、现在还不需要分

当前状态：
- 内核接口仍在演进（`ContentSource` / `ExtensionPointDecl` 可能还会加字段）
- 只有漫画一个模块，分出去会让「改内核→发版→拉依赖→测插件」循环变得很慢

**建议的分仓时机**：漫画模块真实源验证通过 + 影视/小说模块至少有一个成型。

到那时内核接口趋于稳定，分仓才有收益。
