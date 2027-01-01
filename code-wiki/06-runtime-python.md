# 06 · Python 运行时体系

DockBox 的 Python 能力被拆成三层：

```text
runtime-python-api（轻量契约：接口 + AIDL + JSON codec + 安装探测）
        ↑                                  ↑
   app（RemotePythonRuntime，Binder 客户端）   plugin-video-zero（只依赖接口）
        ↑
runtime-python（独立 APK，唯一应用 Chaquopy 的模块：CPython 3.11 + 桥接脚本 + pyramid Python 层 + assets）
```

设计目标：
- 主 App 不再打包 Chaquopy/`libpython`/pyc，不受 arm64-only ABI 限制，体积更小；
- Python 运行时独立侧载更新，主 App 与影视插件无需感知进程边界；
- 两个 APK 必须同一次构建、同一签名，通过**签名级权限** `com.sasa.box.permission.PYTHON_RUNTIME` 保护服务。

---

## 6.1 契约模块 `runtime-python-api`

目录：`runtime-python-api/src/main/{aidl,java}/com/sasa/box/runtime/python/`；依赖仅 Gson。

### 6.1.1 `PythonRuntimeService`（`PythonRuntimeService.kt`）

```kotlin
interface PythonRuntimeService {
    val id: String
    val name: String
    val version: String
    val description: String

    data class StartResult(
        val ok: Boolean,
        val pythonVersion: String? = null,
        val port: Int = DEFAULT_PORT,       // DEFAULT_PORT = 9978
        val assetsDir: String? = null,
        val cacheDir: String? = null,
        val error: String? = null,
    )
    data class Result<T>(val ok: Boolean, val data: T? = null, val error: String? = null)

    fun start(port: Int = DEFAULT_PORT): StartResult   // 幂等
    val isReady: Boolean
    fun loadSpider(key: String, cls: String? = null, ext: String? = null): Result<String> // 返回显示名
    fun invoke(key: String?, method: String, vararg args: Any?): Result<String> // 返回 spider 方法 JSON 字符串
    fun proxyInvoke(params: Map<String, String>?): Array<Any?>?  // [statusCode, contentType, data, headers, isBase64]
    fun t4Api(): String?            // http://127.0.0.1:{port}/proxy?do=py
    fun selfCheck(): String         // JSON 字符串
    fun logs(): List<String>
    fun clear(): Result<Unit>
    fun setConfig(jsonStr: String?): Result<Unit>
    fun setRecentPyKey(key: String?): Result<Unit>

    companion object {
        const val RUNTIME_ID = "python"
        const val DEFAULT_PORT = 9978
    }
}
```

主 App 的 `RemotePythonRuntime` 和运行时 APK 内的 `ChaquopyPythonRuntime` 都实现该接口，区别在于前者经 Binder 转发，后者直接调用 Chaquopy。

### 6.1.2 AIDL `IPythonRuntime.aidl`

```aidl
interface IPythonRuntime {
    String start(int port);
    boolean isReady();
    String loadSpider(String key, String cls, String ext);
    String invoke(String key, String method, String argsJson);
    String proxyInvoke(String paramsJson);
    String t4Api();
    String selfCheck();
    List<String> logs();
    String clear();
    String setConfig(String json);
    String setRecentPyKey(String key);
}
```

- 所有结构化返回值统一编码为 **JSON 字符串**，不传 Parcelable，避免两端类版本耦合。
- 空 key/cls/ext 用空字符串表示，服务端 `ifBlank { null }` 还原。

### 6.1.3 `PythonRuntimeCodec`

`encodeStart/decodeStart`、`encodeStringResult/decodeStringResult`（兼容字段 `ok/data/error`）、`encodeUnitResult/decodeUnitResult`、`encodeArgs/decodeArgs`（`vararg Any?` ↔ JSON 数组）、`encodeParams/decodeParams`（`Map<String,String>` ↔ JSON 对象）、`encodeProxyResult/decodeProxyResult`（`Array<Any?>` ↔ JSON 列表，`"null"`/空返回 null）。解码失败返回统一失败 `Result`。

### 6.1.4 `PythonRuntimeProbe`

- 常量：`PACKAGE = "com.sasa.box.runtime.python"`、`SERVICE_CLASS = "com.sasa.box.runtime.python.PythonRuntimeHostService"`、`MIN_VERSION_CODE = 1L`。
- `inspect(context): Status` 检查顺序：
  1. `getPackageInfo(PACKAGE)` 是否安装；
  2. `versionCode`（兼容 API 28+ `longVersionCode`）；
  3. `PackageManager.checkSignatures(PACKAGE, context.packageName) == SIGNATURE_MATCH`；
  4. `getServiceInfo(ComponentName(PACKAGE, SERVICE_CLASS))` 服务组件是否存在；
  5. `compatible = servicePresent && signatureMatches && versionCode >= MIN_VERSION_CODE`，并给出中文 `message`。
- 返回 `Status(installed, compatible, versionName, versionCode, signatureMatches, servicePresent, message)`。

---

## 6.2 主 App 侧：`RemotePythonRuntime`

文件：`app/src/main/java/com/sasa/box/runtime/python/RemotePythonRuntime.kt`

- 实现 `PythonRuntimeService` + 内核 `RuntimeService`；`id="python"`、`name="Python 运行时"`、`version="外部运行时 APK / Chaquopy CPython 3.11"`、`builtin=false`。
- 连接逻辑 `getService()`（`@Synchronized`）：
  1. 已有 `service` 直接返回；
  2. 若当前线程是主线程，直接返回 `null`（`bindService` 回调走主线程，同步等待会死锁 → 避免 ANR）；
  3. `PythonRuntimeProbe.inspect(appContext)` 不兼容则返回 `null`；
  4. `bindService` 显式组件 `ComponentName(PACKAGE, SERVICE_CLASS)`，`BIND_AUTO_CREATE`；`CountDownLatch` 等待最多 5 秒；超时则 `unbindService` 并返回 null。
- 每个接口方法都先取 `remote`，失败返回带 `unavailableMessage()` 的 `Result`；`unavailableMessage()` 按探测结果细分：未安装 / 签名不一致 / 缺服务组件 / 版本过旧 / 无法连接。
- 调用均在 `runCatching` 内，经 `PythonRuntimeCodec` 编解码。
- `close()` 清空 `service` 并解绑。
- 注册方式：`PluginBootstrap.init` 中 `realKernel.registerRuntime(RemotePythonRuntime(appContext))`；插件通过 `PluginContext.runtime("python")` 取得同一个对象。

---

## 6.3 独立运行时 APK `runtime-python`

### 6.3.1 构建配置（`runtime-python/build.gradle.kts`）

- 插件：`android.application`、`kotlin.android`、`chaquopy`（版本目录 `chaquopy = "17.1.0"`）。
- `namespace/applicationId = com.sasa.box.runtime.python`，`minSdk=24`、`compileSdk/targetSdk=37`、`versionCode=1`、`versionName="1.0.0"`。
- `ndk.abiFilters = ["arm64-v8a"]`（仅运行时 APK 限制 ABI；主 App 无此限制）。
- Chaquopy：
  - `version = "3.11"`（需匹配原版 pyc magic `a70d0d0a`，即 Python 3.11）；
  - `pip.install`：`requests>=2.31,<2.33`、`urllib3>=2.0,<2.4`、`beautifulsoup4`、`lxml`、`pycryptodome`、`pyquery`、`cssselect<1.4.0`、`jsonpath-ng`、`cachetools<6.0.0`；
  - `sourceSets.main` 追加 `src/main/python` 与 `../pyramid/src/python`。
- 产物名：`dockbox_python_runtime_${buildType}.apk`。
- 签名：与主 App 相同，读取环境变量 `DOCKBOX_KEYSTORE_FILE` 等；未配置时 debug 用 debug 签名。
- 附加任务：`testPythonBridge`（`Exec`，默认 `python3.11 runtime-python/src/test/python/test_bridge_runtime.py`，可用 `PYTHON311` 环境变量覆盖解释器）。

### 6.3.2 Manifest 与 `PythonRuntimeHostService`

- Manifest：无 launcher Activity；`<service android:name=".PythonRuntimeHostService" android:exported="true" android:permission="com.sasa.box.permission.PYTHON_RUNTIME" />`。
- `PythonRuntimeHostService : Service`：
  - `onCreate()`：创建 `ChaquopyPythonRuntime(applicationContext)`；
  - `onBind()`：返回 `IPythonRuntime.Stub`，各方法直接委托 `runtime` 并用 `PythonRuntimeCodec` 编解码；`logs()` 返回 `List<String>`。

### 6.3.3 `ChaquopyPythonRuntime`

所有公开方法均 `@Synchronized`；异常不向外抛，统一包装为 `Result` 或错误 JSON：

| 方法 | 实现 |
|---|---|
| `start(port)` | 已启动过直接返回缓存 `setupResult`；`Python.isStarted()` 为 false 时 `Python.start(AndroidPlatform(appContext))`；`Python.getInstance().getModule("zero_bridge")`；`extractPycAssets()` 把 `assets/python-assets` 递归复制到 `filesDir/hipy-pyc`（通过 marker `.extracted` 内容 `python-assets-v2` 判断是否已解压，版本变化会重解压）；调用 Python 侧 `setup(pycDir, filesDir, port)`；`parseSetupResult` 解析 JSON 为 `StartResult` |
| `isReady` | `setupResult?.ok == true` |
| `loadSpider(key, cls, ext)` | 调 Python `get_spider(key, cls?:"", ext?:"")`，解析 `{ok, name?, error?}`，成功返回 `Result(true, data=name)` |
| `invoke(key, method, vararg args)` | `gson.toJson(args.toList())` → 调 Python `invoke(method, argsJson)` 或带 key 的 `invoke(method, argsJson, key)`；解析 `{ok, data?, error?, traceback?}`，失败记录日志并返回错误 |
| `proxyInvoke(params)` | `proxy_invoke(paramsJson)` → 解析 `{ok, statusCode, contentType, data, headers(JSON字符串), isBase64}` → `arrayOf(statusCode, contentType, data, parseMap(headers), isBase64)` |
| `t4Api()` | 调 `t4_api()` 返回字符串；异常返回 null |
| `selfCheck()` | 调 `selfcheck()`；bridge 未启动返回 `{"ready":false,"error":"Python 未启动"}` |
| `logs()` | 调 `get_logs()` 转列表 |
| `clear()` / `setConfig(json?)` / `setRecentPyKey(key?)` | 通过 `callRaw` 调同名 Python 函数（`clear` / `set_config` / `set_recent_py_key`） |

### 6.3.4 `zero_bridge.py`（Python 侧胶水层）

文件：`runtime-python/src/main/python/zero_bridge.py`。原则：不修改 hipy 的 pyc，所有胶水写在明文脚本，Kotlin 只认这里的函数名。

| 函数 | 职责 |
|---|---|
| `setup(assets_dir, files_dir, port)` | 把 `assets_dir`（解压后的 pyc 目录）插入 `sys.path`；创建 `files_dir/hipy-cache`；`base.localProxy.set_port(port)`；导入验证 `proxy_handler`、`spider_test`、`base.spider`、`base.htmlParser`；置 `_ready=True`；返回 `{ok, python, port, assets_dir, cache_dir}` 或失败 `{ok:false,error}`（含 traceback） |
| `is_ready()` / `last_error()` | 状态查询 |
| `log(msg)` / `get_logs()` / `clear_logs()` | 日志环形缓冲（最多 500 条，超限删前 250 条），同时 `print("[video-zero] ...")` |
| `_to_json(value)` | `None`→None、`str` 原样、其余 `json.dumps(ensure_ascii=False)` 失败则 `str()` |
| `_call(spider, method, args)` | `getattr(spider, method, None)`，调用成功返回 `{ok:true, data:...}`，异常返回 `{ok:false, error, traceback}` |
| `clear()` | `proxy_handler._spider_cache.clear()` |
| `set_config(config_json)` | `proxy_handler.set_config(config_json, os.path.dirname(__file__))` |
| `set_recent_py_key(key)` | 记录最近使用的源 key |
| `get_spider(key, cls=None, ext=None)` | `proxy_handler.load_spider(key, ext)`，返回 `{ok, name=spider.getName()}` |
| `invoke(method, args_json, key=None)` | `use_key = key or _recent_key`；`proxy_handler.load_spider(use_key, None)`；`args = json.loads(args_json)`；`_call(spider, method, args)` |
| `proxy_invoke(params_json)` | `proxy_handler.handle_proxy(params_dict)`，契约返回 5 元组 `[statusCode, contentType, data, headers, isBase64]`，转成 JSON 字段（同时给 `isBase64` 与 `isBase64Encoded`） |
| `t4_api()` | `"http://127.0.0.1:%d/proxy?do=py" % localProxy.get_port()` |
| `selfcheck()` | 返回 JSON：`ready`、`error`、`python` 版本、`modules`（逐个尝试 import `proxy_handler`、`spider_test`、`base.spider`、`base.htmlParser`、`base.localProxy` 并记录 ok/错误）、`port` |

附带 `runtime-python/src/main/python/jsonpath.py`：把 `jsonpath-ng` 包装成老 `jsonpath` 包 API（`jsonpath(data, expr)`，data 在前、expr 在后），因为 Chaquopy 的 wheel 仓库没有 PyPI 老 `jsonpath` 包，而 `base/htmlParser.pyc` 依赖它。

### 6.3.5 `pyramid/` Python 明文层

`pyramid/src/python/` 由 `runtime-python` 通过 Chaquopy `sourceSets` 引入（`pyramid` 自身是 Android library 模块，仅用于承载资源）。内容：

| 文件 | 说明 |
|---|---|
| `base/spider.py` | hipy/CatVod 爬虫基类 `Spider` 的行为等价重建（来自归零box `base/spider.pyc` 逆向还原）；含可选依赖探测（requests/lxml/urllib3/Crypto）、通用请求/缓存/解密等能力；`base.py` 内还硬编码了默认代理回调 `http://127.0.0.1:9978/proxy?do=py` |
| `base/htmlParser.py` | `jsoup` / `pdfh` / `pdfa` 风格 HTML 解析引擎（基于 pyquery、jsonpath、ujson），支持海阔解析表达式转原生 jQuery 选择器 |
| `base/localProxy.py` | 本地代理端口注入：`set_port(port)` / `get_port()`（默认 9978）、`Proxy.getUrl/getPort` |
| `runner.py` | `Runner(spider)`：包装 `getDependence/getName/init/homeContent/homeVideoContent/categoryContent/detailContent/searchContent/playerContent/liveContent/localProxy/isVideoFormat/manualVideoCheck` |
| `trigger.py` | `Trigger`：同名静态方法包装，便于按字符串/反射分发调用 |
| `app.py` | 辅助：下载/更新源脚本（`downloadPlugin`/`downloadFile`/`redirectResponse` 限次重定向）、动态加载模块、依赖 `crypto_protocol_dh` |
| `crypto_protocol_dh.py` | 为 pycryptodome 打补丁：补上缺失的 `Crypto.Protocol.DH` 与 ECC SEC1 导入/导出兼容，使依赖 DH 的 hipy 源可运行 |

> 说明：本地代理的**端口与 URL 约定**（`base.localProxy`、`t4_api`）已存在，但当前仓库源码中没有本地 HTTP 代理服务器的实现（未发现 ServerSocket/HTTP 服务代码）；`proxyInvoke` 只是把请求委托给 Python 侧 `proxy_handler.handle_proxy` 的既有能力。若源需要 `needProxy`，目前 UI 播放器尚未接入本地代理。

### 6.3.6 当前仓库快照的注意点

`runtime-python/src/main/assets/python-assets/` 在当前提交中**只跟踪了 `requirements.txt`**。而 `zero_bridge.setup()` 与 `selfcheck()`、`test_bridge_runtime.py` 都要求该目录（或 `sys.path`）能导入 `proxy_handler`、`spider_test` 及原版 hipy pyc。因此：

- 在完整构建环境里，需要把对应 pyc/模块（如 `proxy_handler.pyc`、`spider_test.pyc` 及 hipy 资源）放入 `runtime-python/src/main/assets/python-assets/`，否则 `setup()` 会失败并在 `StartResult.error` 中返回原因；
- `test_bridge_runtime.py` 同样依赖这些资源，且依赖本机 Python 3.11 与 `requests/beautifulsoup4/lxml/pycryptodome/pyquery/cssselect/jsonpath-ng/cachetools`。

---

## 6.4 调用链示例：导入并调用 hipy 影视源

```mermaid
sequenceDiagram
    participant UI as HostSourcesTab
    participant Repo as SourceRepository
    participant F as ZeroSourceFactory
    participant R as RemotePythonRuntime
    participant S as PythonRuntimeHostService
    participant C as ChaquopyPythonRuntime
    participant B as zero_bridge.py
    participant P as proxy_handler / Spider

    UI->>Repo: importRaw("host.video", "hipy", raw)
    Repo->>F: createAll(raw)
    F->>R: start(9978)
    R->>S: Binder start(9978)
    S->>C: start(9978)
    C->>C: Python.start + 解压 assets + getModule("zero_bridge")
    C->>B: setup(pycDir, filesDir, port)
    B->>B: sys.path / hipy-cache / localProxy.set_port / 导入验证
    B-->>C: {"ok":true,...}
    C-->>F: StartResult(ok=true, port=9978)
    F->>R: loadSpider(key)
    R->>S: Binder loadSpider(key,"","")
    S->>C: loadSpider(...)
    C->>B: get_spider(key)
    B->>P: proxy_handler.load_spider(key, ext)
    P-->>B: spider 实例
    B-->>C: {"ok":true,"name":...}
    F-->>Repo: List<ZeroSource>
    Repo->>Repo: kernel.registerSource(source, "host.video")

    UI->>Repo: source.home()
    Repo->>R: invoke(key, "homeContent", false)
    R->>S: Binder invoke(key, method, argsJson)
    S->>C: invoke(...)
    C->>B: invoke(method, argsJson, key)
    B->>P: _call(spider, "homeContent", [False])
    P-->>B: CatVod JSON 字符串
    B-->>C: {"ok":true,"data":"..."}
    C-->>R: Result(true, data)
    R-->>UI: 解析为 List<MediaItem>
```

---

## 6.5 测试与验证

| 测试 | 类型 | 内容 |
|---|---|---|
| `runtime-python/src/test/python/test_bridge_runtime.py` | 纯 Python 脚本 | 用空桩替代 `com.chaquo.python`，把原版 hipy 资源与 `zero_bridge.py` 加入 `sys.path`；验证 `setup()`、`selfcheck()` 模块全 ok、`t4_api()`、加载两个源（`get_spider`）并按 key 隔离调用 `homeContent/categoryContent/searchContent/detailContent/playerContent` |
| `:runtime-python:testPythonBridge` | Gradle Exec 任务 | 调用上面的 Python 脚本 |
| `sasa-kernel` / `plugin-comic` / `plugin-novel` 的 JVM 单测 | JUnit | 见 [05-plugins.md](05-plugins.md) 与 [03-kernel.md](03-kernel.md) |

`test_bridge_runtime.py` 顶部注释明确其依赖：本机 CPython 3.11 + `requests beautifulsoup4 lxml pycryptodome pyquery cssselect jsonpath-ng cachetools`。
