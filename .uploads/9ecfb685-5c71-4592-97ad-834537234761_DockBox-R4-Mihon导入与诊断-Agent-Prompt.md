# DockBox R4 任务书：Mihon 源导入修复 + 错误日志可靠性

- 适用版本：`DockBox@691a450` / `DockBox-plugins@50ea79d`（v0.2.1 Release 已发布）
- 来源：用户在 arm64 真机（API 35）实测 v0.2.1 后反馈，并已导出**完整诊断日志**（2027-01-02 12:54，14 条）
- 现象：Venera 源可导入且正常观看；Mihon 源无法导入
- **本次根因已由完整日志 + 反编译线上插件包确凿定位，见第三节。不再是"待查"。**
- 本文档可直接交给执行 agent；「附：用户需要做的事」在文末

---

## 一、审核结论（上轮任务全部落实）

| 上轮任务 | 状态 |
|---|---|
| 正式发布受设备回归门禁 | ✅ 已拆出独立 job，`needs: [build, release-instrumented]` |
| Release 回归扩展到 Dock 视图 / 内容页 / 阅读器 | ✅ `MarketPluginRegressionTest` +212 行 |
| 崩溃日志独立上限 | ✅ 新增 `CrashLogStore`（100 条环形）+ `DiagnosticLogPipeline` |
| sourceDigest 纳入构建配置 | ✅ |
| 市场内核链接指向正式版 | ✅ 已指向 v0.2.1 |

---

## 二、完整日志的定性（4 类）

1. **source/import `ClassCastException: g0 cannot be cast to eu.kanade.tachiyomi.source.Source`**（04:53:36 / 04:54:03 / 04:54:05，连续 3 次）——**这就是 Mihon 无法导入的直接根因**，详见第三节。P0。
2. **market/load 与 download/task "i31: The coroutine was canceled because it left the composition"** —— 不是真实错误。Compose 离开 composition / 下载页切走导致的 `JobCancellationException` 被 `runCatching` 当成失败记了 ERROR；`kotlinx.coroutines` internal 类名被 R8 混淆成 `i31`。**确定是 bug，要修（任务 3）。** 注意本次日志里 `download/task`（"下载任务失败：熱海同學不容易"）也中了同一问题，不只市场页。
3. **download/cache "第 10/42 页图片下载失败"** —— `OfflineDownloadStore.fetchPageBytes` 5 次重试全部 `catch (_: Throwable)` 吞掉异常，最后 `error(...)` 无 cause。**确定丢信息的 bug，要修（任务 2）。**
4. **source/home / plugin/lifecycle VeneraJsException: connection closed / timeout** —— 用户确认 Venera 可正常观看，属单次请求失败（copy_manga 站点偶发/限流），WARN 级。**观察项，不阻塞**，错误分类可区分"请求级失败"（任务 4）。

---

## 三、Mihon 导入根因（已确凿定位）

### 3.1 直接证据（用户完整诊断日志）

```
ERROR source/import  插件: host.comic
java.lang.ClassCastException: g0 cannot be cast to eu.kanade.tachiyomi.source.Source
    at com.sasa.box.plugin.comic.MihonSourceLoader.loadFromApk(ComicHostPlugin.kt:360)
    at com.sasa.box.plugin.comic.MihonSourceFactory$createAll$2.invokeSuspend(ComicHostPlugin.kt:338)
```

### 3.2 `g0` 是什么（已反编译真实扩展验证）

下载并反编译了真实 Keiyoushi 扩展 `tachiyomi-all.mangadex-v1.6.9.apk`：

- Keiyoushi 对扩展本体做 R8 混淆，只保留入口/工厂类（`keiyoushi.source.Generated`、`eu.kanade.tachiyomi.extension.**`），**内部类被重命名为 `a`、`b0`、`g0` 等短名**。该 APK 共 460 个类描述符，其中 183 个是这类短名混淆类。
- `g0` 具体是 `ChapterAttributesDto` 的 kotlinx.serialization 生成序列化器（`implements GeneratedSerializer`），**根本不是 `Source`**。
- 结论：`g0` 来自**被导入扩展 APK 自身的混淆内部类**，不是宿主或插件的类。

### 3.3 崩溃点（已反编译线上插件包核对）

线上市场 `plugin-comic-1.6.0.sasap` 的 sha256 与 `market.json` 完全一致（`6a5299…1114`），反编译其 `MihonSourceLoader.loadFromApk` 确认：

- 工厂实例化（`ComicHostPlugin.kt:185`）与旧式路径实例化（`:199`）都有 `isAssignableFrom` 过滤 + `runCatching` 包裹，**是安全的**；
- **唯一无防护的强转在 `ComicHostPlugin.kt:190`**：
  ```kotlin
  sources.forEach { source -> runCatching { addSource(source) } }
  ```
  `sources` 是 `factory.createSources()` 返回的 `List<Source>`。Kotlin 把它编译成 `for (Source source : (List) …)`，**元素 `checkcast Source` 发生在循环头、在 `runCatching` 之外**。一旦工厂返回的列表里混入任何非 `Source` 对象（如扩展混淆内部类 `g0`），CCE 直接穿透 `loadFromApk` → `createAll`，**整次导入被中断**，一个源都装不上。
- 堆栈行号 `360` 大于源文件 339 行，是 Kotlin 内联函数（`runCatching`/`forEach`）的 SMAP 合成行号，正对应这一处内联迭代强转，与上述定位吻合。

### 3.4 为什么工厂会返回非 Source 对象（机制 + 待确认项）

- 某些扩展（尤其第三方/中文仓库）的构建配置会把自身 Source API 副本打进 dex 或被 R8 重命名，导致工厂返回的对象实现的 `Source` 与插件兼容层的 `eu.kanade.tachiyomi.source.Source` **不是同一个 Class 对象**（接口身份不一致），或返回了混淆内部类。
- **用户具体导入的是哪个扩展，日志没有记录**（错误消息只有"源工厂 mihon 解析失败"，无 APK 名/路径）——这本身就是要修的可诊断性缺陷。修复后必须能一眼看出是哪个扩展、哪个类、实现了哪些接口。
- 无论具体是哪个扩展，**加载器对"工厂返回非 Source 元素"零容错、且会中断整次导入**是确定无疑的缺陷，必须修。

---

## 四、任务清单（交给 agent）

### 任务 0（P0）：修复 Mihon 加载器无防护强转 + 失败详情透传

`plugin-comic` `MihonSourceLoader.loadFromApk`（`ComicHostPlugin.kt:137–206`）：

1. **消除 :190 的无防护强转（根因修复）**。把工厂结果按 `List<*>` 迭代，逐元素安全转换，绝不因单个坏元素中断整次导入：
   ```kotlin
   val raw: List<*> = runCatching { factory.createSources() }.getOrDefault(emptyList<Any>())
   for (item in raw) {
       if (item !is Source) {
           // 记录：APK 名、工厂类名、item.javaClass.name、其 interfaces、classloader
           // 若其接口里存在名为 eu.kanade.tachiyomi.source.Source 但来自不同 classloader，
           //   → 明确报"扩展内置/混淆了自己的 Source API，与兼容层不兼容"
           continue
       }
       runCatching { addSource(item) }
   }
   ```
   保留部分成功：能装的源照常装，坏元素跳过并记录。
2. **每条导入失败必须能定位到扩展**：`context.log` / 诊断消息带上 `apkFile.name`（及路径）、阶段、类名。新增类型化诊断 `data class MihonLoadIssue(stage, className, throwable)`，收集：
   - classloader 创建失败（补 cause）；
   - SourceFactory 实例化 / `createSources()` 失败：**完整 cause 链 + 堆栈**，升级为 ERROR 级诊断；
   - 工厂返回非 Source 元素：记录类名 + 接口 + classloader（见上）；
   - 旧式路径实例化失败：记录 cause，至少前 5 个。
3. `loadFromApk` 返回 `Pair<List<ContentSource>, List<MihonLoadIssue>>`（或让 `MihonSourceFactory.createAll` 透传 issues 给宿主）：
   - `SourceRepository.importRaw` 结果为空时，错误消息**必须含最近一条具体失败原因**（如 `实例化 keiyoushi.source.Generated 失败：NoSuchFieldException: headers$delegate`），不再只是"没有解析到有效的内容源"；
   - 同步 `Diagnostics.error("source","import", …, throwable)`。
4. 保持父类加载器仍为 `MihonSourceFactory::class.java.classLoader`（插件自身），不要改成宿主 classloader。

验收：构造一个"工厂故意返回非 Source 对象"的测试扩展 APK，导入后 ① 不崩溃、② 其余合法源仍被装载、③ UI/诊断能看到坏元素类名与所属 APK。

### 任务 1（P0）：Release 回归加入真实 + 畸形 Mihon 扩展用例

仿照现有市场插件回归的 pin 方式：

1. **真实扩展**：固定下载 `https://github.com/keiyoushi/extensions/releases/download/19bb42f-0/tachiyomi-all.mangadex-v1.6.9.apk`，sha256 固定校验（agent 下载后计算并 pin；URL 失效则用 keiyoushi `index.json` 最新 mangadex 条目更新 pin）。在 Release 混淆包上走完整导入 → 断言源数量 > 0、`assertHostReady`；导入后强杀重启断言源恢复。
2. **畸形扩展**：构造一个工厂返回非 Source 对象的测试 APK，断言导入不中断、合法源仍装载、诊断含坏元素信息。
3. CI 网络受限的降级策略明确标注，扩展下载与 sha256 pin 放缓存，不因网络波动挂掉。

### 任务 2（P1）：离线缓存失败原因链

`app/OfflineDownloadStore.kt`：

1. `fetchPageBytes` 收集每次尝试的底层异常（保留最后一个）与页码、URL host；
2. 上层 `error("第 X/Y 页图片下载失败")` 改为 `IllegalStateException(msg, cause)`；
3. 页级失败写 `Diagnostics.error("download","page", …)`，含页码、host、底层异常摘要。

验收：真机断网缓存一章，日志出现页码 + host + 底层异常（如 `UnknownHostException`），而非无 cause 裸消息。

### 任务 3（P1）：取消噪音（市场 + 下载，统一治理）

1. `MarketPanel.kt:113` 及**下载任务路径**（本次日志 `download/task` 同样中招）：`runCatching` catch 中先判 `error is CancellationException` → **静默 rethrow**，不记 ERROR、不设错误态；
2. `app/proguard-rules.pro` 增加 `-keepnames class kotlinx.coroutines.** { *; }`（仅为诊断可读性）；
3. 全局排查其他 `runCatching` 包 suspend 调用处（AggregatePanel、SourceRepository、下载器等）是否同样吞取消，统一处理。

验收：快速切页/退出市场页/取消下载不再产生 ERROR；取消异常类名可读（非 `i31`）。

### 任务 4（P2）：Venera 请求级失败分类

`VeneraJsEngine` / 源调用层区分"请求级失败"（可重试，WARN + 提示重试）与"引擎级失败"（ERROR）。不阻塞发布，补一条单测。

### 任务 5（P0）：发布纪律回归（本次新发现，必须修）

1. **市场资产被原地覆盖**：`v1.0.0` Release 的 `plugin-comic-1.6.0.sasap` 资产 `updated_at=2027-01-02T01:40:38Z`，版本号仍是 1.6.0。**已安装 1.6.0 的用户在市场里看不到任何更新，永远拿不到修复。** 发布脚本必须**拒绝重新发布已存在的版本**（不可变校验：同版本资产已存在则失败），任何代码改动必须升版本。
2. **本次修复必须把 `plugin-comic` 升到 1.6.1** 并发版本化不可变 Release，市场更新检查要能向已装 1.6.0 的用户推送 1.6.1。
3. **发布的是 debug 包**：`packageSasap` 依赖 `assembleDebug`（线上包 Metadata 为 `plugin-comic_debug`）。改为打 **release 变体**（当前 release 也 `isMinifyEnabled=false`，ABI 风险低，但发布产物应为 release、非 debuggable）。

### 任务 6（P2）：顺手项

- `dexClassNames` 对每个候选类 `loadClass` 成功率极低（MangaDex 460 描述符仅少量真实类），诊断记录"枚举 N / 载入成功 M"，便于判断扩展格式变化；
- `AndroidPluginContext.log` 桥接已确认正常，无需改。

---

## 五、发布纪律

- 修完任务 0–3、5 后，宿主版本升 `v0.2.2`（versionCode 20200），先 Pre-release、真机通过后转正式（沿用现有门禁）；
- `plugin-comic` 升 **1.6.1**，走版本化不可变 Release；`plugin-novel` 若无改动可不升；
- 用户侧必须通过市场**更新到 host.comic 1.6.1** 才能拿到 Mihon 修复（只升宿主不够）。

---

## 附：用户需要做的事

1. **已完成**：完整诊断日志已提供，根因已定位，无需再导出。
2. **请补充一条信息**：你导入失败的 Mihon 源**具体是哪个扩展**（扩展名/站点、来自 Keiyoushi 内置仓库列表还是手动装 APK、哪个仓库）。如方便，把那个扩展 APK 文件发给 agent，可直接复现并确认是"工厂返回混淆内部类"还是"Source 接口身份不一致"。
3. agent 完成后：装 **v0.2.2 Pre-release**，并在市场里把 **host.comic 更新到 1.6.1**，再试导入该 Mihon 源；若仍失败，导出的日志会带上扩展名 + 坏元素类名 + 完整异常链，可直接二次修复。
4. 顺带在市场重装/更新 **host.novel**，确认小说源导入也正常（当前日志显示小说插件未安装）。