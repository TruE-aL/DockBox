# DockBox P1 执行包：Agent Prompt + 用户准备清单

> 用法：把「第一部分」整段粘贴给执行 agent；「第二部分」是用户需要提前准备的事项。

---

## 执行状态（2027-01-01 已就绪，无需再准备）

- **市场仓库**：`TruE-aL/DockBox-plugins`（公开，main 已建），索引地址定为 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`（由 agent 生成）。
- **签名密钥**：Ed25519 密钥对已生成。私钥已写入主仓 Secret **`DOCKBOX_PLUGIN_SIGNING_KEY`**（PKCS#8 PEM，`-----BEGIN PRIVATE KEY-----`）；公钥已推送至 `DockBox-plugins/keys/plugin_signing_public.pem`。公钥 SHA-256 指纹：`618343aac77a05df6885a72d5ace6a4ceb311223dbeae58625f6efff5f73b2a1`（建议取前 16 位 `618343aac77a05df` 作为默认 `pubkeyId`）。
- **androidTest 设备方案**：定为 GitHub 免费 emulator runner（见任务 0 第 4 条）。
- **APK keystore secrets**：已确认 `DOCKBOX_KEYSTORE_*` 四项均在（2027-01-01 设置），无需处理。
- 私钥已由用户离线保存，执行 agent **不需要也不应该**获取私钥明文；CI 签名时从 Secrets 读取。

---

## 第一部分：给 Agent 的 Prompt（直接粘贴）

````text
你在 DockBox 仓库（https://github.com/TruE-aL/DockBox，私有）上继续开发。基线提交：31454e1（P0 已完成并 CI 通过）。

## 背景（必读）
先读：AGENTS.md、README.md、code-wiki/02、04、05、docs/SourceCompatibility.md。
P0 已交付：HorizontalPager 全页跟手翻页（+边缘兜底模式）、HostDockProvider/uiHint/onProgress 内核契约、UI 拆分 + AppViewModel、插件原地升级（备份/恢复/防降级）、安装确认页 + zip 限额、书架/历史/进度（LibraryStore，裸 SQLite）+ 聚合搜索、instrumented 冒烟（CI 仅编译，未跑设备）。

## 全局纪律
- 内核零 app 依赖；DEX 插件对内核与宿主库 compileOnly；插件契约只暴露原生 View。
- 不引入具体生态代码进 app；不内置任何内容源；不做 P2（分仓库、stable 通道、备份导出、国际化不在本轮）。
- 所有新增持久化要有迁移路径；所有文档随代码同步（README/code-wiki/AGENTS.md）。
- 构建验证（容器内）：
  ./gradlew :sasa-kernel:testDebugUnitTest :plugin-comic:testDebugUnitTest :plugin-novel:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :plugin-comic:packageSasap :plugin-novel:packageSasap --no-daemon -Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2
  每项任务尽量配 JVM 单测；提交推 main 后确认 CI 全绿。

## 任务 0：P0 审核遗留修正（先做，小项）
1. 文档漂移：外部导入已收窄为仅 .sasap/.zip（PluginInstaller.inspect / PluginBootstrap.preparePackage 均拒绝 .dex/.apk），但 README「插件包格式」仍写支持 .dex/.apk。统一：明确决策为「仅 .sasap/.zip」，修订 README 与 code-wiki 相关段落。
2. 自定义 Dock 的源管理可达性：HOST 实现 HostDockProvider 后，宿主四 Tab（含源管理/设置）被整页替换，用户可能无法再导入源。方案：在插件控制台为该 HOST 增加「源管理」入口（复用 HostSourcesTab，以独立页面/弹窗承载），保证无论是否自定义 Dock 都能管源；并在 HostDockProvider 注释与 05-plugins.md 中写明「自定义 Dock 需自管导航，源管理由宿主控制台兜底」。
3. HostModule 中插件 View 没有释放回调：给自定义 Dock / customScreens 的 AndroidView 增加 onRelease（若 View 实现约定的释放接口如 HostDockViewLifecycle.onRelease() 则调用，契约做成可选接口），防止 WebView/播放器类 View 泄漏；文档注明插件自管资源。
4. androidTest 设备方案定为 GitHub 免费 emulator runner：先评估 QuickJS native 与宿主其他 so 是否有 x86_64 变体；若有则补 x86_64 ABI 并用 reactivecircus/android-emulator-runner 跑 :app:connectedDebugAndroidTest（fetch 网络依赖的用例可排除或 mock）；若没有 x86_64 so，则在文档写明原因、保持 CI 仅编译 androidTest，不得强上模拟器。

## 任务 1：应用内插件市场（核心）
- 落地 market.json（以 docs/PluginRepo.md 为底，schema 字段：id/kind/contentType/version/engine/url/size/sha256/minKernel/parentId/extensionPointId/dependsOn/permissions/signature/author/展示文案/group/icon；增加 schemaVersion 与 updatedAt）。
- 市场源地址可配置（默认 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`；设置里可改、可添加多个索引源）。
- 拉取与缓存：OkHttp + ETag/Last-Modified 缓存；索引解析失败有局部错误态。
- 过滤与依赖闭包：按 kernelVersion（minKernel）与 ABI 过滤；选中插件后解析 parentId/dependsOn 闭包，一次性给出「将安装 N 个插件」确认清单，批量安装走 P0 的 prepare/confirm 流程（拓扑顺序installAll）。
- 下载：显示进度；sha256 强制校验（requireSha256=true）；失败清理临时文件。
- 更新检查：已装插件版本 vs 索引版本，提供「更新」入口，走 P0 原地升级路径。
- 市场 UI：推荐/全部/已装(含更新)三个视图；未签名插件标注「未签名」风险徽章。
- 验收：本地 mock 索引（可用 app assets 或测试 HTTP 服务）完成端到端安装、依赖闭包、升级、哈希不匹配拒绝；JVM 单测覆盖索引解析/过滤/闭包/版本比较。

## 任务 2：Ed25519 签名 + 权限声明（信任链 L2/L3）
- 清单新增可选字段：permissions: List<String>（枚举：network / storage / runtime.python / webview）、signature、pubkeyId；新增可选字段不升 apiVersion，反序列化沿用专用 Deserializer 并补归一化。
- 签名格式：.sasap 内附 SIGNATURE（对 plugin.json + classes.dex 等规范化字节序列的 Ed25519 签名），规范写进 05-plugins.md，保证可复现（条目排序、排除签名自身）。
- 实现库：minSdk 24 不能依赖系统 Ed25519（API 33+），使用 Tink 或 BouncyCastle，选其一并写进依赖文档。
- TOFU：首次安装某 pubkeyId 记录公钥；同 id 换钥弹二次确认；未签名插件保持可装但有风险徽章与确认页警示。
- 已就绪资源：主仓 Secret `DOCKBOX_PLUGIN_SIGNING_KEY`（PKCS#8 PEM 私钥，CI 签名时读取，禁止打印到日志）；公钥在 DockBox-plugins 仓库 `keys/plugin_signing_public.pem`，默认 `pubkeyId = 618343aac77a05df`。
- 提供签名工具：Gradle task 或独立脚本 `tools/sign-sasap`，输入私钥与 .sasap 输出签名后包，供 CI/插件作者使用。
- permissions 落地到确认页展示（图标+中文说明）；PluginContext 本轮先做「声明+展示+文档」，能力硬隔离（按声明白名单拦截）留到下一轮，代码里留好拦截点注释。
- 验收：签名/验签/篡改检测/换钥确认单测；权限在确认页正确展示。

## 任务 3：内核锁外生命周期（并发修正）
- 现状：SasaKernel.installAll 全局锁内执行插件 onInstall 等第三方代码。
- 改造：预检/拓扑锁内完成；引入 INSTALLING 状态；onInstall/onEnable/onUninstall 等回调移到锁外；状态提交原子化；防止同一插件并发装卸。
- 验收：新增并发单测（onInstall 内起线程回调内核不死锁、安装中查询不长时间阻塞、失败回滚语义不变）；现有 18 用例全绿。

## 任务 4：数据保护（Keystore + cleartext 收敛）
- Cookie/登录态/源认证信息：AndroidKeyStore AES/GCM 加密落盘；PersistentCookieJar 与源配置中的敏感字段迁移（启动时检测旧明文 → 加密写入 → 清除明文），迁移失败要有日志且不丢登录态。
- usesCleartextTraffic 全局 true 改为 networkSecurityConfig 默认禁明文；源声明的 http 域名经用户确认后加入白名单持久化（Mihon/Venera/Legado 源导入或首次访问 http 时弹确认）。若实测某生态无法枚举域名，给出替代设计并说明取舍，不得默默退回全局放开。
- 验收：加解密往返、旧数据迁移、明文拦截与白名单生效的单测/真机验证记录。

## 任务 5：插件启停落地
- setEnabled 状态持久化；禁用后：该插件的源从 sourcesOf/发现/搜索/聚合中不可见且调用被内核拦截（返回明确错误），子插件绑定暂停；启用后恢复。
- 插件控制台加开关；卸载逻辑复用现有级联。
- 验收：禁用-重启-仍禁用；禁用期间聚合搜索不再命中该插件源；单测覆盖。

## 交付
- 每任务独立 commit（或合理拆分），推 main，确认 CI 全绿。
- 更新 README/code-wiki/AGENTS.md；补 docs/SourceCompatibility.md 之外另写一份「真机人工验证清单」（翻页手感、市场安装、签名警示、Cookie 迁移、启停）交回给用户执行。
- 汇总：完成项/偏差与取舍/未完成及原因。
````

---

## 第二部分：用户提前准备清单

| # | 准备事项 | 说明与建议 | 紧迫度 |
|---|---|---|---|
| 1 | **撤销已泄露的 PAT，换 fine-grained token** | 旧 token 已在对话暴露。新 token 权限：`DockBox` 仓库 Contents: Read/Write（推代码）、Packages: Read/Write（后续内核 AAR 发 GitHub Packages）、Actions: Read（查 CI）。只授必要仓库 | **立即** |
| 2 | **建市场仓库 `TruE-aL/DockBox-plugins`** | 必须**公开**（App 无凭据拉取 raw 索引）。先放空 README 即可，`market.json` 由 agent 生成后你 review 再合并。私有主仓不适合放市场索引 | 任务 1 开工前 |
| 3 | **生成插件签名 Ed25519 密钥对** | 与 APK keystore 是两回事（APK keystore 现有 `DOCKBOX_KEYSTORE_*` secrets 保持不变）。命令：`openssl genpkey -algorithm ED25519 -out plugin_signing_private.pem`，公钥 `openssl pkey -in plugin_signing_private.pem -pubout -out plugin_signing_public.pem`。私钥存 CI Secret（如 `DOCKBOX_PLUGIN_SIGNING_KEY`）+ 本地离线备份；公钥可公开进市场索引 | 任务 2 开工前 |
| 4 | **arm64 真机装最新 nightly 做手感回归** | 对应提交 31454e1。重点：全页横向翻页跟手度、漫画阅读器左右翻页/缩放是否误触、抽屉在第一页边缘手势、自定义 Dock 示例页（host.test）表现、书架/聚合搜索。问题直接反馈给 agent | 本周 |
| 5 | **收集真实源样本** | 每生态 3 个：Mihon 源 APK、venera-configs 的 JS 源、Legado 书源 JSON、CatVod/hipy 的 py 源。填 `docs/SourceCompatibility.md`。这是 P0 遗留、P1 之后最大的未闭环项 | 持续 |
| 6 | **拍板 androidTest 设备方案** | 二选一：① Firebase Test Lab（需 GCP 项目+计费，真机最稳）；② GitHub 免费 emulator runner（零成本，但需要 x86_64 ABI 支持，QuickJS native 是否有 x86_64 .so 要 agent 先评估）。个人项目建议先走 ②，不行再 ① | 下次迭代前 |
| 7 | **确认 CI 签名 secrets 仍在有效期** | `DOCKBOX_KEYSTORE_BASE64 / DOCKBOX_KEYSTORE_PASSWORD / DOCKBOX_KEY_ALIAS / DOCKBOX_KEY_PASSWORD` 决定主 APK 与 Python 运行时能否覆盖升级；换机会导致用户必须卸载重装 | 顺手检查 |
| 8 | **（可选）给 agent 的运行时环境约定** | Operit 容器路径、gh-proxy 使用、不要动 `backup-avbox-full` 分支；agent 若直接推 main，建议你本地先拉一个 `p1-dev` 分支让它提 PR，方便 review | 推荐 |

**不需要你准备的**：Keystore 加密、市场 UI、签名工具、内核锁改造都由 agent 完成；分仓库（P2）现在不用建更多仓库，等内核接口冻结后再说。
