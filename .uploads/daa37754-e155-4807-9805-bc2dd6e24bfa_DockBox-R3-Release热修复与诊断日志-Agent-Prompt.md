# DockBox R3：Release 插件 ABI 热修复 + 错误/崩溃诊断日志

> 用法：将本文件全文交给执行 agent。本轮可以直接修改代码，但不得只根据文字猜测就发版，必须用 Release 主 APK + 实际市场插件包完成设备回归。

## 一、背景、基线与用户故障

- 主仓：`TruE-aL/DockBox`，审查基线 `main@acb45e9`。
- 插件仓：`TruE-aL/DockBox-plugins`，审查基线 `main@5d7fffa`。
- 用户安装 P2 发布的正式版后，从市场导入漫画插件失败：
  - `批量安装中断：漫画失败（插件 host.comic 实例化失败：Inv...`
- 用户随后确认：**小说插件也无法导入**。因此优先排查宿主公共加载链路，不要把它当成漫画、小说两个独立 bug。
- 当前 `DockBox-plugins` 已配置 CI Secret `DOCKBOX_PLUGIN_SIGNING_KEY`，不要重新生成、读取输出或替换签名密钥。

开始前先拉取两个仓库最新 main；若基线已前进，先核对新提交是否已处理本任务，避免重复修复或覆盖他人变更。

## 二、已经查到的静态证据与根因判断

### 2.1 Release 的 R8 混淆破坏了跨 DEX ABI（最高优先级）

实际下载并反编译了：

- 主仓 Release `v0.2.0` 的 `dockbox_0.2.0_release.apk`；
- 插件仓 Release `v1.0.0` 的 `plugin-comic-1.6.0.sasap`、`plugin-novel-2.0.0.sasap`。

两个插件的入口构造器都有同一调用：

```text
new PluginManifest(
    ..., StandardExtensions.INSTANCE.getALL(), ...,
    926600, (kotlin.jvm.internal.DefaultConstructorMarker) null
)
```

但正式版主 APK 中对应的 `PluginManifest` 合成构造器描述符已经变为：

```text
PluginManifest(..., int, defpackage.me0)
```

`DefaultConstructorMarker` 被 R8 重命名/重新打包成了 `defpackage.me0`，插件仍按未混淆 ABI 调用。漫画和小说都会在构造 `PluginManifest` 时命中这里，因此会在反射实例化阶段共同失败，典型底层异常是 `NoSuchMethodError` / `NoClassDefFoundError`。

这不是单纯的 ProGuard 名称美观问题，而是**外部 DEX 与宿主之间的二进制 ABI 被破坏**。同类风险还包括：

- suspend 函数描述符中的 `kotlin.coroutines.Continuation`；
- Kotlin 默认参数合成构造器/方法中的 `DefaultConstructorMarker`；
- 插件直接引用的 Gson、OkHttp、Okio、Jsoup、协程、QuickJS、Compose、preference 等宿主提供类及其公开成员。

### 2.2 为什么 CI 没有发现

- `app/build.gradle.kts`：debug `isMinifyEnabled=false`，release 为 `true`。
- 当前设备 CI 只执行 `:app:connectedDebugAndroidTest`。
- `DockBoxSmokeTest` 没有导入真实 `host.comic` / `host.novel`，只验证内置 HOST、存储和明文桥接。
- 因而“assembleRelease 成功 + debug 冒烟成功”不能证明外部插件能在 Release 中加载。

### 2.3 真正的异常被包装和 UI 二次截断

- `DexPluginLoader.kt:169-171`：反射实例化失败后只取 `it.message`，丢弃 `InvocationTargetException.targetException` 和完整 cause/stacktrace。
- `PluginBootstrap.kt:753-790`：catch 后继续只保留 `e.message`，`Log.w` 没有传 Throwable。
- `MarketPanel.kt:377`：最终错误只进 Toast，用户只能看到截断的 `Inv...`，无法复制或导出。

## 三、目标任务 0：先复现并固定证据（P0）

1. 在未修复的 `v0.2.0` Release 主 APK 上，用免费 Android emulator 分别导入现有已签名漫画、小说包，记录完整 logcat。
2. 确认最底层 cause、发生类、方法描述符；同时用 debug 做对照，说明 debug 是否成功。
3. 保存修复前关键证据到最终报告：完整异常、Release 中构造器描述符、插件期望描述符。
4. 如果用户实际使用的是 nightly debug，也要继续完成 Release ABI 修复，因为静态证据已证明 Release 必然存在 ABI 风险；同时根据 debug 的完整 cause 排查另一条公共链路，不能忽略。

## 四、任务 1：修复整个宿主插件 ABI，而不是只绕过两个插件（P0）

1. 明确定义“宿主向外部 DEX 暴露的 ABI 表面”，至少包括：
   - `com.sasa.box.kernel.**` 的公开契约、公开方法/构造器及签名涉及类型；
   - `DefaultConstructorMarker`、`Continuation` 等 Kotlin 编译器生成代码依赖的运行库类型；
   - 构建文件中声明为 `compileOnly`、由宿主提供给漫画/小说插件的第三方库公开 API。
2. 在 `sasa-kernel/consumer-rules.pro`、必要的 `app/proguard-rules.pro` 中建立一致、可维护的保留规则。保留的不只是宿主类名，还必须防止公开成员描述符中的类型被重命名。
3. 优先精确保留 ABI 包和公开成员，不要为了省事对全 App 使用一条无差别 keep；记录 Release APK 体积变化。
4. 不要采用以下虚假修复：
   - 删除漫画/小说的 `StandardExtensions.ALL`；
   - 只把 `DefaultConstructorMarker` 特判保留后就宣布整个 ABI 已解决；
   - 在两个插件中手写完整构造器参数来绕过当前一个错误；
   - 把插件重新塞回主 App，或把 `compileOnly` 内核改回打包进插件。
5. 给 ABI 加自动化防回归检查：对实际 Release APK 检查关键类/构造器/方法描述符，至少覆盖 `PluginManifest` 默认参数构造器、宿主内核 suspend 契约、`HostContentViewProvider`、`StandardExtensions`。
6. 除非确有内核源码/API 变更，不要为这次宿主侧修复随意重发或覆盖 `sasa-kernel:0.1.0`；API 版本与发布包版本必须分开考虑。

## 五、任务 2：保留完整异常原因链，并提供可操作的错误详情（P0）

1. 让 `PluginLoadError` 支持 `cause`，所有包装异常保留原始 Throwable。
2. 反射调用失败时识别 `InvocationTargetException.targetException`：用户摘要可展示最有意义的底层原因，但日志必须包含原始完整堆栈，不能只保留一个 message。
3. 增加统一的异常格式化工具：输出 `异常类名 → cause → root cause`、安全裁剪后的关键堆栈、插件 id/版本、操作名。禁止在多处各写一套不同的 `e.message ?: simpleName` 逻辑。
4. `PluginBootstrap` 的导入、装载、回滚失败日志必须 `Log.e/w(tag, message, throwable)`；回滚异常要新增 suppressed 或单独立项记录，不能覆盖最初失败原因。
5. 扩展导入结果模型，使其携带错误详情或诊断报告 id，而不是让 UI 从一段字符串反推错误。
6. 市场/本地导入失败后展示持久可见的错误详情入口，至少支持：
   - 简短用户摘要；
   - “查看技术详情”展开区；
   - “复制错误报告”；
   - “导出诊断日志”。
7. 不再仅用长 Toast 展示堆栈。批量安装仍可按原约定失败即停，但成功项、失败项和剩余未执行项要清晰列出。

## 六、任务 3：本地错误/崩溃日志与导出功能（P0）

### 3.1 持久化诊断日志

新增统一的 `Diagnostics` / `DiagnosticLog` 组件，要求：

- 写入应用私有持久目录（崩溃后重启仍可读），同时镜像到 Logcat；
- 字段至少含 UTC 时间、级别、分类、操作、线程、消息、Throwable、报告 id；
- 记录应用版本/versionCode、Android API、设备 ABI、内核版本、相关插件 id/版本；不要采集设备唯一标识；
- 后台串行写入，日志系统自身任何失败不得造成 App 崩溃；
- 大小轮转与保留期并存，例如单文件约 1MB、总量 5–10MB、最多保留 7 天，执行时有上限且可单测；
- 启动时清理过期文件；并发写入不乱序、不损坏最后一条崩溃记录。

### 3.2 未捕获崩溃记录

在 `Application.onCreate` 尽早安装默认未捕获异常处理器：

- 同步、尽量无分配地保存崩溃堆栈及运行环境；
- 保存后调用之前的默认 handler，不吞掉系统崩溃流程；
- 防止重复安装和崩溃日志逻辑自身形成崩溃循环；
- 下次启动可提示“检测到上次异常退出”，提供查看/导出，不自动上传。

### 3.3 覆盖关键业务异常

逐步接入：内核启动、DEX 扫描/加载、导入/升级/回滚、市场索引/下载/安装、插件生命周期、源导入与请求、阅读器、备份恢复、下载任务。不要把所有 `runCatching` 改成逐条重复打印；优先在统一边界记录，避免同一异常刷屏。

### 3.4 查看、复制、导出和清空

在设置中新增“诊断日志”（同步补全中英文资源）：

- 查看最近错误和崩溃记录，可按级别/分类筛选；
- 单条复制技术报告；
- 通过 SAF 或 FileProvider 导出文本/zip，导出应包含版本信息与最近日志；
- 清空需确认，导出失败也要可见；
- 不依赖 adb、root 或读取其他应用日志。

### 3.5 隐私与安全

- 日志默认仅本地保存，不接入第三方上传；
- 对 Authorization、Cookie、Set-Cookie、token、密码、私钥、源配置内容、URL 查询参数等做脱敏；
- 不记录 HTTP body、书签正文、Cookie 值或 `DOCKBOX_PLUGIN_SIGNING_KEY`；
- 插件 id、插件版本、异常类名与堆栈可以记录；必要时对本地路径中的用户名脱敏；
- 导出页明确提示“堆栈可能包含来源域名，分享前请检查”。

## 七、任务 4：建立 Release + 真实市场插件的设备回归（P0）

使用现有免费 emulator runner，不引入付费服务。

1. 新增/调整 CI 执行 Release 设备测试，而不只是 `assembleRelease` 和 debug androidTest。
2. 测试必须使用**实际独立构建的未混淆插件 APK/.sasap**，不能只用与宿主同源码集编译的测试替身。
3. 下载并校验 `market.json` 中固定版本的漫画、小说包及其 SHA-256；签名验证按现有机制执行。网络产物可缓存，但不得跳过校验。
4. Release emulator 上至少验证：
   - 漫画单独导入成功；
   - 小说单独导入成功；
   - 两者批量安装成功；
   - `kernel.installAll` 成功、两个 HOST 可见、源工厂非空；
   - 杀进程重启后仍能扫描并加载二者；
   - 卸载/停用基础行为不回退。
5. 保留现有 debug 冒烟，新增 Release 测试不能替代旧测试。
6. 若 CI 使用 Release 签名，签名文件和插件私钥只从 Secrets 读取，禁止打日志；不要在测试报告中输出密钥或完整环境变量。

## 八、任务 5：修正发布版本纪律（P1，紧跟热修复）

1. 主 App 和 `runtime-python` 的 `versionCode` 当前都固定为 1。制定单调递增策略，热修复新版本必须高于 `v0.2.0`，两者兼容判断所需版本保持同步。
2. 建议主程序热修复版本为 `v0.2.1`，但发布前先由用户确认最终 tag。
3. 插件仓 workflow 当前把每次构建都覆盖上传到固定 `v1.0.0`，漫画/小说版本号不变却替换同 URL 内容。改为：
   - 插件源码变化必须同步提升对应 `plugin.json` 与入口 `manifest.version`；
   - Release tag/资产 URL 版本化且不可变；
   - 同一插件版本已发布时禁止覆盖不同内容；
   - `market.json` 指向新版本，旧版本保留以便回滚；
   - 本次若只修宿主，不需要为了“显得有更新”而虚增漫画/小说版本。
4. 给发布 workflow 加防呆检查：包内版本、入口 manifest、市场索引、Release 文件名和 SHA-256 一致。

## 九、P2 审查中顺带发现的安全缺口（P1，可在主线修复后处理）

`BackupArchive.readEntry()` 只有单条目 32MB 限制，没有累计解压大小限制；最多 512 条目意味着恶意备份仍可能耗尽内存。补充“总解压字节数 ≤ 128MB”的边读边计数与单测，不要盲目信任 ZipEntry.size。备份恢复覆盖模式还应评估失败事务性，避免删除现有配置后中途失败造成数据丢失。

## 十、测试要求

至少补充以下自动化测试：

- 异常包装保留 cause，能正确展开 `InvocationTargetException`；底层 cause/message/stacktrace 不丢失；
- Release ABI 描述符检查；
- 日志轮转、总容量、过期清理、并发写入、脱敏；
- 未捕获异常记录后调用原 handler，重复初始化安全；
- 导出文件可读且包含版本/插件信息，不包含 Cookie/token/私钥测试值；
- 备份累计解压限额；
- 两个真实插件在 Release 中安装与重启加载的 instrumented 测试。

执行主仓现有内核/App 单测、APK 构建、debug 与新增 Release androidTest；插件仓执行漫画/小说单测和打包。不要以“本地没有设备”为由跳过 CI 免费 emulator。

## 十一、验收标准

只有全部满足才可宣布完成：

1. 正式 Release APK 可分别及批量安装现有漫画、小说插件，重启后仍正常。
2. 修复报告写出真实最底层异常，不再停留在 `InvocationTargetException`。
3. Release 的跨 DEX ABI 有自动防回归，不依赖人工记住 ProGuard 规则。
4. 任意安装失败都能看到并复制根因；日志导出无需 adb。
5. 测试崩溃后重启可读到完整崩溃记录，隐私脱敏和日志上限生效。
6. 主程序 versionCode 递增；插件 Release 不再无版本变化地覆盖同名产物。
7. 两仓 CI 全部通过，报告中附 workflow 链接、Release 测试证据、变更文件和真机仍需人工复核的项目。

完成后不要直接覆盖现有 `v0.2.0` / 插件 `v1.0.0` 来“修复”；应提交代码供审查，并准备新的版本化热修复发布。