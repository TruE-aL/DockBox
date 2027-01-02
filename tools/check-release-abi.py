#!/usr/bin/env python3
"""Release APK 外部 DEX ABI 防回归检查。

对实际构建出的 Release APK（classes*.dex）检查：
- 内核公开契约类/构造器/方法描述符（含 Kotlin 默认参数合成构造器与 suspend 契约）
- HostContentViewProvider / HostDockProvider / StandardExtensions / HostCustomScreen
- 宿主通过父 classloader 提供给外部插件/Mihon 扩展的第三方公开 API 关键类与成员

R8 即使保留成员名，也可能重命名签名中引用的类型（如 DefaultConstructorMarker → me0），
本脚本会把这种破坏在 CI 阶段直接拦截。
"""

import argparse
import struct
import sys
import zipfile
from pathlib import Path

DEX_MAGIC = b"dex\n"


class DexData:
    def __init__(self, data: bytes, name: str):
        self.data = data
        self.name = name
        self.classes = {}  # descriptor -> {"methods": set[(name, desc)], "fields": set[(name, desc)]}
        self._parse()

    def _u32(self, off: int) -> int:
        return struct.unpack_from("<I", self.data, off)[0]

    def _uleb(self, off: int):
        result = 0
        shift = 0
        d = self.data
        while True:
            b = d[off]
            off += 1
            result |= (b & 0x7F) << shift
            if b < 0x80:
                return result, off
            shift += 7

    def _string(self, idx: int) -> str:
        off = self._u32(self._string_ids_off + 4 * idx)
        _, pos = self._uleb(off)
        end = self.data.index(0, pos)
        return self.data[pos:end].decode("utf-8", "replace")

    def _type(self, idx: int) -> str:
        return self._string(self._u32(self._type_ids_off + 4 * idx))

    def _proto(self, idx: int) -> str:
        off = self._proto_ids_off + 12 * idx
        ret = self._type(self._u32(off + 4))
        params_off = self._u32(off + 8)
        params = []
        if params_off:
            n = self._u32(params_off)
            for i in range(n):
                t_idx = struct.unpack_from("<H", self.data, params_off + 4 + 2 * i)[0]
                params.append(self._type(t_idx))
        return "(" + "".join(params) + ")" + ret

    def _method(self, idx: int):
        off = self._method_ids_off + 8 * idx
        cls = self._type(struct.unpack_from("<H", self.data, off)[0])
        proto = self._proto(struct.unpack_from("<H", self.data, off + 2)[0])
        name = self._string(self._u32(off + 4))
        return cls, name, proto

    def _field(self, idx: int):
        off = self._field_ids_off + 8 * idx
        cls = self._type(struct.unpack_from("<H", self.data, off)[0])
        typ = self._type(struct.unpack_from("<H", self.data, off + 2)[0])
        name = self._string(self._u32(off + 4))
        return cls, name, typ

    def _parse(self):
        d = self.data
        self._string_ids_off = self._u32(60)
        self._type_ids_off = self._u32(68)
        self._proto_ids_off = self._u32(76)
        self._field_ids_off = self._u32(84)
        self._method_ids_off = self._u32(92)
        class_defs_size = self._u32(96)
        class_defs_off = self._u32(100)
        for ci in range(class_defs_size):
            off = class_defs_off + 32 * ci
            descriptor = self._type(self._u32(off))
            class_data_off = self._u32(off + 24)
            methods = set()
            fields = set()
            if class_data_off:
                p = class_data_off
                sf, p = self._uleb(p)
                inf, p = self._uleb(p)
                dm, p = self._uleb(p)
                vm, p = self._uleb(p)
                for count in (sf, inf):
                    fidx = 0
                    for _ in range(count):
                        diff, p = self._uleb(p)
                        _, p = self._uleb(p)  # access flags
                        fidx += diff
                        _, fname, ftype = self._field(fidx)
                        fields.add((fname, ftype))
                for count in (dm, vm):
                    midx = 0
                    for _ in range(count):
                        diff, p = self._uleb(p)
                        _, p = self._uleb(p)  # access flags
                        _, p = self._uleb(p)  # code_off
                        midx += diff
                        _, mname, mproto = self._method(midx)
                        methods.add((mname, mproto))
            self.classes[descriptor] = {"methods": methods, "fields": fields}


class ReleaseAbi:
    def __init__(self, apk: Path):
        self.apk = apk
        self.dexes = []
        with zipfile.ZipFile(apk) as zf:
            for name in zf.namelist():
                if name.startswith("classes") and name.endswith(".dex"):
                    self.dexes.append(DexData(zf.read(name), name))
        if not self.dexes:
            raise SystemExit(f"APK 内没有 classes*.dex：{apk}")

    def has_class(self, desc: str) -> bool:
        return any(desc in d.classes for d in self.dexes)

    def has_method(self, cls: str, name: str, desc: str) -> bool:
        return any((name, desc) in d.classes.get(cls, {}).get("methods", set()) for d in self.dexes)

    def methods_of(self, cls: str):
        result = set()
        for d in self.dexes:
            result |= d.classes.get(cls, {}).get("methods", set())
        return result

    def has_field(self, cls: str, name: str, typ: str) -> bool:
        return any((name, typ) in d.classes.get(cls, {}).get("fields", set()) for d in self.dexes)


KERNEL = "Lcom/sasa/box/kernel/"
K = KERNEL

REQUIRED_CLASSES = [
    # Kotlin 运行库类型（外部插件字节码直接引用）
    ("Lkotlin/jvm/internal/DefaultConstructorMarker;", "Kotlin 默认参数合成构造器标记"),
    ("Lkotlin/coroutines/Continuation;", "suspend 函数 Continuation"),
    ("Lkotlin/jvm/functions/Function2;", "lambda 函数接口"),
    # 内核核心类
    (K + "plugin/PluginManifest;", "插件清单"),
    (K + "plugin/PluginManifest$Companion;", "插件清单 Companion"),
    (K + "plugin/SasaPlugin;", "插件接口"),
    (K + "plugin/HostPlugin;", "HOST 插件接口"),
    (K + "plugin/HostContentViewProvider;", "自定义内容界面契约"),
    (K + "plugin/HostDockProvider;", "自定义 Dock 契约"),
    (K + "plugin/HostCustomScreen;", "自定义页面模型"),
    (K + "plugin/PluginContext;", "插件上下文"),
    (K + "plugin/PluginHttp;", "插件 HTTP 契约"),
    (K + "plugin/PluginKind;", "插件角色枚举"),
    (K + "plugin/ExtensionPointDecl;", "扩展点声明"),
    (K + "extension/StandardExtensions;", "标准扩展点"),
    (K + "extension/StandardExtensions$Translator;", "翻译契约"),
    (K + "extension/StandardExtensions$ImageEnhancer;", "图片增强契约"),
    (K + "extension/StandardExtensions$ContentFilter;", "内容过滤契约"),
    (K + "extension/StandardExtensions$SearchRanker;", "搜索排序契约"),
    (K + "extension/StandardExtensions$Downloader;", "下载器契约"),
    (K + "extension/StandardExtensions$PayloadPostProcessor;", "载荷后处理契约"),
    (K + "extension/StandardExtensions$SourceAdapter;", "源适配器契约"),
    (K + "source/ContentSource;", "内容源接口"),
    (K + "source/SourceFactory;", "源工厂接口"),
    (K + "source/SourceMeta;", "源元信息"),
    (K + "model/ContentType;", "内容类型"),
    (K + "model/Capability;", "能力枚举"),
    (K + "model/ContentPayload;", "内容载荷"),
    (K + "model/ContentPayload$Images;", "图片载荷"),
    (K + "model/MediaItem;", "媒体条目"),
    (K + "model/Chapter;", "章节"),
    (K + "model/ImagePage;", "图片页模型"),
    # 宿主提供第三方库公开 API
    ("Lcom/google/gson/Gson;", "Gson"),
    ("Lokhttp3/OkHttpClient;", "OkHttpClient"),
    ("Lokhttp3/Request;", "OkHttp Request"),
    ("Lokio/Buffer;", "Okio Buffer"),
    ("Lorg/jsoup/Jsoup;", "Jsoup"),
    ("Lkotlinx/coroutines/Dispatchers;", "Coroutines Dispatchers"),
    ("Lkotlinx/coroutines/CoroutineScope;", "Coroutines CoroutineScope"),
    ("Landroidx/preference/PreferenceManager;", "AndroidX Preference"),
    ("Lcom/whl/quickjs/wrapper/QuickJSContext;", "QuickJS 封装"),
    ("Lkotlinx/serialization/json/Json;", "kotlinx.serialization Json"),
    ("Landroidx/compose/runtime/Composer;", "Compose Runtime Composer"),
    ("Landroidx/compose/ui/platform/ComposeView;", "ComposeView"),
]

PLUGIN_MANIFEST_SYNTHETIC_CTOR = (
    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ILcom/sasa/box/kernel/plugin/PluginKind;"
    "Lcom/sasa/box/kernel/model/ContentType;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;"
    "Ljava/util/List;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
    "Ljava/lang/String;Ljava/lang/String;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;"
    "Lcom/sasa/box/kernel/plugin/PluginUiHint;ILkotlin/jvm/internal/DefaultConstructorMarker;)V"
)

PLUGIN_MANIFEST_FULL_CTOR = (
    "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ILcom/sasa/box/kernel/plugin/PluginKind;"
    "Lcom/sasa/box/kernel/model/ContentType;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;"
    "Ljava/util/List;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;"
    "Ljava/lang/String;Ljava/lang/String;Ljava/util/List;Ljava/lang/String;Ljava/lang/String;"
    "Lcom/sasa/box/kernel/plugin/PluginUiHint;)V"
)

REQUIRED_METHODS = [
    # PluginManifest 构造器（完整参数 + 默认参数合成构造器）
    (K + "plugin/PluginManifest;", "<init>", PLUGIN_MANIFEST_FULL_CTOR, "PluginManifest 完整构造器"),
    (
        K + "plugin/PluginManifest;", "<init>", PLUGIN_MANIFEST_SYNTHETIC_CTOR,
        "PluginManifest 默认参数构造器（DefaultConstructorMarker 未被重命名）",
    ),
    (K + "plugin/PluginManifest;", "validate", "()Ljava/util/List;", "PluginManifest.validate"),
    (K + "plugin/PluginManifest$Companion;", "gson", "()Lcom/google/gson/Gson;", "PluginManifest.gson()"),
    # HostContentViewProvider
    (
        K + "plugin/HostContentViewProvider;", "createContentView",
        "(Landroid/content/Context;Lcom/sasa/box/kernel/plugin/HostContentViewRequest;"
        "Lcom/sasa/box/kernel/plugin/HostContentViewCallbacks;)Landroid/view/View;",
        "HostContentViewProvider.createContentView",
    ),
    (
        K + "plugin/HostDockProvider;", "createDockView",
        "(Landroid/content/Context;Lcom/sasa/box/kernel/plugin/PluginContext;)Landroid/view/View;",
        "HostDockProvider.createDockView",
    ),
    (
        K + "plugin/HostCustomScreen;", "<init>",
        "(Ljava/lang/String;Ljava/lang/String;Lkotlin/jvm/functions/Function2;)V",
        "HostCustomScreen 构造器（Function2 lambda）",
    ),
    (
        K + "plugin/HostCustomScreen;", "getCreateView",
        "()Lkotlin/jvm/functions/Function2;",
        "HostCustomScreen.getCreateView",
    ),
    # StandardExtensions
    (K + "extension/StandardExtensions;", "getALL", "()Ljava/util/List;", "StandardExtensions.getALL"),
    (K + "extension/StandardExtensions;", "getTRANSLATE", "()Lcom/sasa/box/kernel/plugin/ExtensionPointDecl;", "StandardExtensions.TRANSLATE"),
    (K + "extension/StandardExtensions;", "getCONTENT_FILTER", "()Lcom/sasa/box/kernel/plugin/ExtensionPointDecl;", "StandardExtensions.CONTENT_FILTER"),
    (K + "extension/StandardExtensions$ContentFilter;", "filterImages", "(Ljava/util/List;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentFilter.filterImages"),
    (K + "extension/StandardExtensions$ContentFilter;", "filterText", "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentFilter.filterText"),
    (K + "extension/StandardExtensions$Translator;", "translate", "(Ljava/lang/String;Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "Translator.translate"),
    (K + "extension/StandardExtensions$ImageEnhancer;", "enhance", "([BLkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ImageEnhancer.enhance"),
    (K + "extension/StandardExtensions$Downloader;", "download", "(Lcom/sasa/box/kernel/model/MediaItem;Ljava/util/List;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "Downloader.download"),
    # ContentSource / SourceFactory suspend 契约
    (K + "source/ContentSource;", "content", "(Ljava/lang/String;Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentSource.content suspend"),
    (K + "source/ContentSource;", "search", "(Ljava/lang/String;ILkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentSource.search suspend"),
    (K + "source/ContentSource;", "home", "(Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentSource.home suspend"),
    (K + "source/ContentSource;", "chapters", "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentSource.chapters suspend"),
    (K + "source/ContentSource;", "detail", "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "ContentSource.detail suspend"),
    (K + "source/SourceFactory;", "create", "(Lcom/sasa/box/kernel/source/SourceConfig;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "SourceFactory.create suspend"),
    (K + "source/SourceFactory;", "createAll", "(Ljava/lang/String;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;", "SourceFactory.createAll suspend"),
    # PluginHttp suspend 契约
    (
        K + "plugin/PluginHttp;", "get",
        "(Ljava/lang/String;Ljava/util/Map;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;",
        "PluginHttp.get suspend",
    ),
    # 第三方库关键成员
    ("Lokhttp3/Request$Builder;", "build", "()Lokhttp3/Request;", "OkHttp Request.Builder.build"),
    ("Lokhttp3/OkHttpClient;", "newCall", "(Lokhttp3/Request;)Lokhttp3/Call;", "OkHttpClient.newCall"),
    ("Lcom/google/gson/Gson;", "toJson", "(Ljava/lang/Object;)Ljava/lang/String;", "Gson.toJson"),
    ("Lorg/jsoup/Jsoup;", "parse", "(Ljava/lang/String;)Lorg/jsoup/nodes/Document;", "Jsoup.parse"),
    ("Lkotlinx/coroutines/Dispatchers;", "getIO", "()Lkotlinx/coroutines/CoroutineDispatcher;", "Dispatchers.IO"),
]

REQUIRED_FIELDS = [
    (
        K + "extension/StandardExtensions;", "INSTANCE",
        "Lcom/sasa/box/kernel/extension/StandardExtensions;",
        "StandardExtensions.INSTANCE",
    ),
]

# 按名称检查所有 suspend 方法（描述符必须包含未重命名的 Continuation）
SUSPEND_METHODS = [
    (K + "source/ContentSource;", ["home", "category", "search", "detail", "chapters", "content",
                                   "filters", "configFields", "saveConfigField", "accountState",
                                   "login", "loginWithCookies", "logout", "checkWebLogin",
                                   "completeWebLogin"]),
    (K + "source/SourceFactory;", ["create", "createAll"]),
    (K + "plugin/PluginHttp;", ["get", "post", "getBytes"]),
    (K + "extension/StandardExtensions$ContentFilter;", ["filterText", "filterImages", "filterPlayUrl"]),
    (K + "extension/StandardExtensions$Translator;", ["translate"]),
    (K + "extension/StandardExtensions$ImageEnhancer;", ["enhance"]),
    (K + "extension/StandardExtensions$SearchRanker;", ["rank"]),
    (K + "extension/StandardExtensions$Downloader;", ["download"]),
    (K + "extension/StandardExtensions$PayloadPostProcessor;", ["process"]),
]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("apk", type=Path)
    args = parser.parse_args()
    if not args.apk.is_file():
        raise SystemExit(f"APK 不存在：{args.apk}")
    abi = ReleaseAbi(args.apk)
    failures = []

    for desc, label in REQUIRED_CLASSES:
        if not abi.has_class(desc):
            failures.append(f"缺少类 {desc}（{label}）")
    for cls, name, desc, label in REQUIRED_METHODS:
        if not abi.has_method(cls, name, desc):
            failures.append(f"缺少成员 {cls}->{name}{desc}（{label}）")
    for cls, name, typ, label in REQUIRED_FIELDS:
        if not abi.has_field(cls, name, typ):
            failures.append(f"缺少字段 {cls}->{name}:{typ}（{label}）")
    for cls, names in SUSPEND_METHODS:
        methods = abi.methods_of(cls)
        for name in names:
            # Kotlin 内联值类（如 Result）返回类型会在 JVM 方法名后追加 `-<hash>`，需兼容该 mangle
            if not any(
                (mname == name or mname.startswith(name + "-"))
                and "Lkotlin/coroutines/Continuation;" in mdesc
                for mname, mdesc in methods
            ):
                failures.append(
                    f"suspend 方法缺少 Continuation 描述符：{cls}->{name}"
                    f"（共 {len(methods)} 个方法，可能 Continuation 被 R8 重命名）",
                )

    if failures:
        print(f"Release ABI 检查失败（{args.apk.name}，{len(failures)} 项）：")
        for item in failures:
            print(f"  - {item}")
        sys.exit(1)
    print(
        f"Release ABI 检查通过：{args.apk.name}（{args.apk.stat().st_size} bytes），"
        f"{sum(len(d.classes) for d in abi.dexes)} 个类，"
        f"{len(REQUIRED_CLASSES)} 个关键类 / {len(REQUIRED_METHODS)} 个关键成员 / "
        f"{len(REQUIRED_FIELDS)} 个字段 / {sum(len(names) for _, names in SUSPEND_METHODS)} 个 suspend 方法",
    )


if __name__ == "__main__":
    main()
