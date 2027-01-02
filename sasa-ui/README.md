# sasa-ui（DockBox Calm 设计系统）

纯 Compose Android Library。不依赖 `sasa-kernel` / 业务代码，宿主 `implementation(project(":sasa-ui"))`；
历史与许可证声明见 `NOTICE` 与 `licenses/`（部分移植自 Breeze MPL-2.0，交互范式参考 Mihon Apache-2.0）。

## 公开 ABI 承诺范围（0.3.x）

以下 `com.sasa.box.ui.calm` 包内 public 声明属于宿主 UI ABI；`consumer-rules.pro` 仅保留该包公开成员：

- 主题与令牌（`CalmTheme.kt`）：`CalmTheme`、`CalmColors`、`LocalCalmColors`、`LocalCalmMetrics`、
  `CalmMetrics`、`CalmSeed`、`CalmDensity`、`SeedPalette`、`CalmShadowLayer`、`Calm`、`CalmShapes`、
  `CalmMotion`、`CalmTypography`、`parseCalmColor`
- 基础组件（`CalmComponents.kt`）：`CalmTone`、`CalmButtonVariant`、`CalmSurface`、`CalmCard`、
  `CalmSectionHeader`、`CalmButton`、`CalmIconButton`、`CalmChip`、`CalmTextField`、`CalmSearchBar`、
  `CalmSwitch`、`CalmSlider`、`CalmSegmented`、`CalmBadge`、`CalmTag`、`CalmListItem`、
  `CalmSettingsGroup`、`CalmDivider`、`CalmSettingSwitch`、`CalmReorderButtons`、`CalmCheckRow`、
  `CalmStat`、`CalmHorizontalScrollRow`、`CalmTextButton`、`CalmSpacer`、`CalmAvatar`、
  `CalmInlineMessage`、`CalmMinHeightBox`
- 反馈/容器/导航组件（`CalmFeedback.kt`）：`CalmEmptyState`、`CalmErrorState`、`CalmSkeleton`、
  `CalmSkeletonListItem`、`CalmSkeletonGrid`、`CalmBanner`、`CalmSnackbarHost`、`CalmSheet`、
  `CalmDialog`、`CalmConfirmDialog`、`CalmProgress`、`CalmPullRefresh`、`CalmNavItem`、
  `CalmTopBar`、`CalmNavBar`、`CalmCover`、`CalmFastScroller`、`CalmSectionCard`,
  `CalmScreenState`
- 图片加载：`CalmImageLoader`（`init(httpClient, diskCacheDir, diskLimitBytes)`、`cacheKey`、
  `cached`、`load`、`clearCache`、`isInitialized`）
- 插件 UI 桥接（`com.sasa.box.ui.calm.bridge`，`bridge/`）：`PluginThemeSnapshot`、
  `DockBoxPluginThemes`、`DockBoxPluginTheme`、`createPluginComposeView`、`UI_API_VERSION`。
  其中 `PluginThemeSnapshot` / `DockBoxPluginThemes` / `UI_API_VERSION` 位于不 import 任何
  `androidx.compose.*` 的 `PluginThemeSnapshot.kt`，原生 View 插件读取快照时不会加载 Compose 类。

**不包含在 ABI 内**：`sasa-ui/src/debug/` 下的 `CalmGalleryScreen`、`CalmThemePreview` 与所有
`@Preview`，只存在于 debug variant，release 构建不会打包。`internal` 声明不承诺二进制兼容。

### 版本与兼容策略

- 0.x 阶段仅保证同一 minor 内的源码级兼容；二进制兼容以宿主与插件**同版本构建**为前提。
- 破坏性 API 改动必须提升 minor，并在 `NOTICE`/PR 中列明迁移方式。
- 桥接契约版本为 `UI_API_VERSION = 1`：`bridge` 包公开声明在 1.x 内保持二进制兼容，
  仅允许新增可选独立 API；删除/改名/改签名/改语义或改变 `PluginThemeSnapshot` 主构造器
  必须提升 `UI_API_VERSION` 并保留旧版本过渡路径。
- 用户可见字符串不内置于本库：组件只接受 `String` 参数（默认值为英文，便于 Preview），
  宿主通过 `stringResource` 注入译文；**`CalmSeed.label` 仅调试用**，插件或宿主展示请使用
  `CalmSeed.key` 自行映射资源。

## 线程与图片加载约定

- `CalmImageLoader` 不在库内 `new OkHttpClient()`：宿主必须在 `Application.onCreate`（明文白名单桥安装后）
  调用 `CalmImageLoader.init(sharedClient, File(cacheDir, "covers"), 64MB)`。
- 缓存 key = URL + 请求头摘要（SHA-256），请求保留 `coverHeaders`；内存 LRU + 磁盘 LRU（超限按
  lastModified 清理）；OkHttp `enqueue` 支持协程取消，`inFlight` 引用计数保证发起者取消不影响其他等待者。

## 使用示例

```kotlin
// 1. 宿主持久化设置 → CalmTheme（深浅独立由系统决定）
SasaBoxTheme(
    pureBlack = UiSettings.pureBlack,
    themeSource = UiSettings.themeSource, // wallpaper/sky/mint/.../custom
    customAccent = UiSettings.customAccent,
    density = UiSettings.density,
) { AppContent() }

// 2. 组件使用（字符串由宿主资源注入）
CalmCard {
    CalmSectionHeader(title = stringResource(R.string.section_title))
    CalmButton(text = stringResource(R.string.action), onClick = { })
}
```

## 插件 UI 桥接（可选）

插件可 `compileOnly("com.sasa.box:sasa-ui:<版本>")`（由宿主 classloader 提供实现），不接入也完全不受影响。
接入者必须用独立 bridge 类探测宿主能力（`Class.forName`），入口类不得直接 import Calm 类型，
探测失败时回退插件自身 UI。

```kotlin
// Compose 插件：工厂已内置 DockBoxPluginTheme，直接使用 Calm 组件
val view = createPluginComposeView(context) {
    CalmButton(text = "继续", onClick = { /* ... */ })
}

// 已有 ComposeView 时也可显式包裹
DockBoxPluginTheme {
    CalmButton(text = "继续", onClick = { /* ... */ })
}

// 原生 View 插件：只读基础类型快照，自行绘制
val theme = DockBoxPluginThemes.current
toolbar.setBackgroundColor(theme.surfaceArgb)
titleView.setTextColor(theme.textArgb)
```

快照在创建 View 时读取，不提供实时主题流或自动重绘；切换宿主主题后重新打开页面生效。
完整 API 提案与兼容承诺见 `docs/PluginUiBridge.md`。

## 调试画廊

Debug 构建在「通用 → 组件画廊」打开 `CalmGalleryScreen`（app `src/debug` 与 `sasa-ui/src/debug` 提供），
用于 U0 视觉评审；Release 变体只有 no-op stub，不包含画廊代码。
