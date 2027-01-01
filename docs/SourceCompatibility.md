# 真实源兼容清单

> 基线：`main@d86454b`（2027-01-01）。本清单用于记录三生态真实源的真机验证结果；
> 未勾选的项目保持「未验证」，不得在市场/README 中标注为已验证。

## 使用方式

1. 真机安装 nightly：主 APK + 对应版本的 `plugin-comic_*.sasap` / `plugin-novel_*.sasap`。
2. 每个生态至少选择 3 个来源不同的真实源，逐项验证并在表格中打勾：
   - 主页 / 发现、搜索、详情、章节列表、取图或正文阅读、登录或源设置（如该源提供）。
3. 失败时在「备注」记录源版本、错误现象，并附 `logcat -s DockBox/Plugin DockBox/DexLoader` 摘要。
4. 涉及 JMComic 等图片切片加密的源，需额外确认图片顺序与文字气泡无错位。

## Mihon 兼容层

| 源 APK 名称 | 版本 | 语言 | 主页 | 搜索 | 详情 | 章节 | 内容/取图 | 设置/登录 | 备注 |
|---|---|---|---|---|---|---|---|---|---|
|  |  |  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |  |  |

## Venera JS 源（官方 `venera-configs`）

| 源 key / 名称 | 版本 | 发现 | 搜索 | 详情 | 章节 | 内容/取图 | 设置/登录 | 备注 |
|---|---|---|---|---|---|---|---|---|
|  |  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |  |

## Legado 书源

| 书源名称 | 规则数/类型 | 搜索 | 详情 | 目录 | 正文 | @js / jsLib | 备注 |
|---|---|---|---|---|---|---|---|
|  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |

## 影视（CatVod / hipy）

| 源名称 | 版本/类型 | 首页 | 分类 | 搜索 | 详情 | 播放 | 备注 |
|---|---|---|---|---|---|---|---|
|  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |
|  |  |  |  |  |  |  |  |

## 自动化冒烟

- JVM 单测：`:sasa-kernel:testDebugUnitTest`、`:plugin-comic:testDebugUnitTest`、`:plugin-novel:testDebugUnitTest`。
- 真机/模拟器 instrumented 冒烟：`app/src/androidTest/.../DockBoxSmokeTest.kt`
  （CI `instrumented` job 已用 GitHub 免费 emulator runner 在 x86_64 API 35 运行 `:app:connectedDebugAndroidTest`；本地真机同样可执行 `./gradlew :app:connectedDebugAndroidTest`）：
  - 内核初始化 + 内置 HOST 安装断言。
  - 消费闭环存储：书架 / 历史 / 进度写入后可读、可移除。
  - 完整真机源验证仍按上表人工执行；依赖隔离（DexClassLoader 行为差异）必须在真机断言。
