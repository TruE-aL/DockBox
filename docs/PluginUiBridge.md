# DockBox 插件主题桥接（Plugin UI Bridge）

> 状态：**已实现**（`plugin-ui-bridge` 小模块，Phase C 收尾）。
>
> 目标：在不修改内核、不强制插件换肤的前提下，让外部 DEX 插件**自愿**读取宿主
> Material 3 主题的不可变颜色快照；完全自绘插件与旧插件零依赖、零回归。

---

## 1. 设计原则

1. **稳定 View 挂载契约优先**：插件 UI 入口仍由内核既有
   `HostDockProvider` / `HostUiProvider` / `HostContentViewProvider` / `HostDockViewLifecycle`
   返回原生 `View`；不新增、不改签名、不要求插件实现新接口。
2. **独立小模块**：桥接放在 `:plugin-ui-bridge`，**只包含**从宿主
   `MaterialTheme.colorScheme` 派生的不可变快照类；不依赖 Compose、Android、`sasa-kernel`，
   也不复用已删除的 `sasa-ui` 或任何 Calm 组件。
3. **显式主题读取**：插件必须主动读取 `PluginThemeSnapshot` 才获得宿主主题；
   宿主不做 View 树遍历、不反射插件内部、不强制替换背景/文字色。
4. **零 Compose 类型**：跨边界传递的是只含基础类型的 `PluginThemeSnapshot` data class（全部 `val`），
   原生 View 插件无需触碰 Compose 类型即可读取宿主色值。
5. **读取时机明确**：快照是"打开时读取"的语义，不提供实时主题流，也不自动重绘已创建的插件 View。
6. **异常安全**：插件入口类不得直接 import 桥接包；在独立桥接类中用 `Class.forName` 探测，
   捕获 `Throwable` / `LinkageError` / `NoClassDefFoundError` 时回退自身旧 UI。

### 插件三种接入模式

| 模式 | 说明 | 依赖 | 典型实现 |
|---|---|---|---|
| 0. 零 UI | 不提供自定义 View，使用宿主默认界面 | 无 | 无 `HostUiProvider` 的源插件 |
| 1. 完全自绘 | 返回自有 View，自定义配色/控件，不读快照 | 无 | 现有 `plugin-test-host`、旧版漫画/小说插件 |
| 2. 只取主题 | 原生 View 读取 `DockBoxPluginThemes.current` 的 ARGB，自行绘制控件 | `compileOnly(project(":plugin-ui-bridge"))`（或反射） | 小说阅读器顶/底栏、漫画插件工具栏 |

模式 0/1 永远是合法选项；模式 2 属于 opt-in，接入者接受下文 ABI 版本约束。
所有模式都共享同一套 `createXxxView(context)` 挂载与 `HostDockViewLifecycle.onRelease()` 释放约定。

---

## 2. 公开 API

包名：`com.sasa.box.ui.bridge`（归属 `:plugin-ui-bridge`，宿主 `implementation`，插件 `compileOnly`）。

```kotlin
package com.sasa.box.ui.bridge

data class PluginThemeSnapshot(
    val isDark: Boolean,
    val isAmoled: Boolean,
    val primaryArgb: Int,
    val onPrimaryArgb: Int,
    val primaryContainerArgb: Int,
    val onPrimaryContainerArgb: Int,
    val secondaryArgb: Int,
    val onSecondaryArgb: Int,
    val secondaryContainerArgb: Int,
    val onSecondaryContainerArgb: Int,
    val tertiaryArgb: Int,
    val onTertiaryArgb: Int,
    val backgroundArgb: Int,
    val onBackgroundArgb: Int,
    val surfaceArgb: Int,
    val onSurfaceArgb: Int,
    val surfaceVariantArgb: Int,
    val onSurfaceVariantArgb: Int,
    val surfaceContainerArgb: Int,
    val outlineArgb: Int,
    val outlineVariantArgb: Int,
    val errorArgb: Int,
    val onErrorArgb: Int,
    val scrimArgb: Int,
)

object DockBoxPluginThemes {
    const val UI_API_VERSION: Int = 1

    @Volatile
    var current: PluginThemeSnapshot
        private set

    fun update(snapshot: PluginThemeSnapshot)
}
```

- **字段来源**：全部来自宿主 `MaterialTheme.colorScheme` 的对应同名角色，ARGB 为
  Android `Int`（含 alpha，`Color.toArgb()`）。`isDark` 为当前深浅模式；
  `isAmoled` 为宿主「纯黑背景」在深色下生效（`pureBlack && darkTheme`）。
- **回退默认值**：`DockBoxPluginThemes.current` 初始为 Material 3 基线浅色方案的 ARGB 常量
  （直接基础类型构造，不在静态初始化触碰 Compose/Android），保证宿主主题尚未求值时不返回 `null`。
- **宿主写入**：`app` 的 `DockBoxTheme` 在 `SideEffect` 中把当前 `ColorScheme` 映射为快照并调用
  `DockBoxPluginThemes.update(...)`；`plugin-ui-bridge` 内不持有任何 `Context` / `View` / `Activity` 引用。
- **不可变**：`PluginThemeSnapshot` 全部为 `val`；`@Volatile` 保证跨线程可见。
  插件应在创建 View 时读取一次，需要跟随主题变化时在重新打开/重建页面后重新读取。

### 使用示例（插件侧，需自行用 `Class.forName` 探测）

```kotlin
val snapshot = runCatching {
    val themes = Class.forName("com.sasa.box.ui.bridge.DockBoxPluginThemes")
    val current = themes.getMethod("getCurrent").invoke(themes.getField("INSTANCE").get(null))
    val primary = current.javaClass.getMethod("getPrimaryArgb").invoke(current) as Int
    primary
}.getOrNull()
```

---

## 3. 兼容策略

### 3.1 二进制兼容范围

`com.sasa.box.ui.bridge` 包内 public 类/成员（`PluginThemeSnapshot`、`DockBoxPluginThemes`）
纳入 ABI 承诺；模块 `consumer-rules.pro` 保留：

```text
-keep public class com.sasa.box.ui.bridge.** { public *; }
-keep class com.sasa.box.ui.bridge.PluginThemeSnapshot { *; }
-keep class com.sasa.box.ui.bridge.DockBoxPluginThemes { *; }
```

- **1.x 内允许**：新增可选独立 API（新函数/新 object/新常量）；不删除、不改名、不改既有签名、
  不改既有语义、不改变 `PluginThemeSnapshot` 主构造器参数（新增字段属于破坏性变更）。
- **破坏性变更**：提升 `UI_API_VERSION`，并在文档/PR 给出迁移说明；
  插件通过版本探测自行降级。
- **废弃流程**：标记 `@Deprecated` 后至少保留一个 minor 版本，再在下一个大版本移除。
- 宿主与插件仍以**同一次构建/同签名 APK** 为前提；插件仅 `compileOnly` 引用桥接模块，
  不把桥接类打进 `.sasap`（运行时由宿主 classloader 提供）。

### 3.2 `minHostVersion` 语义

- `minHostVersion` 属于宿主 UI 层的可选元数据，不写入 `PluginManifest`，不改 `sasa-kernel` 源码，
  也不改变 `PluginManifest.apiVersion = 1`；缺失时宿主不得拒绝加载插件。
- 旧宿主回退依赖插件自身探测：插件入口类不得 import `com.sasa.box.ui.bridge.*`，
  探测失败时返回原始原生 View，继续走旧 UI 路径。

---

## 4. 首版明确不提供

1. **实时主题流 / 监听器**：不提供 `Flow`、回调或 `StateFlow`；切主题后已创建的插件 View 不自动重绘。
2. **宿主自动重绘插件 View**：不遍历插件 View 树、不反射替换颜色、不强制换肤。
3. **Compose 主题/组件桥**：不提供 `DockBoxPluginTheme` 或组件封装；Compose 插件请使用自己的
   Material 3 依赖，需要与宿主一致时只读取快照 ARGB。
4. 不提供宿主导航 / Dialog / BottomSheet / Snackbar 桥接、字符串资源表、图片加载器注入、
   插件进程隔离或权限模型变更。

---

## 5. 实现与验证

### 5.1 模块布局

`plugin-ui-bridge/src/main/java/com/sasa/box/ui/bridge/PluginThemeSnapshot.kt`：
`PluginThemeSnapshot`、`DockBoxPluginThemes`、`UI_API_VERSION`；不 import 任何 `androidx.compose.*` 或 `android.*`。

`app/.../ui/theme/DockBoxTheme.kt`：`ColorScheme.toPluginThemeSnapshot(dark, amoled)` 映射 +
`SideEffect` 写入 `DockBoxPluginThemes.update(...)`。

### 5.2 当前验证

- `:plugin-ui-bridge:testDebugUnitTest`：API 版本、默认快照、更新与不可变性。
- `:app:testDebugUnitTest`：`DockBoxThemeTest` 断言快照字段逐项等于 `MaterialTheme.colorScheme`
  对应角色（含深色 + AMOLED）。
- 宿主 `app` 依赖 `:plugin-ui-bridge`，`consumer-rules.pro` 保证 release R8 后桥接类仍可被反射读取。

### 5.3 后续（需用户明确授权后修改插件仓库）

- 插件仓 `DockBox-plugins` 按需用 `compileOnly` 引入桥接模块（发布/分发方式随插件仓库 CI 决定），
  并在独立桥接类中用 `Class.forName` 探测；主仓 `plugin-test-host` 可保留完全自绘示例。
- 验证新旧宿主 × 新旧插件的回退、`.sasap` 解包不含桥接/Compose 类、release R8 保留与重复打开无泄漏。
