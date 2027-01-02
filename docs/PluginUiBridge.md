# DockBox 插件 UI 桥接（Plugin UI Bridge）

> 状态：**P3.0 API 提案 / 待确认**（Phase 3 第一步，尚未实现代码）。
>
> 目标：在不修改内核、不强制插件换肤的前提下，让外部 DEX 插件**自愿**接入宿主 Calm 主题与组件，
> 同时保证完全自绘插件与旧插件零依赖、零回归。

---

## 1. 设计原则

1. **稳定 View 挂载契约优先**：插件 UI 入口仍然由内核既有
   `HostDockProvider` / `HostUiProvider` / `HostContentViewProvider` / `HostDockViewLifecycle`
   返回原生 `View`；本次不新增、不改签名、不要求插件实现新接口。
2. **可选 UI 库**：`sasa-ui` 的 Calm 组件以 `compileOnly` 形式暴露给插件编译，
   运行时由宿主 classloader 提供；不接入 Calm 的插件不受任何影响，`.sasap` 也不打包 `sasa-ui` / Compose 类。
3. **显式主题桥**：插件必须主动调用 `DockBoxPluginTheme` 或读取 `PluginThemeSnapshot` 才获得宿主主题；
   宿主不做 View 树遍历、不反射插件内部、不强制替换背景/文字色。
4. **不可变原生主题快照**：跨边界传递的是只含基础类型的 `PluginThemeSnapshot` data class（全部 `val`），
   原生 View 插件无需触碰 Compose 类型即可读取宿主色值；快照由宿主在每次 `CalmTheme` 求值后更新。
5. **读取时机明确**：快照是"打开时读取"的语义，不提供实时主题流，也不自动重绘已创建的插件 View。

### 插件四种接入模式

| 模式 | 说明 | 依赖 | 典型实现 |
|---|---|---|---|
| 0. 零 UI | 不提供自定义 View，使用宿主默认界面 | 无 | 无 `HostUiProvider` 的源插件 |
| 1. 完全自绘 | 返回自有 View，自定义配色/控件，不接入 Calm | 无 | 现有 `plugin-test-host`、旧版漫画/小说插件 |
| 2. 只取主题 | 原生 View 读取 `PluginThemeSnapshot.current` 的 ARGB，自行绘制控件 | `compileOnly` sasa-ui（或反射） | 小说阅读器顶/底栏 |
| 3. 使用组件 | Compose 插件用 `DockBoxPluginTheme` + Calm 组件，或原生 View 用 `createPluginComposeView` | `compileOnly` sasa-ui | 新版漫画阅读器工具栏/按钮 |

模式 0/1 永远是合法选项；模式 2/3 属于 opt-in，接入者接受下文 ABI 版本约束。
所有模式都共享同一套 `createXxxView(context)` 挂载与 `HostDockViewLifecycle.onRelease()` 释放约定。

---

## 2. 公开 API 草案

包名：`com.sasa.box.ui.calm.bridge`（归属 `sasa-ui` 模块，宿主 `implementation`，插件 `compileOnly`）。

### 2.1 原生主题快照与当前主题（零 Compose 依赖）

```kotlin
package com.sasa.box.ui.calm.bridge

data class PluginThemeSnapshot(
    val isDark: Boolean,
    val isAmoled: Boolean,
    val densityId: String,
    val backgroundArgb: Int,
    val surfaceArgb: Int,
    val surface2Argb: Int,
    val textArgb: Int,
    val textSecondaryArgb: Int,
    val accentArgb: Int,
    val onAccentArgb: Int,
    val borderArgb: Int,
    val successArgb: Int,
    val warningArgb: Int,
    val dangerArgb: Int,
    val cornerRadiusDp: Float,
)

object DockBoxPluginThemes {
    @Volatile
    var current: PluginThemeSnapshot
}
```

- **字段语义**（所有 ARGB 均为 Android `Int`，含 alpha，来自 `Color.toArgb()`）：

| 字段 | 来源 `CalmColors` | 说明 |
|---|---|---|
| `isDark` | `CalmColors.isDark` | 深浅色 |
| `isAmoled` | 宿主 `pureBlack` / `amoled` 参数 | AMOLED 极夜背景 |
| `densityId` | `CalmDensity.key` | `compact` / `comfortable` |
| `backgroundArgb` | `colors.bg` | 页面底色 |
| `surfaceArgb` | `colors.surface` | 卡片/表面 |
| `surface2Argb` | `colors.surface2` | 次级表面/输入框底 |
| `textArgb` | `colors.text` | 主文字 |
| `textSecondaryArgb` | `colors.text2` | 次级文字 |
| `accentArgb` | `colors.accent` | 强调色 |
| `onAccentArgb` | `colors.accentFg` | 强调色上的前景 |
| `borderArgb` | `colors.border` | 分割线/描边 |
| `successArgb` | `colors.success` | 成功 |
| `warningArgb` | `colors.warning` | 警告 |
| `dangerArgb` | `colors.danger` | 危险/错误 |
| `cornerRadiusDp` | `CalmShapes.card`（16dp） | 主卡片圆角，基础类型避免暴露 Compose `Dp` |

- `fromCalm` 工厂（P3.1 实现）：

```kotlin
companion object {
    fun fromCalm(
        colors: CalmColors,
        dark: Boolean,
        amoled: Boolean,
        density: CalmDensity,
    ): PluginThemeSnapshot
}
```

映射逐字段按上表执行；`cornerRadiusDp = 16f`。`fromCalm` 声明在 companion 上，但映射实现可委托给
Compose 侧内部函数；`PluginThemeSnapshot` 自身字段与主构造器保持零 Compose 类型。

- `DockBoxPluginThemes.current`：
  - 初始值 = `CalmColors.resolve(dark = false, seed = CalmSeed.Sky, amoled = false, density = CalmDensity.Compact)`
    对应快照的**基础类型常量**（直接以 ARGB 字面量构造，不在静态初始化时调用 Compose/`CalmColors`），
    保证原生插件在宿主主题尚未求值时不拿到 `null`，也不触发 Compose 类加载。
  - 宿主 `app` 侧 `SasaBoxTheme` 在每次 `CalmTheme` 求值后通过 `SideEffect`（或 `rememberUpdatedState` + 副作用）
    写入最新快照；`sasa-ui` 内**不持有**任何 `Context` / `View` / `Activity` 引用。
  - `@Volatile` 保证跨线程可见；插件应在创建 View 时读取一次，若需跟随重新打开后的主题，重新读取即可。
- `PluginThemeSnapshot` 全部为 `val`，由 Kotlin `data class` 生成不可变值；不定义任何可变属性或 setter。

### 2.2 Compose 桥（依赖 Compose）

```kotlin
@Composable
fun DockBoxPluginTheme(
    snapshot: PluginThemeSnapshot = DockBoxPluginThemes.current,
    content: @Composable () -> Unit,
)

fun createPluginComposeView(
    context: Context,
    theme: PluginThemeSnapshot = DockBoxPluginThemes.current,
    content: @Composable () -> Unit,
): ComposeView
```

- `DockBoxPluginTheme`：用快照重建 Calm/Compose 主题令牌（`LocalCalmColors`、`LocalCalmMetrics`、
  `MaterialTheme`）。快照未包含的派生令牌（`surfaceHover`、`accentSoft`、`accentBorder`、`borderStrong`、
  `text3` 等）按固定透明度规则从快照基础色派生，不读取宿主内部上下文，保证同一快照渲染结果稳定。
  插件内使用 `CalmButton` / `CalmBadge` / `CalmErrorState` 等 Calm 组件时，只需用 `DockBoxPluginTheme` 包裹。
- `createPluginComposeView`：创建 `ComposeView`，设置
  `ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool`，内部以 `DockBoxPluginTheme(theme)` 包裹
  `content`。插件每次 `createXxxView` 时调用它，不缓存全局 `ComposeView`/`Context`。
- 快照读取时机：**调用时读取** `DockBoxPluginThemes.current`（参数默认值）；已创建页面不因宿主切主题自动刷新，
  重新打开/重建页面后生效。这是首版有意为之的确定性语义。

### 2.3 版本常量

```kotlin
const val UI_API_VERSION: Int = 1
```

- 位于零 Compose 依赖的快照源文件内，常量值 `1`。
- 插件可通过 `Class.forName` 探测桥接类是否存在，也可读取该常量判断宿主桥接版本。

---

## 3. 兼容策略

### 3.1 二进制兼容范围

- `com.sasa.box.ui.calm.bridge` 包内的 public 类/成员（`PluginThemeSnapshot`、`DockBoxPluginThemes`、
  `DockBoxPluginTheme`、`createPluginComposeView`、`UI_API_VERSION`）纳入 ABI 承诺；
  `sasa-ui/consumer-rules.pro` 仅新增以下规则，不扩大到其他包：
  ```text
  -keep public class com.sasa.box.ui.calm.bridge.** { public *; }
  -keep class com.sasa.box.ui.calm.bridge.PluginThemeSnapshot { *; }
  -keep class com.sasa.box.ui.calm.bridge.DockBoxPluginThemes { *; }
  ```
- **1.x 内允许**：新增可选的独立 API（新函数/新 object/新常量）；不删除、不改名、不改既有签名、
  不改既有语义、不改变 `PluginThemeSnapshot` 主构造器参数（新增字段属于破坏性变更）。
- **破坏性变更**：提升 `UI_API_VERSION`（例如 2），并在 `NOTICE` / PR / sasa-ui README 给出迁移说明；
  宿主保留旧版本桥接兼容路径，或由插件通过版本探测自行降级。
- **废弃流程**：标记 `@Deprecated` 后至少保留一个 minor 版本，再在下一个大版本移除。
- 宿主与插件仍以**同一次构建/同签名 APK** 为前提；插件仅 `compileOnly` 引用 `sasa-ui`，
  不把 `sasa-ui` / Compose 类打进 `.sasap`。

### 3.2 `minHostVersion` 语义（宿主侧可选字段，不进内核）

- `minHostVersion` 属于**宿主 UI 层的可选元数据**（例如市场索引或插件包外的宿主侧记录），
  不写入 `PluginManifest`，不改 `sasa-kernel` 源码，也不改变 `PluginManifest.apiVersion = 1`。
- 缺失该字段时宿主不得拒绝加载插件；字段仅用于宿主/市场提示（如"该插件 UI 需要更新宿主"）或选择是否启用桥接。
- **旧宿主回退依赖插件自身探测**：插件不能假定宿主一定具备 bridge。插件入口类不得 import
  `com.sasa.box.ui.calm.*`，应在独立 bridge 类中用 `Class.forName("com.sasa.box.ui.calm.bridge.DockBoxPluginThemes")`
  探测；捕获 `Throwable` / `LinkageError` / `NoClassDefFoundError` 时返回 `null` 或原始原生 View，
  继续走插件自身的旧 UI 路径。旧宿主不会因为加载插件入口类而触发缺类错误（零 Calm 引用约束）。

---

## 4. 首版明确不提供

1. **实时主题流 / 监听器**：不提供 `Flow`、回调或 `StateFlow`；切主题后已创建的插件 View 不自动重绘，
   重新打开页面读取新快照。
2. **宿主自动重绘插件 View**：不遍历插件 View 树、不反射替换颜色、不强制换肤；完全自绘插件保持原样。
3. **完整的插件导航 / 弹层 ABI**：不提供宿主导航栏、Dialog、BottomSheet、Toast、菜单等桥接契约；
   插件页面内的弹层与导航由插件自行实现（Compose 插件可使用 Material3 或 Calm 既有组件）。
4. 不提供宿主字符串资源表、图片加载器注入、插件进程隔离或权限模型变更；这些不属于 UI 桥接范围。

---

## 5. 模块布局与验证计划（P3.1 实现时落地）

### 5.1 源文件隔离

`sasa-ui/src/main/java/com/sasa/box/ui/calm/bridge/` 下拆分为：

- `PluginThemeSnapshot.kt`：`PluginThemeSnapshot`、`DockBoxPluginThemes`、`UI_API_VERSION`。
  **不 import 任何 `androidx.compose.*`**；只使用 Kotlin/Java 基础类型，供原生 View 插件安全加载。
- `PluginThemeCompose.kt`（或同等拆分）：`DockBoxPluginTheme`、`createPluginComposeView`
  及 `fromCalm` 到 Compose 的适配，依赖 Compose；仅在插件显式使用组件/Compose 桥时加载。

验收硬证据（P3.1.3 单测）：使用独立 `URLClassLoader`（指向 `sasa-ui` class 输出，父加载器为 bootstrap/null）
只加载 `PluginThemeSnapshot` 与 `DockBoxPluginThemes` 两个类，自定义 ClassLoader 记录所有 `loadClass` 名称，
断言不出现任何 `androidx.compose.*` 类加载。

### 5.2 P3.1 主仓实现清单

1. 实现 bridge 包与 `fromCalm` 映射；在 app `SasaBoxTheme` 内更新 `DockBoxPluginThemes.current`。
2. 更新 `sasa-ui/consumer-rules.pro` 与 `sasa-ui/README.md`（新增 bridge ABI 清单、`UI_API_VERSION` 兼容承诺、
   标注 `CalmSeed.label` 仅调试用）。
3. 补齐 `app/.../content/ContentViewer.kt` 的 `AndroidView` 释放回调（`HostDockViewLifecycle.onRelease`），
   与 `HostModule.kt` 一致，使用 `runCatching` 包裹并记日志。
4. JVM 单测：浅/深/AMOLED × 六种子映射断言 ARGB 与 `densityId`；快照不可变；`UI_API_VERSION == 1`；
   独立 ClassLoader 不加载 Compose 类。
5. 验证：`:sasa-ui:testDebugUnitTest :sasa-kernel:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug` +
   `bash tools/check-ui-colors.sh`，PR 只读检查保持绿色。

### 5.3 P3.2 / P3.3 / P3.4 后续计划（需另行授权）

- **P3.2 插件仓**（基线 `DockBox-plugins@99e2b1f`，需用户明确授权后修改）：
  - 漫画插件：新增独立 `ComicReaderCalmBridge` 用 `Class.forName` 探测，成功用 `createPluginComposeView` +
    `DockBoxPluginTheme` 包装工具栏/按钮/错误态（仅 Calm 组件），画布/手势/分页/缩放/缓存零改动；
    入口类常量池零 `com.sasa.box.ui.calm` 引用。
  - 小说插件：新增 `NovelThemeBridge`，原生顶/底栏读取快照 ARGB，正文阅读主题完全由插件控制；
    `onDetachedFromWindow` 与 Legado/HTML/状态机零改动。
  - 主仓 `plugin-test-host` 保留完全自绘 Dock，新增 debug-only opt-in 示例（Compose 与原生 View 各一处）。
  - 插件 `.sasap` 解包确认不含 `sasa-ui` / `androidx.compose` class；补类存在/类缺失两套 ClassLoader 测试。
- **P3.3 兼容矩阵**：覆盖新旧宿主 × 新旧插件、完全自绘、异常/返回 null 回退、Release R8（桥接类保留验证）、
  横滑/边缘手势/fontScale 1.3/深浅/AMOLED、重复打开 20 次无泄漏；旧宿主使用 v0.2.2 release APK 真实安装验证。
- **P3.4 文档**：补 `sasa-ui/README.md` 用法示例、`docs/PluginRepo.md`「插件 UI 桥接（可选）」一节、
  `AGENTS.md` 一句 opt-in 声明、`docs/ManualVerification.md` 手工验证步骤。
