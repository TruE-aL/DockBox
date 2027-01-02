# DockBox R2（P2）Agent Prompt

> 前置：R1（P1）已完成并通过审查。本文件第一部分可直接粘贴给 agent；第二部分是审查发现的问题说明（供用户与 agent 对照）。

---

## 第一部分：给 Agent 的 Prompt（直接粘贴）

````text
你在 DockBox 仓库（https://github.com/TruE-aL/DockBox，公开）上继续开发。基线：main@8a9e9f7（R1 已完成：市场+签名 TOFU+锁外生命周期+Keystore 加密+明文白名单+启停+emulator 冒烟，CI 全绿）。

先读：AGENTS.md、README、code-wiki/02、04、05、08、docs/PluginRepo.md、docs/ManualVerification.md。

## 纪律
- 内核零 app 依赖；DEX 插件 compileOnly 引用内核；插件契约只暴露原生 View。
- 不内置任何内容源；签名私钥只从 Secret DOCKBOX_PLUGIN_SIGNING_KEY 读取，禁止打日志、禁止落盘到仓库。
- 构建验证：./gradlew :sasa-kernel:testDebugUnitTest :plugin-comic:testDebugUnitTest :plugin-novel:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :plugin-comic:packageSasap :plugin-novel:packageSasap --no-daemon -Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2
- 每项任务独立 commit 推 main，CI（含 emulator 冒烟）必须全绿；文档同步（README/code-wiki/AGENTS）。

## 任务 0：R1 审查修正（先做）
1. zip 重复条目防护：PluginSignature.canonicalDigest 与 PluginInstaller.unzip 都要拒绝同名重复条目（防"验签内容≠安装内容"的解析分歧），补单测。
2. CleartextPlatformBridge 目前反射替换 OkHttp 全局 Platform 且 catch 全静默：① install 失败必须记日志（用户可在日志页看到"明文白名单未生效"）；② 在 emulator instrumented 冒烟里加一条断言：白名单域名的 http 请求可发、非白名单域名被拒绝；③ 在 08-dependencies.md 注明该桥接依赖 OkHttp internal 字段（platform / access$setPlatform$cp），OkHttp 升级必须回归此项，并核对现有 ProGuard 保留规则在 release 构建同样生效。
3. EncryptedTextFile 加密失败降级明文写入的取舍保留，但要在通用页/设置加可见提示：存在未能加密的敏感数据文件（列出文件名），并提供重试入口；不得让降级永远无声。
4. PluginTrustStore 的 FirstUse 确认文案补充一句引导：「请确认该插件来源渠道可信；首次信任后同密钥不再提示」（若已有类似文案则跳过）。

## 任务 1：permissions 软隔离落地（讲清边界，不许夸大）
- PluginContext.http()：未声明 network 权限的插件调用即抛 SecurityException（含说明）；声明了才返回 client。
- PluginContext.runtime("python")：要求声明 runtime.python；webview 权限用于 HostUiProvider/customScreens 中使用 WebView 的场景，宿主封装入口做校验。
- pluginDataDir/cacheDir 之外的文件能力不做内核级承诺。
- 文档必须明确：DEX 插件与宿主同进程，直接 new OkHttpClient() / 反射仍可绕过，以上只是"声明式软隔离 + 意外防护"，不是安全沙箱；真正硬隔离是独立进程（本轮不做，只在 02-architecture.md 记录为后续选项）。
- 单测覆盖各权限拒绝/放行路径。

## 任务 2：分仓库执行（docs/PluginRepo.md 落地）
- 内核打 tag v0.1.0（sasaVersion=0.1.0），确认 publish-kernel.yml 把 com.sasa.box:sasa-kernel 发到 GitHub Packages。
- 把 plugin-comic、plugin-novel 源码迁到 TruE-aL/DockBox-plugins（保留主仓历史即可，插件仓库可用 git subtree add 或直接复制+注明来源 commit，二选一并在 PR 描述说明）。
- 插件仓库 CI：构建 .sasap → 用 DOCKBOX_PLUGIN_SIGNING_KEY 签名（把该 secret 也在插件仓库配置，由用户完成）→ Release 发版 → 自动更新 market.json（版本/sha256/size/updatedAt）。
- 主仓 settings.gradle.kts 移除迁出模块；app 不再内置这些插件的构建任务；插件 compileOnly 改 com.sasa.box:sasa-kernel:0.1.0（settings 里已有凭据条件注册逻辑，照用）。
- 冻结规范写进 AGENTS.md：内核 apiVersion=1 的兼容承诺（新增可选字段不升版、破坏性变更升版）与发版流程。
- 验收：插件仓库独立 CI 出包并更新索引；主仓 CI 全绿；本地市场能装到迁出后构建的 host.comic/host.novel。

## 任务 3：stable 发布通道
- 在现有 build.yml 的 workflow_dispatch release 输入基础上完善：tag v*（建议首个 app v0.2.0）触发正式 Release（非覆盖 nightly），Release Notes 自动生成（按 commit 分 feat/fix/docs），主 APK 与 runtime-python 同版同签名发布。
- nightly 保持现状；README 增加两个通道的说明与下载指引。

## 任务 4：备份导出 / 恢复
- SAF 导出单个 .dockbox-backup（zip）：书架/历史/进度（含 LibraryStore schemaVersion 与迁移钩子）、源配置（加密密文原样导出并注明"仅本机可解密"，或询问用户后排除凭据，二选一并写清楚）、插件清单与启停状态、索引源设置、UI 设置、TOFU 信任库。
- 导入：预览内容清单 → 选择合并或覆盖；版本不兼容明确报错。
- 明确不导出：私钥、Cookie/登录态明文（若选择导出密文须提示用户换机后需重新登录）。
- 单测：导出→清空→导入后数据一致；损坏包拒绝。

## 任务 5：扩展点消费方（只做一个，别铺开）
- 实现 downloader 扩展点消费方：书架条目支持缓存指定章节（漫画图片/小说文本），阅读器离线可读，存储计入插件数据目录，提供删除与占用展示；宿主提供默认 Downloader 实现即可，无需第三方插件。
- 其余扩展点（翻译/search.rank/音乐 HOST）本轮不做。

## 任务 6：国际化（中英）
- app 与内核用户可见字符串抽资源，默认中文、英文完整翻译；市场索引的 userTitle/userBenefit 等多语言字段做可选 en 覆盖（schema 向后兼容）。
- ManualVerification.md 增补本轮功能的真机验证项。

## 交付
- 每任务 commit 推 main、CI 全绿；文档同步；汇总完成项/取舍/未完成及原因。
````

---

## 第二部分：R1 审查记录（2027-01-02）

### 核实为真实且质量良好的点

- **验签链路完整**：`inspectDetailed` 验签 + **`install()` 第 1.5 步再验一次**（防 prepare 后包被替换的 TOCTOU），Invalid/Malformed 直接拒绝；清单声明 `pubkeyId` 与签名不一致也会拒绝。
- **规范化摘要设计正确**：路径 UTF-8 字节序排序 + `path‖0x00‖uint64_be(len)‖content`，与 `tools/sign-sasap`  Python 端逐字节一致；条目长度不一致抛错。
- **TOFU 默认公钥安全**：默认 `pubkeyId=618343aac77a05df` 始终走内置硬编码公钥，攻击者仿冒该 id 只会反复触发"换钥二次确认"，无法静默污染信任库；FirstUse/KeyChanged 均有 UI 文案。
- **SecretBox**：AES/GCM 随机 12 字节 IV + 128bit tag、`dbx1:` 版本前缀、原子写、Keystore 主密钥不可导出。
- **内核状态机**：INSTALLING/INSTALLED/UNINSTALLING + 查询按状态过滤，第三方回调锁外，新增并发单测。
- **市场**：缺 sha256 直接失败（强制完整性好）；ETag 缓存、依赖闭包、ABI 过滤落地；线上 `market.json` 与 v1.0.0 Release 两个签名 HOST 已核实真实存在。
- **CI**： emulator runner 真实执行 `connectedDebugAndroidTest`，不是只编译。
- R0 审查的三处遗留（导入格式、自定义 Dock 源管理兜底、View 释放）均已修复。

### 发现的问题（已全部列入任务 0）

| 级别 | 问题 | 说明 |
|---|---|---|
| 低-中 | zip 重复同名条目未拒绝 | 验签与解压的解析一致性问题，加固即可，当前无可利用路径（追加条目会使签名失效） |
| 低-中 | `CleartextPlatformBridge` 反射替换 OkHttp 全局 Platform 且失败全静默 | OkHttp 升级/R8 可能悄悄失效，需日志 + instrumented 断言 + 版本警戒 |
| 低 | 加密失败降级明文无用户可见提示 | 避免丢登录态的取舍合理，但应可见、可重试 |
| 提示 | TOFU FirstUse 缺少核对渠道引导 | 文案级 |

### 用户注意

- **R1 的兼容性说明保留**：WebView / HttpURLConnection 的 http 仍受系统禁明文限制（白名单只覆盖 OkHttp）；第三方源用 http 的 WebView 页面需要 https。
- **pubkeyId 与指纹脱钩是刻意设计**（便于轮换），安全性由 TOFU 二次确认兜底，审查未发现绕过。
- **分仓库执行前**：需要在 `DockBox-plugins` 仓库也配置 Secret `DOCKBOX_PLUGIN_SIGNING_KEY`（用你保存的私钥），并确认该仓库 Settings → Actions → Workflow permissions 为 Read and write（否则 CI 无法更新 market.json/发 Release）。
- 真机人工验证（`docs/ManualVerification.md`）仍是最高优先级的用户侧事项，R2 的功能验证项会继续加在上面。
