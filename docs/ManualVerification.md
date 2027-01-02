# P1 / R1 真机人工验证清单

> 对应提交：P1 执行包（`faa11ca` 起至 `6512006` 所在分支最新提交）。
> 前置：arm64 真机安装最新 nightly 主 APK；按需安装 `dockbox_python_runtime_*_debug.apk`、
> 导入 `plugin-comic_*.sasap` / `plugin-novel_*.sasap`。
> 日志：`adb logcat -s DockBox/Plugin DockBox/Market DockBox/Import DockBox/Cookies DockBox/VeneraStore DockBox/Prefs DockBox/SourceRepo DockBox/App DockBox/Nav`

## 0. 构建与自动化基线

- [ ] GitHub Actions `Build DockBox` 两个 job 均绿：`Build APK` 与 `Instrumented Smoke (emulator)`。
- [ ] 本地/CI JVM 单测全过：`:sasa-kernel:testDebugUnitTest`、`:plugin-comic:testDebugUnitTest`、`:plugin-novel:testDebugUnitTest`、`:app:testDebugUnitTest`。
- [ ] 记录验证设备型号 / Android 版本 / APK 版本 / 提交 SHA：______________________

## 1. 翻页手感回归（P0 遗留）

- [ ] 主界面左右整页拖动跟手，松手吸附到相邻页；手机形态顶栏下拉或 ☰ 打开顶部下拉抽屉，内容区纵向滚动/下拉不误触抽屉（详见 §9）。
- [ ] 通用页开启「仅边缘滑动切页」后，仅左右边缘 ~24dp 起手生效，纵向滚动不误触。
- [ ] 漫画阅读器（`host.comic` 内置）：纵向连续 / 左翻 / 右翻；左右 30% 点击、音量键、进度条跳页正常；双击/双指缩放 1x–4x 与拖动不误触翻页；长条漫可正常上滑。
- [ ] 小说阅读器（`host.novel` 内置）：章节切换、目录跳转、字号/主题设置、滚动进度正常。
- [ ] `host.test` 自定义 Dock：横向滚动条拖动被插件 View 消费，不触发宿主切页；离开页面再进入无资源泄漏/崩溃。
- [ ] 聚合页：书架、继续阅读、历史、跨源聚合搜索与单源失败局部错误态正常。

## 2. 应用内插件市场

入口：导航「市场」（手机底部手柄上拉抽屉 / 顶栏下拉抽屉；宽屏左侧导航）。默认索引 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`。

- [ ] 首次打开加载成功（无网络时显示错误态且不清空已有列表）；点击刷新可更新；右上角设置可增删索引源并保存刷新。
- [ ] 缓存：刷新一次后强制断网/使用不可达地址，仍能读取缓存并显示「来自缓存」/警告。
- [ ] 「推荐 / 全部 / 已装（含更新）」三个 Tab 正常；不兼容项（`minKernel` 过高或不支持 ABI）显示原因且不可安装。
- [ ] 未签名条目显示「未签名」红色徽章；已签名显示「已签名」。
- [ ] 选中依赖子插件（如 `addon.comic.translate` 依赖 `host.comic` + `addon.comic.filter`）：确认清单显示「将安装/更新 N 个插件」且顺序为依赖在前；确认后批量安装成功，控制台与导航入口出现。
- [ ] 下载过程显示进度；断网/中断失败后临时文件清理（`cache/market-downloads` 无残留）。
- [ ] SHA-256 校验：构造 `sha256` 错误的本地 mock 索引，安装被拒绝并提示「SHA-256 校验失败」，未留下插件目录。
- [ ] 已装旧版本插件在市场显示「更新」，点击后走原地升级（保留 `plugin-data` 与源配置）；降级包被拒绝。
- [ ] （可选）本地 mock：`app/src/test/resources/mock-market.json` 可作为索引格式样本；可用本机 HTTP 服务托管并改为 `http://` 索引测试明文白名单联动。

## 3. Ed25519 签名、权限与 TOFU

签名工具：`tools/sign-sasap <private-key.pem> <input.sasap> [-o out.sasap] [--pubkey-id id]`。

- [ ] 用测试密钥签名 `plugin-comic.sasap`，在「插件」页导入：确认页显示「签名已验证」「pubkeyId」、权限图标+中文说明（`network` / `storage` / `runtime.python` / `webview`）。
- [ ] 篡改已签名包内任意文件（如 `plugin.apk`）后导入：被拒绝并提示「签名校验失败」/「签名格式错误」。
- [ ] 未签名包仍可导入，但确认页显示「未签名」风险提示；市场卡片显示未签名徽章。
- [ ] 清单 `pubkeyId` 与包内签名不一致 / 声明 pubkeyId 但未签名：导入被拒绝。
- [ ] TOFU 首次信任：用新密钥（新 `pubkeyId`）签包安装一次；查看 `files/shared_prefs/dockbox_plugin_trust.xml` 记录该公钥；再次安装同包不再提示首次使用。
- [ ] TOFU 换钥二次确认：用另一把密钥并用 `--pubkey-id <旧id>` 签同 id 包；导入确认页出现「公钥已更换」警告与复选框，不勾选无法确认；勾选后可安装并更新信任记录。
- [ ] 确认页/批量确认页权限展示与 manifest 声明一致；未声明权限显示「未声明额外权限」。

## 4. 数据保护与 Cookie 迁移

- [ ] **Cookie 旧明文迁移**：安装旧版（本次改动前）登录一个需要 Cookie 的源，确认 `files/mihon-cookies.json` 为明文 JSON；覆盖安装新版并启动/打开该源，确认文件变为 `dbx1:...` 密文、日志出现 `已加密迁移：mihon-cookies.json`，登录态仍有效（无需重新登录）。
- [ ] 新登录/网页登录写入 Cookie 后，文件始终为 `dbx1:` 密文，重启 App 后登录态保持。
- [ ] **Venera 源数据**：登录/设置后 `files/plugin-data/host.comic/...` 下对应 `<key>.json` 为密文；旧明文文件首读自动迁移且有日志。
- [ ] **Mihon 源偏好**：修改源设置/账号后 `shared_prefs/dockbox_mihon_source_<id>.xml` 中字符串值为密文；扩展仍能读到明文配置。
- [ ] **宿主源配置**：导入 Legado / Venera / hipy 文本源后 `files/source-configs/*.cfg` 为密文；重启 App 源可恢复；旧明文 cfg 首读自动迁移。
- [ ] 加密失败降级：如设备密钥库异常（可用测试替身/日志观察）时保留明文并记录日志，不丢登录态。
- [ ] `adb shell run-as com.sasa.box cat files/mihon-cookies.json` 不再直接出现明文 token。

## 5. 插件启停

- [ ] 「插件」控制台每个插件卡片有启用开关，初始为启用。
- [ ] 关闭 `host.comic`：底部手柄抽屉/顶栏下拉抽屉/宽屏侧栏中的漫画入口消失；聚合页不再出现漫画源；发现/搜索不再命中其源；`host.comic/content.filter` 子插件绑定暂停（日志/行为确认）；控制台仍显示该插件且开关为关闭。
- [ ] 重启 App：`host.comic` 仍保持停用（导航入口仍无漫画入口，开关仍关闭）。
- [ ] 重新启用 `host.comic`：漫画 Tab 恢复，已导入漫画源与设置/登录态仍在，聚合搜索恢复命中。
- [ ] 关闭子插件（如 `addon.video.testfilter`）：其扩展点绑定暂停；重新启用恢复。
- [ ] 停用状态下卸载插件再从新安装：新装默认启用，无残留停用标记。

## 6. 明文 HTTP 收敛与白名单

- [ ] 新装/覆盖安装后抓包或访问 `http://` 接口被默认阻止（`network_security_config` 默认禁止明文）。
- [ ] 导入一个包含 `http://` 域名的源（Mihon APK / Venera JS / Legado JSON / URL）：导入被拦截并提示域名；「通用 → HTTP 明文白名单」出现待确认域名。
- [ ] 点击「允许」后重试导入成功；该源 http 请求/图片可正常加载（OkHttp 层放行）。
- [ ] 点击「拒绝」后待确认项移除，重试仍被阻止。
- [ ] 已允许域名可「移除」，移除后该域名 http 再次被阻止。
- [ ] 已知取舍：WebView 打开 `http://` 页面仍被系统禁止明文（需 HTTPS）；记录是否影响目标源的网页登录。
- [ ] 观察日志无 `ClassCastException`/`NoSuchFieldException` 等 Platform 包装异常（release 包同样验证 ProGuard 保留规则）。

## 7. 回归与异常

- [ ] 冷启动无闪退；启动警告显示正常；插件装载失败不影响其他插件。
- [ ] 安装/卸载/启停与市场批量安装并发操作无 ANR/死锁；安装中查询 UI 不长时间卡顿。
- [ ] 卸载 HOST 级联卸载子插件并清理目录、数据目录与停用记录。
- [ ] 真机内存/流量无异常增长；自定义 Dock + WebView 页面反复进出无泄漏崩溃。

## 8. R2 新功能验证（2027-01-02）

### 8.1 审查修正项

- [ ] 构造含重复同名条目（含 `./plugin.json` 路径变体）的 zip：SAF 导入或市场安装被拒绝并提示「重复条目」，不会落盘。
- [ ] 日志页/控制台：`DockBox/Net` 无「明文白名单桥接安装失败」；通用页显示「明文白名单桥接已生效」。用 `adb logcat -s DockBox/Net` 验证。
- [ ] emulator instrumented 冒烟包含 `cleartextAllowlistBridgeBlocksAndAllowsByHost` 且通过。
- [ ] 通用页「敏感数据加密」：所有文件正常时显示已加密；模拟加密失败后列出文件名并可点「重试加密」恢复。

### 8.2 permissions 软隔离

- [ ] 安装一个未声明 `network` 的测试插件，其 `onInstall` 调用 `context.http()` 被 `SecurityException` 拒绝（安装失败/日志可见）；声明后恢复正常。
- [ ] 未声明 `runtime.python` 的插件调用 `context.runtime("python")` 被拒绝；`host.video` 正常。
- [ ] 未声明 `webview` 的 HOST 自定义 Dock/customScreen 包含 `WebView` 时被拒绝显示并提示原因；声明 `webview` 的 `host.comic` 正常。
- [ ] 文档确认边界：直接用 `new OkHttpClient()` 或反射可绕过，不是安全沙箱。

### 8.3 分仓库与市场

- [ ] 主仓 CI（Build APK + emulator smoke）全绿；`DockBox-plugins` CI 全绿，Release `v1.0.0` 的 `.sasap` 含 `SIGNATURE` 且 `market.json` 自动更新（sha256/size/updatedAt）。
- [ ] 卸载主仓旧 `host.comic`/`host.novel` 后，应用内「市场」从新索引安装迁出后构建的已签名 `host.comic` 1.6.0 与 `host.novel` 2.0.0，能正常打开并使用。
- [ ] 主仓 `settings.gradle.kts` 不再包含 `plugin-comic`/`plugin-novel`。

### 8.4 stable 发布通道

- [ ] 推送 tag `v0.2.0`（或 Actions 手动 `release=true` + `release_tag=v0.2.0`）后生成正式 Release（非 prerelease，不覆盖 nightly），主 APK 与 runtime-python APK 版本号同为 `0.2.0` 且签名一致、可互相绑定。
- [ ] Release Notes 按 feat/fix/docs/其他分类；`nightly` 通道仍随 main 更新。
- [ ] 现有 ProGuard 规则在 release 包中仍保留 `CleartextPlatformBridge`/OkHttp Platform（安装 release 包后 `DockBox/Net` 显示桥接已生效）。

### 8.5 备份导出 / 恢复

- [ ] 通用页导出 `.dockbox-backup`：包含书架/历史/进度、源配置、插件启停、索引源、UI 设置、TOFU 公钥；确认文件内不含 Cookie/登录态明文与私钥。
- [ ] 修改/清空数据后导入：出现预览清单（条目数量、来源版本、schemaVersion、不包含项提示），分别测试「合并导入」与「覆盖导入」。
- [ ] 合并：保留现有数据并覆盖同名条目；覆盖：清空书架/历史/进度后恢复一致。
- [ ] 损坏包（截断/随机文件/未来 schemaVersion/缺 manifest）被拒绝并给出明确错误。
- [ ] 换机/清除应用数据后导入：源配置密文无法解密，提示需重新登录/导入源；插件需重新安装包（备份仅含启停状态）。

### 8.6 downloader 扩展点与离线阅读

- [ ] 详情页章节列表每章显示「缓存」按钮；缓存漫画章节时显示进度/结果；缓存完成后占用大小与已缓存章数更新。
- [ ] 断网后打开已缓存漫画章节：阅读器显示离线图片；缓存小说章节：阅读器显示离线正文。
- [ ] 缓存文件位于 `files/plugin-data/<hostId>/downloads/`；「删缓存」与聚合页「清除全部缓存」可释放占用。
- [ ] 挂载第三方 `downloader` 子插件时优先使用插件实现；未挂载时回退「内置离线下载」。
- [ ] 视频/音频等非图片/文本载荷缓存失败并给出提示，不留下半成品。

### 8.7 国际化

- [ ] 系统语言设为 English：通用/市场/权限/安装确认/备份/离线下载等界面显示英文，无未翻译中文残留（插件名称/源内容除外）。
- [ ] 系统语言设为中文：默认中文显示正常。
- [ ] 市场索引条目包含 `i18n.en` 或 `userTitleEn` 时，英文环境显示英文标题/简介，缺失字段回退中文，不破坏旧索引解析。

## 9. Material 3 + Venera 交互（Phase B/C）

> 主题：Compose 原生 Material 3 + 动态取色；交互参考 Venera-Next（GPL-3.0）。
> 自动化基线：JVM 截图 50 张（原有 8 屏 × 浅/深/AMOLED × 手机/平板 48 张 + 底部上拉抽屉打开浅/深 2 张）+ Compose UI 测试（7 旧 + 12 新 + 底部手柄/手势仲裁）由 CI 验证；下列需真机/模拟器人工确认手感。

### 9.1 手机形态（宽度 < 600dp）

- [ ] 底部不再有常驻 `NavigationBar`；底部常驻 `BottomNavHandle` 手柄（胶囊 + 当前页标题），随当前页切换更新标题；手柄占布局空间不遮挡列表最后一项内容。
- [ ] 点手柄打开底部上拉抽屉（顶部两角 24dp 圆角，高约内容区 60%，夹在 320–560dp）；抽屉打开时 scrim 覆盖手柄；点 scrim / 返回键 / 下滑 / 选择目的地均可关闭；选中项关闭后 Pager 平滑切到对应页。
- [ ] 在手柄上向上拖 >48dp 且纵向 > 横向 1.5 倍 → 抽屉打开并跟手；在内容区（LazyColumn/Pager）上向上拖 → 不打开抽屉，列表未到底时正常滚动。
- [ ] 在手柄上横向拖 → 不打开抽屉也不翻页；斜向拖（横 60 / 纵 50dp）不打开抽屉。
- [ ] 系统手势条区域起手上拉不触发抽屉（手柄手势区位于系统手势条之上，不进入系统区）。
- [ ] 顶部抽屉与底部抽屉互斥：一个打开时再触发另一个（☰、顶栏下拉或手柄上拉）只显示后者；scrim 点击只关闭当前自己的抽屉。
- [ ] 顶部标题栏下拉（>48dp 且纵向 > 横向 1.5 倍）仍打开顶部下拉抽屉；内容区下拉不打开；斜向滑动（横 60 / 纵 50dp）不打开；抽屉打开/关闭动画 200–250ms 顺滑，关闭后 Pager 横滑立即恢复。
- [ ] 点击 ☰ 图标同样打开顶部抽屉；抽屉内点「编辑顺序」进入编辑态，长按芯片拖动可重排，松手顺序写入；每芯片角落上下移按钮仍可用（无障碍兜底）；辅助功能朗读含「编辑顺序」与拖动提示；底部手柄朗读「导航：<当前页>」。
- [ ] 抽屉内不再显示版本号；版本号出现在「通用 → 关于」。
- [ ] 「通用 → 外观」主题源只有「跟随壁纸」与「自定义颜色」两项；自定义颜色仅在选中「自定义颜色」时显示输入框；输入非法色值不崩溃并回落。
- [ ] Android 12+ 选择「跟随壁纸」切换桌面壁纸后重开应用主题颜色随之变化；「纯黑背景」在深色下为纯黑表面；切主题后打开自定义 View 插件（如 `host.test`）读取到的主题快照颜色与宿主一致。
- [ ] 从旧版本升级（旧备份含 `themeSource=iris/mint/...` 与 `density`）：启动不崩溃，主题源为「跟随壁纸」，旧 `libraryLayout` 仍生效；导入含旧 `themeSource` 与 `density` 的 `.dockbox-backup` 成功，density 被忽略。
- [ ] 通用页分组为「外观 / 翻页 / 网络 / 数据 / 诊断 / 关于」的 ListItem 列表，无旧卡片分组；开启「仅边缘滑动切页」后仅左右边缘 ~24dp 起手翻页，纵向滚动不误触。

### 9.2 宽屏三态（横屏/平板/折叠屏）

- [ ] `600dp ≤ 宽度 < 1300dp`：左侧显示收起 `NavigationRail`（仅图标），底部手柄隐藏，☰ 隐藏；顶栏显示搜索图标；点击导航项切换页面，页面不随横向拖动翻页。
- [ ] `宽度 ≥ 1300dp`：左侧显示展开导航（图标 + 文字，PermanentDrawerSheet 样式），底部手柄隐藏，☰ 隐藏；点击切换页面不翻页。
- [ ] 宽度跨过 600 / 1300dp 断点旋转或折叠展开时，导航形态即时切换且当前选中目的地不丢失。
- [ ] 宽屏下点击顶栏搜索图标进入当前 HOST 搜索 Tab（无 HOST 搜索能力时进入聚合搜索并自动聚焦展开搜索态）。
- [ ] `edgeOnlyPageSwipe` 仅在手机形态影响翻页；宽屏形态不受其影响（本来也不翻页）。

### 9.3 折叠顶栏、HOST Tab 与搜索态

- [ ] 聚合/发现/搜索/市场页向上滚动列表：`LargeTopAppBar` 收起为小标题，向下滚回顶部展开；顶栏折叠时在顶栏下拉不打开抽屉（先回顶部）。
- [ ] 打开 HOST 页面：四个子 Tab（发现/搜索/源/设置）位于顶部 `ScrollableTabRow`，最右侧有「设置」入口；切换 Tab 内容淡入淡出，`subTab` 状态保持；重启或返回时子 Tab 状态按既有逻辑恢复。
- [ ] 聚合搜索与 HOST 搜索：点击收起态搜索栏展开全屏搜索态；输入关键字后点「搜索」/输入法搜索键执行；有搜索结果时展示结果，单源失败显示局部错误横幅且其它源结果保留。
- [ ] 全屏搜索态按系统返回键：第一次仅收起搜索态回到原页面，不退出页面/应用；再次返回才退出；点顶部返回箭头同样只收起搜索态。
- [ ] 搜索态收起后，原页面仍保留上次搜索结果或搜索栏，不丢失输入的关键字（按现有实现）。

### 9.4 封面双模式、滚动条与反馈

- [ ] 聚合页书架/历史、HOST 发现页、搜索结果统一封面组件；「详细」模式显示封面 + 标题 + 作者/来源 + 角标，「画廊」模式仅封面 + 角标；封面加载中显示占位/进度，404/失败不崩溃。
- [ ] 聚合页与发现页可切换显示模式：详细 / 画廊 / 列表；切换后立即生效，杀进程重开保持（`libraryLayout` 持久化）；旧 `compact` 值按兼容行为展示。
- [ ] 章节列表、诊断列表、市场长列表右侧出现滚动条；上下拖动滚动条可快速定位且不误触 Pager 横向翻页；内容不足一屏时滚动条不显示。
- [ ] 执行会产生提示的操作（如导入失败、重新检测运行时、清缓存等）：底部显示 Snackbar，无 Toast；Snackbar 不遮挡底部手柄/底部抽屉关键操作。
- [ ] 卸载/覆盖导入/删除等危险确认仍为 `AlertDialog`，确认按钮为 error 色；取消不产生副作用。

### 9.5 性能人工观察（对比 `ead2ab0`）

> 说明：本阶段未在真机上做同设备冷启动耗时与 `gfxinfo` 帧时间的自动化定量对比，标注为**人工观察项**；静态上 Pager 参数与手势路径未变，新增仅顶栏 `pointerInput`、滚动条纵向拖拽、`DockBoxTheme` 的 `SideEffect` 快照写入（纯字段映射）与 HOST Tab 切换淡入淡出。

- [ ] 同设备安装对比版本（`ead2ab0` 与当前分支）后各冷启动 5 次：`adb shell am start -W -n com.sasa.box/.ui.MainActivity` 的 `TotalTime` 无肉眼/数值劣化（±10% 内）。
- [ ] 在聚合/发现/市场页连续上下滚动与左右翻页 30 秒：`adb shell dumpsys gfxinfo com.sasa.box reset` 后观察 `Janky frames` 无明显增加（与对比版本同场景接近）。
- [ ] 顶栏下拉抽屉打开/关闭、HOST 子 Tab 切换、全屏搜索态展开/收起动画流畅（200–250ms），无明显掉帧；抽屉关闭后 Pager 横滑立即恢复。
- [ ] 打开含自定义 View 的 HOST 页面并反复进出 20 次：无泄漏、无崩溃，返回/切页流畅度无明显下降。

---

## 回传格式

请按以下格式回传失败项（通过项可只写勾选）：

```text
设备 / Android / APK 版本 / 提交：
失败项编号：
现象：
复现步骤：
logcat 摘要（DockBox/*）：
```
