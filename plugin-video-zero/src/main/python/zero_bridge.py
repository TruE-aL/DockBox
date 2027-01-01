"""DockBox video-zero 模块的 Python 入口。

职责：
  1. 把打包在 assets 里的 hipy pyc 加载进 sys.path
  2. 实现 IPyLoader 对应的 6 个函数，供 Kotlin 侧通过 Chaquopy 调用
  3. 上报本地代理端口，让 t4_api 指向正确的地址

设计原则：
  * **不修改 hipy 的任何 pyc**。它们原封不动地跑。
  * 所有"胶水"逻辑都写在本文档里，方便审计。
  * Kotlin 侧只认这里的函数名，不直接碰 hipy 内部。
"""
import os
import sys
import json
import base64
import traceback

_LOG = []


def log(msg):
    """统一日志出口。Kotlin 侧可以读 get_logs() 拿回去打到 logcat。"""
    line = str(msg)
    _LOG.append(line)
    if len(_LOG) > 500:
        del _LOG[:250]
    print("[video-zero] " + line)


def get_logs():
    return list(_LOG)


def clear_logs():
    del _LOG[:]


# ────────────────────────────────────────────────────────────────
# 初始化
# ────────────────────────────────────────────────────────────────

_ready = False
_error = None


def setup(assets_dir, files_dir, port):
    """由 Kotlin 在 Python.start() 之后调用一次。

    Args:
        assets_dir: APK 内 assets 目录在本地的绝对路径
                    （Chaquopy 会把 assets 解到 filesDir 下，Kotlin 侧传进来）
        files_dir:  可写的缓存根目录
        port:       本地代理端口（供 localProxy.get_port 返回）

    Returns:
        dict: {"ok": True, "python": "...", "modules": [...]}
    """
    global _ready, _error
    try:
        # 1. 让 hipy 的模块可以被 import
        if assets_dir not in sys.path:
            sys.path.insert(0, assets_dir)

        # 2. 建立缓存目录（hipy 的 get_cache_dir 会用到）
        cache = os.path.join(files_dir, "hipy-cache")
        os.makedirs(cache, exist_ok=True)

        # 3. 注入端口，让 base.localProxy 返回正确地址
        from base import localProxy
        localProxy.set_port(port)

        # 4. 验证四个关键模块能否导入
        import proxy_handler       # noqa: F401
        import spider_test         # noqa: F401
        from base import spider    # noqa: F401
        from base import htmlParser  # noqa: F401

        _ready = True
        _error = None
        log("setup ok, python=%s port=%d" % (sys.version.split()[0], port))
        return {
            "ok": True,
            "python": sys.version,
            "port": port,
            "assets_dir": assets_dir,
            "cache_dir": cache,
        }
    except Exception as e:
        _error = "%s: %s\n%s" % (type(e).__name__, e, traceback.format_exc())
        log("setup FAILED\n" + _error)
        return {"ok": False, "error": _error}


def is_ready():
    return _ready


def last_error():
    return _error


# ────────────────────────────────────────────────────────────────
# 内部：把 hipy 返回值规范化成 Kotlin 好用的形式
# ────────────────────────────────────────────────────────────────

def _to_json(value):
    """hipy 的方法通常返回 JSON 字符串或 dict，统一成字符串。"""
    if value is None:
        return None
    if isinstance(value, str):
        return value
    try:
        return json.dumps(value, ensure_ascii=False)
    except Exception:
        return str(value)


def _call(spider, method, args):
    """调用 spider 的某个方法，统一异常处理。"""
    try:
        fn = getattr(spider, method, None)
        if fn is None:
            return {"ok": False, "error": "method not found: " + method}
        result = fn(*args)
        return {"ok": True, "data": _to_json(result)}
    except Exception as e:
        log("call %s failed: %s" % (method, e))
        return {
            "ok": False,
            "error": "%s: %s" % (type(e).__name__, e),
            "traceback": traceback.format_exc(),
        }


# ────────────────────────────────────────────────────────────────
# IPyLoader 的 6 个方法（与 AVBox 的 interface 一一对应）
# ────────────────────────────────────────────────────────────────

def clear():
    """清空所有已加载的源实例。"""
    try:
        import proxy_handler
        proxy_handler._spider_cache.clear()
        log("cleared")
        return {"ok": True}
    except Exception as e:
        return {"ok": False, "error": str(e)}


_config_json = None


def set_config(config_json):
    """设置源配置（归零box 的 set_config）。"""
    global _config_json
    try:
        import proxy_handler
        _config_json = config_json
        proxy_handler.set_config(config_json, os.path.dirname(__file__))
        return {"ok": True}
    except Exception as e:
        return {"ok": False, "error": str(e), "traceback": traceback.format_exc()}


_recent_key = None


def set_recent_py_key(key):
    global _recent_key
    _recent_key = key
    return {"ok": True, "key": key}


def get_spider(key, cls=None, ext=None):
    """加载一个源，返回它的基本信息（不是对象本身，跨语言传不了）。"""
    try:
        if not _ready:
            return {"ok": False, "error": "not ready, call setup() first"}
        import proxy_handler
        spider, err = proxy_handler.load_spider(key, ext)
        if spider is None:
            return {"ok": False, "error": err or "load_spider returned None"}

        name = None
        try:
            name = _to_json(spider.getName())
        except Exception:
            pass

        return {"ok": True, "key": key, "name": name}
    except Exception as e:
        return {"ok": False, "error": str(e), "traceback": traceback.format_exc()}


def invoke(method, args_json, key=None):
    """通用调用入口：按方法名分发到 hipy 的 Spider 方法。

    Args:
        method:    "homeContent" / "categoryContent" / "detailContent" /
                   "searchContent" / "playerContent" / "action" / ...
        args_json: JSON 数组字符串，按方法签名顺序传参
        key:       源 key；多源并存时按 key 定位，为空时退回最近加载的源

    Returns:
        dict: {"ok": bool, "data": str|None, "error": str|None}
    """
    try:
        if not _ready:
            return {"ok": False, "error": "not ready, call setup() first"}
        use_key = key or _recent_key
        if use_key is None:
            return {"ok": False, "error": "no spider loaded, call get_spider() first"}

        import proxy_handler
        spider, err = proxy_handler.load_spider(use_key, None)
        if spider is None:
            return {"ok": False, "error": err or "load_spider returned None"}

        args = json.loads(args_json) if args_json else []
        return _call(spider, method, args)
    except Exception as e:
        return {"ok": False, "error": str(e), "traceback": traceback.format_exc()}


def proxy_invoke(params_json):
    """代理调用。params_json 是 dict 的 JSON。"""
    try:
        if not _ready:
            return {"ok": False, "error": "not ready, call setup() first"}
        import proxy_handler
        result = proxy_handler.handle_proxy(params_json)
        # handle_proxy 契约：[statusCode, contentType, data, headers, isBase64]
        if isinstance(result, (list, tuple)) and len(result) >= 5:
            return {
                "ok": True,
                "statusCode": result[0],
                "contentType": result[1],
                "data": result[2],
                "headers": _to_json(result[3]),
                "isBase64": bool(result[4]),
                "isBase64Encoded": bool(result[4]),
            }
        return {"ok": True, "raw": _to_json(result)}
    except Exception as e:
        return {"ok": False, "error": str(e), "traceback": traceback.format_exc()}


# ────────────────────────────────────────────────────────────────
# t4_api 回调
# ────────────────────────────────────────────────────────────────

def t4_api():
    """Python 侧给源用的回调地址。"""
    try:
        from base import localProxy
        return "http://127.0.0.1:%d/proxy?do=py" % localProxy.get_port()
    except Exception as e:
        return {"error": str(e)}


# ────────────────────────────────────────────────────────────────
# 自检
# ────────────────────────────────────────────────────────────────

def selfcheck():
    """给 Kotlin 侧做启动自检用。"""
    result = {"ready": _ready, "error": _error, "python": sys.version, "modules": {}}
    for mod in ["proxy_handler", "spider_test", "base.spider", "base.htmlParser", "base.localProxy"]:
        try:
            __import__(mod)
            result["modules"][mod] = "ok"
        except Exception as e:
            result["modules"][mod] = "%s: %s" % (type(e).__name__, e)
    try:
        from base import localProxy
        result["port"] = localProxy.get_port()
    except Exception:
        result["port"] = None
    return json.dumps(result, ensure_ascii=False)