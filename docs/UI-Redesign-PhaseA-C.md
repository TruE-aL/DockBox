# DockBox UI 重做总结：Material 3 + Venera 交互范式（Phase A–C）

> 日期：2027-01-02  
> 分支：`ui-m3-venera`（PR #30 `ui-calm` 已快进到最终提交）  
> 最终提交：`8966b0a`（`chore(ci): restore main-only branch filters after M3/Venera work`）  
> 预发布：tag `v0.4.0` → Pre-release  
> 参考：`CyrilPeng/Venera-Next@e5d7810`（GPL-3.0，仅借鉴交互与信息架构，不复制 Dart 源码；DockBox 为 AGPL-3.0）

---

## 1. 目标与结论

把宿主 UI 从仿 Calm 视觉令牌体系彻底切换为 **Compose 原生 Material 3 + 动态取色**，交互范式改为参考 Venera-Next；删除整个 `sasa-ui` 模块和全部 44 个 `Calm*` 组件；不修改 `sasa-kernel`，不破坏插件挂载契约（`HostDockProvider` / `HostUiProvider` / `HostContentViewProvider` / `HostDockViewLifecycle`）。

| 阶段 | 内容 | 状态 |
|---|---|---|
| Phase A | 删除 `sasa-ui`，回到 `MaterialTheme` 动态取色/materialkolor，迁移 31 个 UI 文件与测试，重录截图 | ✅ 完成 |
| Phase B | 顶部下拉抽屉、600/1300dp 三态导航、折叠顶栏 + HOST 顶部 Tab、全屏搜索态、封面双模式、分组设置、平滑滚动条、Snackbar、手势与 UI 测试 | ✅ 完成 |
| Phase C | `plugin-ui-bridge` 主题快照、AGENTS/README/ManualVerification/PluginUiBridge 文档、CI 分支过滤恢复、性能人工观察标注、PR 整理与 `v0.4.0` 预发布 | ✅ 完成 |

---

## 2. Phase A：换基础（删除 Calm，回到 MaterialTheme）

### 2.1 删除与保留

- 删除整个 `sasa-ui` 模块：**38 个文件 / 4183 行**（CalmTheme/CalmColors/CalmShapes/CalmTypography/CalmMotion、44 个 `Calm*` 组件、Calm 调试画廊、Calm bridge、Breeze/Mihon 许可证文本、测试与截图）；`settings.gradle.kts` / `app/build.gradle.kts` / `build.yml` 移除 `:sasa-ui`。
- `CalmImageLoader` 迁为 [DockBoxImageLoader.kt](../app/src/main/java/com/sasa/box/network/DockBoxImageLoader.kt)（保留取消、磁盘缓存、去重），`DockBoxImageHttp` 与明文白名单桥顺序不变。
- 旧 `Color.kt` / `Type.kt` / `Theme.kt` 删除；新建 debug 画廊 [M3Gallery.kt](../app/src/debug/java/com/sasa/box/ui/M3Gallery.kt)（release no-op）。
- `tools/check-ui-colors.sh` 保留并收缩为只扫描 `app/src/main/java/com/sasa/box/ui`，禁止 `Color(0x...)` 与命名色（`Color.Transparent` 例外）。

### 2.2 主题实现

[DockBoxTheme.kt](../app/src/main/java/com/sasa/box/ui/theme/DockBoxTheme.kt)：

- `themeSource = wallpaper`：Android 12+ 使用 `dynamicLightColorScheme(context)` / `dynamicDarkColorScheme(context)`；低版本使用 M3 默认 `lightColorScheme()` / `darkColorScheme()`。
- `themeSource = custom`：materialkolor `dynamicColorScheme(seedColor, style = PaletteStyle.TonalSpot)`；非法色回落 wallpaper 路径。
- `pureBlack && darkTheme`：materialkolor `isAmoled = true` 从 base.primary 派生 AMOLED 方案。
- 不再定义 Shapes/Typography 令牌体系；`MaterialTheme(colorScheme = scheme, content = content)`。

[UiSettings.kt](../app/src/main/java/com/sasa/box/ui/theme/UiSettings.kt)：

- `VALID_THEME_SOURCES = { wallpaper, custom }`，默认 `wallpaper`；`sky/mint/coral/tangerine/iris/sakura/system` 统一映射 `wallpaper`。
- 删除 `density` 相关字段/方法和备份字段；保留 `themeSource` / `customAccent` / `libraryLayout` / `pureBlack` / `edgeOnlyPageSwipe`。
- 备份兼容：旧 `.dockbox-backup` 里的 `themeSource` 旧值和 `libraryLayout` 旧值可恢复，`density` 忽略不崩溃；`BackupUiSettingsTest` 覆盖。

### 2.3 Phase A 验证

- `DockBoxThemeTest`：pre-S 默认方案、custom 色相 ±15°、非法色回落、旧 `iris` → `wallpaper`。
- `DockBoxImageLoaderTest` 迁入 app 并补依赖。
- 7 个既有 Compose UI 测试适配 M3 后通过。
- 截图基线由旧 24 张替换为新 24 张（浅/深/AMOLED × 8 屏），后续 Phase B 扩展到 48 张。

---

## 3. Phase B：Venera 交互范式

### 3.1 B0 顶部下拉抽屉（手机形态）

新增 [TopPullDrawer.kt](../app/src/main/java/com/sasa/box/ui/TopPullDrawer.kt)，删除旧 `Sidebar.kt` 与 `ModalNavigationDrawer`：

- 状态：`TopPullDrawerState`（`isOpen` + `Animatable(0f..1f)`），打开/关闭动画 220/200ms + `FastOutSlowInEasing`。
- 触发与手势仲裁：只挂在顶栏区域 `pointerInput`；顶栏折叠时不触发；累计位移 > 48dp 且纵向 > 横向 1.5 倍判定为下拉；按绝对坐标增量计算（避免 `positionChange` 被消费影响）；阈值内松手回弹。
- 外观：从顶部滑入、底部两角圆角、高度 = 内容区 60% 并限制 320–560dp；下方 scrim 使用 `colorScheme.scrim`。
- 关闭：上滑超 25%、点 scrim、`BackHandler`、选择目的地后自动关闭；打开时 `HorizontalPager.userScrollEnabled = false`，关闭恢复。
- 内容：`FlowRow` 芯片（按宽度 3/4 列），选中用 `secondaryContainer`；底部「编辑顺序」切换编辑态；编辑态长按拖动（`detectDragGesturesAfterLongPress` + `graphicsLayer` + `onMove`），并保留上下移 `IconButton` 作为无障碍兜底；版本号移入「通用 → 关于」。
- 字符串中英双语：`drawer_edit_order` / `drawer_edit_done` / `drawer_drag_hint`。

### 3.2 B1 三态自适应导航

新增 [AdaptiveNavigation.kt](../app/src/main/java/com/sasa/box/ui/AdaptiveNavigation.kt)：

| 宽度 | 导航形态 | 翻页 | ☰ |
|---|---|---|---|
| `< 600dp` | 底部 `NavigationBar` + 顶栏下拉抽屉 | 支持 `HorizontalPager` | 显示 |
| `600–1300dp` | 左侧收起 `NavigationRail`（仅图标） | 点击切换，不翻页 | 隐藏 |
| `≥ 1300dp` | 左侧展开导航（图标+文字 `PermanentDrawerSheet`） | 点击切换，不翻页 | 隐藏 |

`edgeOnlyPageSwipe` 仅影响手机形态；宽屏点击切换不翻页。

### 3.3 B2 折叠顶栏 + HOST 顶部 Tab

新增 [DockChrome.kt](../app/src/main/java/com/sasa/box/ui/DockChrome.kt)：

- `LargeTopAppBar` + `exitUntilCollapsedScrollBehavior(rememberTopAppBarState())`，发现/搜索/市场等页面滚动时收起为小标题。
- HOST「发现/搜索/源/设置」子 Tab 从底栏改为顶部 `ScrollableTabRow`，与 `LargeTopAppBar` 嵌套；保留 `subTab` 状态与 `AppViewModel.onSettledSubTab` 逻辑；切换带 220ms `fadeIn/fadeOut`。

### 3.4 B3 全屏搜索态

新增 [DockSearchBar.kt](../app/src/main/java/com/sasa/box/ui/DockSearchBar.kt)：

- 收起态胶囊（图标 + 提示文字）点击进入全屏搜索态；输入框自动聚焦、支持输入法搜索键与「搜索」按钮、清除按钮。
- 返回键/返回箭头先收起搜索态，不退出页面；再次返回才退页。
- 聚合搜索与 HOST 搜索共用同一组件；结果区保留单源失败局部错误横幅；本轮未做搜索历史。

### 3.5 B4 封面双模式与网格

- 统一封面组件 [DockBoxCover.kt](../app/src/main/java/com/sasa/box/ui/common/DockBoxCover.kt)（URL/headers/占位/加载进度/角标，使用 `DockBoxImageLoader`）。
- 聚合页拆为 [AggregatePanel.kt](../app/src/main/java/com/sasa/box/ui/AggregatePanel.kt) / [AggregateSections.kt](../app/src/main/java/com/sasa/box/ui/AggregateSections.kt) / [AggregateSearch.kt](../app/src/main/java/com/sasa/box/ui/AggregateSearch.kt) / [AggregateComponents.kt](../app/src/main/java/com/sasa/box/ui/AggregateComponents.kt)。
- 书架/历史/发现/搜索结果统一 `LazyVerticalGrid(GridCells.Adaptive(128.dp))`；`libraryLayout` 新增 `gallery` 值：
  - `comfortable`：详细（封面 + 标题 + 作者/来源 + 角标）
  - `gallery`：画廊（仅封面 + 角标）
  - `list`：行列表
  - 旧值 `compact` 继续可读并兼容展示。
- 发现页与聚合页可切换显示模式并持久化。

### 3.6 B5 设置页

[AppPanels.kt](../app/src/main/java/com/sasa/box/ui/AppPanels.kt) 通用页改为分组 `ListItem`（外观 / 翻页 / 网络明文白名单 / 数据备份 / 诊断 / 关于）：

- 主题源仅「跟随壁纸 / 自定义颜色」两项（`SingleChoiceSegmentedButtonRow`），自定义输入仅在 custom 显示。
- 书架显示模式分段按钮、AMOLED 开关、边缘滑动开关、备份导出/恢复、加密健康检查、诊断入口、版本/内核/已装插件/包名信息。
- 版本号从抽屉移入「关于」。

### 3.7 B6 平滑滚动条

新增 [DockScrollbar.kt](../app/src/main/java/com/sasa/box/ui/DockScrollbar.kt)（约 60 行，无第三方库）：

- 基于 `LazyListState`，右侧轨道 + 可拖动 thumb；拖动时 `scrollToItem` 映射目标项。
- 使用 `detectVerticalDragGestures` **只消费纵向拖拽**，避免抢占右边缘横向 Pager 翻页手势（测试发现并修复）。
- 应用于市场、诊断、详情章节等长列表。

### 3.8 B7 反馈

新增 [UiNotice.kt](../app/src/main/java/com/sasa/box/ui/UiNotice.kt)（`LocalUiNotice` + `ProvideUiNotice`）：

- 全局 `SnackbarHost`；所有 `Toast.makeText` 改为 Snackbar 提示；危险操作确认保持 `AlertDialog`（error 色确认按钮）。

### 3.9 测试与截图

- 既有 7 个 Compose UI 测试全部保留（仅调整文案/语义/等待稳定），无删除：
  - `DockBoxAggregateUiTest` 5 个；`DockBoxNavigationTest` 2 个。
- 新增 12 个：
  - `TopPullDrawerGestureTest` 5 个：顶栏下拉打开、内容区下拉不打开、横向滑动翻页不打开、斜向滑动不打开、抽屉打开禁 Pager + 点芯片关闭并切页。
  - `AdaptiveNavigationTest` 4 个：断点边界 + 三宽度（phone/medium/expanded）导航类型渲染断言。
  - `HostTabBarTest` 1 个：顶部子 Tab 渲染与切换状态保持。
  - `SearchBackTest` 1 个：搜索态返回键先收起搜索态再退页。
  - `CoverModeTest` 1 个：书架详细/画廊双模式切换。
- 额外 JVM 测试：`DockBoxThemeTest` 5 个、`PluginThemeSnapshotTest` 4 个。
- 截图基线：**48 张 = 8 屏 × 3 外观（light/dark/amoled）× 手机/平板**：
  - 屏幕：`aggregate`、`general`、`plugins`、`market`、`host_discover`、`host_search`、`host_sources`、`host_settings`
  - 位置：[app/src/test/resources/screenshots](../app/src/test/resources/screenshots)
  - 命名：`{screen}-{light|dark|amoled}-{phone|tablet}.png`
  - 代表图：[general-light-phone.png](../app/src/test/resources/screenshots/general-light-phone.png)、[aggregate-light-phone.png](../app/src/test/resources/screenshots/aggregate-light-phone.png)、[host_discover-light-tablet.png](../app/src/test/resources/screenshots/host_discover-light-tablet.png)

---

## 4. Phase C：收尾

### 4.1 plugin-ui-bridge 主题快照

新增 `:plugin-ui-bridge` 模块（零 Compose / Android 依赖）：

- [PluginThemeSnapshot.kt](../plugin-ui-bridge/src/main/java/com/sasa/box/ui/bridge/PluginThemeSnapshot.kt)（78 行）：
  - `data class PluginThemeSnapshot`：`isDark`、`isAmoled` + 22 个从 `MaterialTheme.colorScheme` 派生的 ARGB 字段（primary/onPrimary/primaryContainer/onPrimaryContainer、secondary 系、tertiary 系、background、surface、surfaceVariant、surfaceContainer、outline/outlineVariant、error/onError、scrim）。
  - `object DockBoxPluginThemes`：`UI_API_VERSION = 1`、`@Volatile current`（默认值 M3 基线浅色常量）、`update(snapshot)`。
- [consumer-rules.pro](../plugin-ui-bridge/consumer-rules.pro)：keep 公共桥接类，保证 R8 后反射/直接引用可用。
- [DockBoxTheme.kt](../app/src/main/java/com/sasa/box/ui/theme/DockBoxTheme.kt)：新增 `ColorScheme.toPluginThemeSnapshot(dark, amoled)`，在 `SideEffect` 中写入快照。
- 测试：[PluginThemeSnapshotTest.kt](../plugin-ui-bridge/src/test/java/com/sasa/box/ui/bridge/PluginThemeSnapshotTest.kt)（4 个）+ `DockBoxThemeTest` 新增快照逐字段对照断言。
- 文档：[docs/PluginUiBridge.md](PluginUiBridge.md) 重写为 Material 3 快照桥接（原 Calm/sasa-ui 方案作废）。插件仓接入仍需另行授权。

### 4.2 文档更新

- [AGENTS.md](../AGENTS.md)：「UI 设计系统」改为 Material 3 + 动态取色 + Venera-Next 交互范式；禁止自建视觉令牌体系；补充导航/组件/反馈/主题快照约定与 Phase A/B/C 记录；更新目录引用。
- [README.md](../README.md)：更新顶部说明、模块表（新增 `plugin-ui-bridge`）、界面与交互章节、HOST 导航入口描述、目录结构、路线图。
- [docs/ManualVerification.md](ManualVerification.md)：修正旧“侧边栏”描述，新增 §9 人工验证清单（手机抽屉手势、宽屏三态、折叠顶栏、HOST Tab、搜索态返回键、封面双模式、滚动条、Snackbar、备份兼容、性能人工观察）。
- [docs/PluginUiBridge.md](PluginUiBridge.md)：M3 快照 API、兼容策略、实现与验证。

### 4.3 CI / PR / 发布

- `.github/workflows/build.yml`：加入 `:plugin-ui-bridge:testDebugUnitTest`；临时 `ui-m3-venera` 分支过滤已恢复为仅 `main`。
- PR #30 标题 `UI: Compose Material 3 (Venera-inspired)`，`ui-calm` 已快进至 `8966b0a`，`mergeable=true`。
- 预发布 `v0.4.0`（tag 指向 `8966b0a`）：由 `build.yml` 的 stable 模式构建同版本同签名 release APK（`dockbox_0.4.0_release.apk` + `dockbox_python_runtime_0.4.0_release.apk`）并发布 Pre-release；`publish-kernel.yml` 同时发布内核 0.4.0 到 GitHub Packages。
- 性能：**未做同设备量化对比**，按 Prompt 允许方式在 `ManualVerification.md §9.5` 标注为**人工观察项**；静态上 Pager 参数/手势路径未改，新增仅顶栏 `pointerInput`、滚动条纵向拖拽、`DockBoxTheme` 的纯字段映射 `SideEffect`、Tab 淡入淡出。

---

## 5. 关键文件变更概览

**新增（主要）**

- `app/src/main/java/com/sasa/box/ui/`：`TopPullDrawer.kt`、`AdaptiveNavigation.kt`、`DockChrome.kt`、`DockSearchBar.kt`、`DockScrollbar.kt`、`UiNotice.kt`、`AggregateSections.kt`、`theme/DockBoxTheme.kt`、`common/DockBoxCover.kt`、`common/EmptyState.kt`
- `app/src/main/java/com/sasa/box/network/DockBoxImageLoader.kt`
- `app/src/debug/java/com/sasa/box/ui/M3Gallery.kt`、`app/src/release/java/com/sasa/box/ui/M3Gallery.kt`
- `plugin-ui-bridge/`：`build.gradle.kts`、`consumer-rules.pro`、`src/main/.../PluginThemeSnapshot.kt`、`src/test/.../PluginThemeSnapshotTest.kt`
- 测试：`TopPullDrawerGestureTest.kt`、`AdaptiveNavigationTest.kt`、`HostTabBarTest.kt`、`CoverModeTest.kt`、`SearchBackTest.kt`、`AppScreenshotTabletTest.kt`、`DockBoxThemeTest.kt`

**删除（主要）**

- 整个 `sasa-ui/`（38 文件 / 4183 行）
- `app/.../ui/Sidebar.kt`、旧 `Color.kt`/`Type.kt`/`Theme.kt`、旧 `DebugCalmGallery.kt`、旧 24 张截图基线

**修改（主要）**

- `app/build.gradle.kts`、`settings.gradle.kts`、`.github/workflows/build.yml`
- `app/.../ui/SasaBoxApp.kt`、`HostModule.kt`、`AppPanels.kt`、`AppComponents.kt`、`AppDialogs.kt`、`MarketPanel.kt`、`MarketDialogs.kt`、`MarketEntrySection.kt`、`PluginDashboard.kt`、`DiagnosticsUi.kt`、`Aggregate*.kt`、`Host*.kt`、`content/*.kt`、`UiSettings.kt`、`BackupModels.kt`、`BackupManager.kt`、相关字符串资源与测试
- `AGENTS.md`、`README.md`、`docs/*.md`

**整体统计（相对 Calm 基线 `4302225` → `8966b0a`）**

- `sasa-ui` 删除：38 文件 / 4183 行
- 全仓非 PNG 变更：+6319 / -7321（净 -1002 行）
- `plugin-ui-bridge` 主源码：78 行（另 4 个单测）
- 截图基线：48 张

---

## 6. 验证证据（实际命令 / CI）

| 阶段 | 命令 / 运行 | 结果 |
|---|---|---|
| 本地门禁 | `bash tools/check-ui-colors.sh` | 通过（exit 0） |
| 本地 grep | `grep -rn "Calm" app/src` | 0 命中 |
| Phase A | CI run `53297060859`（commit `0d81bd4`） | Build APK / Instrumented Smoke / Release + Market Plugins 全 success |
| Phase B | CI run `53306862256`（commit `7c3e276`） | 三 job 全 success（7 旧 + 12 新 UI 测试 + 48 截图 compare） |
| Phase C | CI run `53310156325`（commit `3713a66`） | 三 job 全 success（含 `:plugin-ui-bridge:testDebugUnitTest`） |
| PR Check | run `53311310373`（commit `8966b0a`） | success（unit + assembleDebug + UI color gate） |
| 预发布 | tag `v0.4.0` run `53312296059` | 见下方发布校验 |

### 预发布校验（v0.4.0）

- Tag：`v0.4.0` → commit `8966b0a`
- Release 页面：`https://github.com/TruE-aL/DockBox/releases/tag/v0.4.0`（`DockBox v0.4.0 (Pre-release)`，`prerelease=true`，非 draft）
- 发布任务：Build DockBox run `53312296059` 全绿（`Build APK` → `Instrumented Smoke` → `Release + Market Plugins Instrumented` → `Publish Stable Pre-release`）；Publish Kernel run `53312296120` success（内核 0.4.0 已发 GitHub Packages）
- 已发布资产：`dockbox_0.4.0_release.apk`（20,706,423 字节）、`dockbox_python_runtime_0.4.0_release.apk`（27,566,112 字节），同版本同签名

---

## 7. 审查关注点与未验证项

1. **性能**：冷启动耗时与 Pager 帧时间未做同设备量化对比，仅在 `docs/ManualVerification.md §9.5` 标注人工观察步骤（`am start -W`、`gfxinfo`）；静态确认 Pager 参数未改。
2. **真机手感**：顶部下拉抽屉、编辑态拖动排序、宽屏三态、折叠顶栏、搜索态返回键等已由 Robolectric/手机 emulator 覆盖；真实平板/折叠屏与真机手感需按 `ManualVerification.md §9` 人工确认。
3. **插件仓**：`DockBox-plugins` 未修改（P3.2+ 需授权）；`plugin-ui-bridge` 仅主仓集成与单测，未发布到 GitHub Packages，外部插件暂未消费。
4. **文件行数**：`HostDetail.kt` 为 598 行（既有超 500 行约定，Phase C 未再改动）。
5. **备份兼容**：旧备份的 `themeSource` 旧值映射 `wallpaper`、`libraryLayout` 保留、`density` 忽略已由 Robolectric 测试覆盖，建议真机按 §9.1 再验证一次。

---

## 8. 对 Prompt 三个问题的回答

1. **删除了多少 Calm 代码？新增多少 M3 适配？**  
   `sasa-ui` 删除 **38 个文件 / 4183 行**；全仓非 PNG 相对 Calm 基线 **+6319 / -7321（净 -1002 行）**；新增 `plugin-ui-bridge` 主源码 78 行；宿主 UI 目录 Kotlin +5101/-3228（含 Phase B 新增交互组件）。
2. **哪些 Venera 行为在 Compose 是原生直接可用的，哪些是手写的？**  
   原生：M3 动态取色（`dynamicLight/DarkColorScheme`）、`NavigationBar` / `NavigationRail` / `PermanentDrawerSheet`、`LargeTopAppBar` + `exitUntilCollapsedScrollBehavior`、`ScrollableTabRow` / `SecondaryTabRow`、`LazyVerticalGrid(GridCells.Adaptive)`、`ListItem` / `Switch` / `SegmentedButton`、`SnackbarHost` / `AlertDialog`、`HorizontalPager` 吸附。  
   手写：顶部下拉抽屉与手势仲裁（`TopPullDrawer`）、600/1300dp 三态切换（`AdaptiveNavigation`）、FlowRow 芯片长按拖动排序、全屏搜索态与返回键分级（`DockSearchBar`）、详情/画廊双模式与发现页切换、右侧平滑滚动条（`DockScrollbar`，仅纵向拖拽）、`LocalUiNotice` 全局提示、`plugin-ui-bridge` 主题快照。
3. **Pager 手势与 7 个旧 UI 测试是否完全保留？**  
   **是。** `HorizontalPager` 关键参数（`beyondViewportPageCount=1`、`pageSpacing=56dp`、`PagerSnapDistance.atMost(1)`、`snapPositionalThreshold=0.12f`）与 `edgeOnlyPageSwipe` 未改；抽屉打开时才临时关闭 Pager 手势；滚动条只响应纵向拖拽以免抢占边缘横向翻页。7 个旧 UI 测试全部保留（仅文案/等待/本地化断言调整，无删除），另新增 12 个 UI 测试，全部在 emulator 与 release 回归中通过。
