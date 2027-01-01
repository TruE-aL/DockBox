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

- [ ] 主界面左右整页拖动跟手，松手吸附到相邻页；首页左边缘右滑可打开抽屉，其余页横向手势不被抽屉抢占。
- [ ] 通用页开启「仅边缘滑动切页」后，仅左右边缘 ~24dp 起手生效，纵向滚动不误触。
- [ ] 漫画阅读器（`host.comic` 内置）：纵向连续 / 左翻 / 右翻；左右 30% 点击、音量键、进度条跳页正常；双击/双指缩放 1x–4x 与拖动不误触翻页；长条漫可正常上滑。
- [ ] 小说阅读器（`host.novel` 内置）：章节切换、目录跳转、字号/主题设置、滚动进度正常。
- [ ] `host.test` 自定义 Dock：横向滚动条拖动被插件 View 消费，不触发宿主切页；离开页面再进入无资源泄漏/崩溃。
- [ ] 聚合页：书架、继续阅读、历史、跨源聚合搜索与单源失败局部错误态正常。

## 2. 应用内插件市场

入口：侧边栏「市场」。默认索引 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`。

- [ ] 首次打开加载成功（无网络时显示错误态且不清空已有列表）；点击刷新可更新；右上角设置可增删索引源并保存刷新。
- [ ] 缓存：刷新一次后强制断网/使用不可达地址，仍能读取缓存并显示「来自缓存」/警告。
- [ ] 「推荐 / 全部 / 已装（含更新）」三个 Tab 正常；不兼容项（`minKernel` 过高或不支持 ABI）显示原因且不可安装。
- [ ] 未签名条目显示「未签名」红色徽章；已签名显示「已签名」。
- [ ] 选中依赖子插件（如 `addon.comic.translate` 依赖 `host.comic` + `addon.comic.filter`）：确认清单显示「将安装/更新 N 个插件」且顺序为依赖在前；确认后批量安装成功，控制台与侧边栏出现。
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
- [ ] 关闭 `host.comic`：侧边栏漫画 Tab 消失；聚合页不再出现漫画源；发现/搜索不再命中其源；`host.comic/content.filter` 子插件绑定暂停（日志/行为确认）；控制台仍显示该插件且开关为关闭。
- [ ] 重启 App：`host.comic` 仍保持停用（侧边栏仍无漫画 Tab，开关仍关闭）。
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
