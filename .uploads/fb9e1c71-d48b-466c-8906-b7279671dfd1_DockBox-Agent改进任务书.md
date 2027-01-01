# DockBox 改进任务书（面向接手 Agent）

> 基线：`main@4566650`（2027-01-01）。本文件把评审结论转为可执行任务，并包含宿主导航与插件 UI 的改造需求。
> **开工前必读**：仓库根目录 `AGENTS.md`、`README.md`、`code-wiki/01~02`。
> 每个任务给出【现状证据】【目标】【实施要点】【验收】。完成后必须同步 README / code-wiki / AGENTS.md，不得让文档与代码漂移。

**构建与测试**（ Operit 容器内）：

```bash
./gradlew :sasa-kernel:testDebugUnitTest :plugin-comic:testDebugUnitTest \
  :plugin-novel:testDebugUnitTest :app:assembleDebug --no-daemon \
  -Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2
```

**全局纪律**：① 内核保持零 app 依赖；② DEX 插件对内核与宿主库一律 `compileOnly`；③ 插件契约只暴露原生 View，不把 Compose 类型写进内核接口；④ 不引入具体生态代码进 app；⑤ 凭据只走 CI Secrets，禁止写入仓库。

---

## 0. 优先级总览

| 优先级 | 主题 |
|---|---|
| P0 | UI 导航改造（全页横向跟手翻页 + 每插件自定义 Dock）；真实源验证；消费闭环（书架/历史/聚合）；插件原地升级；安全 L0/L1；UI 巨型文件拆分 |
| P1 | 应用内插件市场；插件签名与权限声明；内核锁外生命周期；数据加密与 cleartext 收敛；启停落地 |
| P2 | 分仓库；stable 通道；扩展点消费方；备份迁移；x86_64；国际化；可选进程隔离 |

---

## 1. P0 · UI 专项：全页横向跟手翻页切换 Dock + 插件自定义 Dock 界面

### 1.1 现状（已核实）

- `app/.../ui/SasaBoxApp.kt`：顶层是 **`VerticalPager` 且 `userScrollEnabled = false`**（≈326 行）。HOST 切换不由内容区手势触发，而是：
  - **顶栏下拉** → 上一页：`TopAppBar` 的 `Modifier.pagerBarDrag(DragDirection.Down)`（≈237 行）；
  - **底栏上滑** → 下一页：`HostBottomBar(onSwipeUp = …)`（≈389 行）。
- 顶栏为宿主统一 `TopAppBar`（DOCKBOX + 当前目的地标题 + 导入按钮）；底栏 `NavigationBar` 仅属当前 HOST（发现/搜索/内容源/设置 + `HostUiProvider.customScreens()`）。
- 左侧 `ModalNavigationDrawer` 负责直达与排序（`orderIds` 持久化）；`hostSubTabs` 按 HOST 记忆子 Tab。
- 目的地列表由 `buildDestinations(manifests, orderIds)` 生成，`selectedId ↔ pagerState.settledPage` 双向同步。

### 1.2 目标

1. **整页横向跟手翻页**：手指在页面任意位置左右拖，当前页跟随手指滑出、相邻 Dock 页同步滑入（类桌面翻页 / 系统手势切换 App 的体感）；松手按位移与速度吸附，快速 fling 每次只翻一页；拖动过程中顶栏标题随进度切换到目标页。
2. **顶层 Pager 改为 `HorizontalPager` 且 `userScrollEnabled = true`**：翻页由内容区真实拖拽驱动，不再是 `animateScrollToPage` 的程序化滚动。
3. **移除顶栏下拉与底栏上滑的切页手势**（`pagerBarDrag`、`HostBottomBar.onSwipeUp` 一并移除，避免手势语义重复）；底栏只承担 HOST 内子 Tab；抽屉导航保留。
4. **手势冲突必须治理**（本改造的最大风险，见 1.3）。
5. **允许每个 HOST 用完全不同的 Dock UI**：插件可提供整页自定义界面，不提供则回退宿主默认骨架。

### 1.3 实施要点（跟手翻页与冲突治理）

**Pager 本体**
- `VerticalPager` → `HorizontalPager`，`userScrollEnabled = true`；`pageSize = PageSize.Fixed(maxWidth)`，页间距保留一条窄过渡缝（原 `TRANSITION_PAGE_HEIGHT` 改横向宽度）；`beyondViewportPageCount = 0 → 1`（让相邻页参与组合，拖动时两侧页面跟手滑入，这是"翻页体感"的关键）；`key = destination.id` 不变。
- 吸附：沿用 `PagerSnapDistance.atMost(1)` + 现有 spring 参数，实现"慢拖过半才换页、快 fling 必翻且只翻一页"；`targetIndex`/`scrollDirection` 的 `ceil/floor` 推断逻辑保留用于拖动中顶栏标题预览，`selectedId ↔ settledPage` 同步逻辑不变。
- 翻页只在已组合页间进行，插件页进入视野才创建（现有懒组合策略保留）。

**手势冲突治理（必须逐项验证，不许省略）**
- **阅读器/全屏 Viewer**：`ContentViewerDialog` 等全屏消费界面打开期间，顶层 Pager 不得拦截任何手势（阅读器本身是全屏 Dialog，天然隔离，需真机验证漫画左翻/右翻、长图双指缩放零干扰）。
- **Dock 页内的横向组件**：分类横滑条（LazyRow）、`HostDockProvider` 自定义 View 内的横向列表/ViewPager2 必须优先消费手势：Compose 侧让子组件先消费横向 drag；原生 View 侧在 `AndroidView` 容器上处理 `requestDisallowInterceptTouchEvent`，插件文档中注明该约定。
- **抽屉**：屏幕左边缘起手优先给 `ModalNavigationDrawer`，避免与"右滑回上一页"打架；若实测冲突明显，提供可选设置「仅屏幕左右边缘 ~24dp 起手才切页」作为兜底模式（手势切换 App 风格），默认仍全页可滑。
- **纵向滚动**：Pager 只识别横向拖拽，纵向列表滚动不得触发翻页（Compose Pager 自带方向锁，验证即可）。

### 1.4 实施要点（插件自定义 Dock，内核扩展）

在 `sasa-kernel/.../plugin/HostUi.kt` 新增**可选**接口（与 `HostContentViewProvider` 同风格，原生 View 契约）：

```kotlin
/** 可选：HOST 提供整个 Dock 页 UI。返回 null 或异常 → 宿主默认骨架。 */
interface HostDockProvider {
    fun createDockView(context: Context, pluginContext: PluginContext): View?
}
```

宿主侧（`SasaBoxApp.kt` / `HostModule`）：
- HOST 实例若实现 `HostDockProvider`：进入页面时调用，**非空则整页嵌入 `AndroidView`，并隐藏该 HOST 的 `HostBottomBar`**（子 Tab 属于默认骨架；`hostSubTabs` 对该 HOST 停用）；返回 null/抛异常 → 回退默认骨架并记日志，不崩溃。
- **顶栏始终由宿主统一持有**（导航一致性、切页手势、导入入口不被插件覆盖）。
- 生命周期：页面销毁时释放 View；`onUninstall` 由内核现有级联保证清理；自定义 Dock 的内部状态由插件自管持久化。
- 轻度定制（可选）：清单增加 `uiHint { accentColor, title, icon }`，宿主顶栏与底栏读取，不见 `HostDockProvider` 也能换肤。
- 兼容性：新增可选接口，**`apiVersion` 不升**，老插件零影响；文档（02-architecture 的类图、05-plugins）同步。

### 1.5 验收

- 整页拖拽跟手无延迟、相邻页随拖动可见；松手吸附正确（过半换页/快速 fling 只翻一页）；抽屉选中项与顶栏标题同步正确；顶栏下拉、底栏上滑切页手势无残留。
- 冲突回归全过：阅读器左右翻页与缩放、Dock 内横向列表、边缘抽屉、纵向滚动均无误触。
- `plugin-test-host` 改造成示例：实现 `HostDockProvider` 返回一个风格迥异的原生 View（验证整页替换 + 卸载后回退）；不实现的 HOST 仍渲染默认四 Tab。
- 漫画源内左右翻页与顶层切页零误触。

---

## 2. P0 · 真实源验证与真机测试

【现状】路线图自承：Mihon 真实 APK、Venera 真实源、Legado 真实书源、CatVod/hipy 均未真机验证；现有测试全是 JVM 单测（内核 18 用例 + 漫画/小说各 2 个）。
【目标】三生态各跑通 ≥3 个真实源，instrumented 冒烟进 CI。
【要点】建立「真实源兼容清单」（名称/版本/主页/搜索/详情/章节/内容逐项打勾）；`app/src/androidTest` 覆盖插件装卸 + 一次完整内容消费；CI 用 Gradle Managed Device 或真机农场；QuickJS/Rhino/DexClassLoader 行为差异必须真机断言。
【验收】清单全绿；CI 冒烟必过；市场条目可加「已验证」徽章。

## 3. P0 · 消费闭环最小集

【现状】聚合页是占位（`AggregatePanel`）；无书架/历史/进度；7 个标准扩展点仅 `content.filter` 有消费方。
【目标】收藏（书架）、阅读历史、章节进度记忆、跨源聚合搜索、「继续阅读」。
【要点】引入 Room（实体：ShelfItem/HistoryEntry/Progress，`sourceId+itemId` 唯一）；聚合搜索并发各源 `search()`，结果按源分组、单源失败不拖垮整体；阅读器通过 `HostContentViewProvider` 回调上报进度（契约加可选回调，不破坏老插件）；下载暂不实现（留给 `downloader` 扩展点，P2）。
【验收】退出重进 App 后书架/进度完整；聚合搜索 3 源可用、单源异常有局部错误态。

## 4. P0 · 插件原地升级

【现状】`SasaKernel.installAll`：「插件已安装；更新前必须先卸载旧版本」；`PluginInstaller.install(allowOverwrite=false)`（外部导入）。
【目标】同 id 直接升级：版本比较防降级 → 级联卸载旧实例（保留 `pluginDataDir` 与源配置）→ 装载新 DEX → `SourceRepository.onHostInstalled` 恢复源。
【要点】升级走独立事务路径，复用现有回滚；版本号比较保留现有数字段规则即可，semver 预发布支持放 P2；失败必须能回到旧版可用状态（先备份旧插件目录）。
【验收】1.0→1.1 升级后书架/源配置/子插件绑定完整；降级被拒绝；升级中途失败旧版仍可用。

## 5. P0 · 安全 L0/L1（知情与完整性）

【现状】DEX 插件=宿主进程全权限代码；`expectedSha256` 可空、SAF 导入不校验；无任何安装确认。
【目标】① 安装确认页：展示 id/名称/版本/作者/来源/「等价于安装 APK」风险提示，显式同意才继续；② 市场渠道包强制 sha256；③ zip 解压加单文件/总大小/条目数上限（防 zip bomb，现有 zip slip 防护保留）。
【验收】取消确认不产生任何落盘；哈希不符拒绝；超限压缩包拒绝且不留临时文件。

## 6. P0 · UI 工程拆分

【现状】`SasaBoxApp.kt` 1571 行、`HostContent.kt` 1377 行、`SourceSettingsDialog.kt` 806 行，Compose 状态直写。
【目标】ViewModel + UiState 单向数据流；按页面/职责拆文件；导航改造（§1）与拆分同 PR 完成，避免二次返工。
【验收】单文件 ≤ 500 行；页面状态可单测；无行为回归。

---

## 7. P1 · 应用内插件市场

落地 `docs/PluginRepo.md` 的 `market.json`：索引拉取 → 按内核版本/ABI 过滤 → 依赖闭包解析（父子同批安装，替代现在「先父后子」两次手动导入）→ 一键安装/更新检查。市场上线以 §5 + §8 签名落地为前置。

## 8. P1 · 插件签名与权限声明

- 清单加 `permissions: List<String>`（如 `network`/`storage`/`runtime.python`）与 `signature` 字段；新增可选字段，`apiVersion` 可不升，破坏性变更再升 2。
- `.sasap` Ed25519 签名；市场索引登记开发者公钥，TOFU 固定，换钥二次确认。
- `PluginContext` 按声明收敛能力（HTTP/文件/运行时）；安装确认页展示权限。

## 9. P1 · 内核并发生命周期修正

【现状】`SasaKernel.installAll` 全局锁内执行插件 `onInstall` 等第三方代码，存在内核级阻塞/死锁风险。
【目标】预检/拓扑锁内完成并置 `INSTALLING`；生命周期回调锁外执行；状态提交原子化；补充并发与重入单测。

## 10. P1 · 数据保护与启停落地

- Cookie/登录态/源认证信息 → Android Keystore 加密（现状 SharedPreferences 明文，`PersistentCookieJar`）。
- `usesCleartextTraffic=true` 全局放开 → 按域白名单（源声明 + 用户确认）。
- `setEnabled` 目前宿主从未调用且不停源：状态持久化，禁用后该插件源在 UI 与调用链上真正不可用；卸载级联逻辑复用。

---

## 11. P2 · 生态与发布

1. **分仓库**（文档自定条件已达成）：内核打 tag 发 AAR → `plugin-comic`/`plugin-novel` 迁出 → 独立 Release；主仓保留内核+宿主+运行时。同步修订 README 架构图（`app → plugin-comic` 与现状不符）与 PluginRepo「还不需要分」的结论。
2. **stable 通道**：语义化 tag + 固定签名 + Release Notes；nightly 保留；主 APK 与运行时 APK 同版绑定。
3. **扩展点消费方**：翻译、下载器（书架离线缓存）、聚合排序（`search.rank`）按需实现，不超前设计。
4. **备份/迁移**：书架、源配置、插件清单导出导入（不含密钥明文）。
5. **工程**：x86_64 ABI（模拟器开发链）；国际化（当前仅中文）；高权限插件可选独立 `:remote` 进程评估。
6. **音乐 HOST**（洛雪 ES module）排最后。

---

## 12. 持续风险（所有 Agent 须知）

- **合规**：`pyramid` 为逆向重建代码，源生态多涉未授权内容。保持「不提供内容、不内置源」边界；新功能不得内置任何具体源；许可证（AGPL-3.0 与 GPL 组件）兼容性变更需先审查。
- **供应链**：§5/§8 未落地前，不得上线公开插件市场或自动批量安装。
- **凭据**：仓库历史中出现过签名材料清理提交；任何密钥/Token 一律 CI Secrets，发现泄露立即轮换。
