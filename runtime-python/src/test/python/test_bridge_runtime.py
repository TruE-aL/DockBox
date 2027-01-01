"""runtime-python 桥接层的本地验证脚本。

在普通 CPython 3.11 环境直接运行原版 hipy pyc 与 zero_bridge.py，
验证：初始化、模块自检、加载两个源、按 key 隔离调用、CatVod 六个方法。

Chaquopy 仅在 Android 上提供 `com.chaquo.python`，这里用空桩替代，
不改变 zero_bridge 与 hipy 自带模块的行为。

运行：
    python3.11 runtime-python/src/test/python/test_bridge_runtime.py
依赖：
    requests beautifulsoup4 lxml pycryptodome pyquery cssselect jsonpath-ng cachetools
"""

import json
import os
import sys
import tempfile
import types
from pathlib import Path

sys.dont_write_bytecode = True

REPO_ROOT = Path(__file__).resolve().parents[4]
PY_SRC = REPO_ROOT / "runtime-python" / "src" / "main" / "python"
ASSETS = REPO_ROOT / "runtime-python" / "src" / "main" / "assets" / "python-assets"

SPIDER_A = """
from base.spider import Spider as BaseSpider

class Spider(BaseSpider):
    def init(self, extend=""):
        pass
    def getName(self):
        return "测试源A"
    def homeContent(self, filter=False):
        return {"class": [{"type_id": "1", "type_name": "电影"}],
                "list": [{"vod_id": "1", "vod_name": "影片A",
                          "vod_pic": "http://img/a.jpg", "vod_remarks": "HD"}]}
    def homeVideoContent(self):
        return {}
    def categoryContent(self, tid, pg, filter, extend):
        return {"page": 1, "pagecount": 1, "limit": 20, "total": 1,
                "list": [{"vod_id": "1", "vod_name": "分类A-" + str(tid)}]}
    def searchContent(self, key, quick, pg):
        return {"list": [{"vod_id": "1", "vod_name": "搜索A-" + key}]}
    def detailContent(self, ids):
        return {"list": [{"vod_id": "1", "vod_name": "影片A",
                          "vod_play_from": "线路A$$$线路B",
                          "vod_play_url": "第1集$http://play/a1.m3u8#第2集$http://play/a2.m3u8$$$第1集$http://play/b1.m3u8"}]}
    def playerContent(self, flag, id, vipFlags):
        return {"parse": 0, "playUrl": id, "header": {"User-Agent": "TestUA"}}
    def isVideoFormat(self, url):
        return False
    def manualVideoCheck(self):
        return False
"""

SPIDER_B = """
from base.spider import Spider as BaseSpider

class Spider(BaseSpider):
    def init(self, extend=""):
        pass
    def getName(self):
        return "测试源B"
    def homeContent(self, filter=False):
        return {"list": [{"vod_id": "2", "vod_name": "影片B"}]}
    def homeVideoContent(self):
        return {}
    def categoryContent(self, tid, pg, filter, extend):
        return {"list": []}
    def searchContent(self, key, quick, pg):
        return {"list": [{"vod_id": "2", "vod_name": "搜索B-" + key}]}
    def detailContent(self, ids):
        return {"list": []}
    def playerContent(self, flag, id, vipFlags):
        return {"parse": 0, "playUrl": id}
    def isVideoFormat(self, url):
        return False
    def manualVideoCheck(self):
        return False
"""


def install_chaquopy_stub():
    for name in ("com", "com.chaquo", "com.chaquo.python"):
        sys.modules.setdefault(name, types.ModuleType(name))
    sys.modules["com.chaquo.python"].Python = type("Python", (), {})


def invoke(key, method, *args):
    raw = zero_bridge.invoke(method, json.dumps(list(args)), key)
    assert raw.get("ok"), "invoke %s failed: %s" % (method, raw)
    return json.loads(raw["data"])


def main():
    install_chaquopy_stub()
    sys.path.insert(0, str(PY_SRC))
    sys.path.insert(0, str(ASSETS))

    import zero_bridge  # noqa: F401

    globals()["zero_bridge"] = zero_bridge
    with tempfile.TemporaryDirectory() as tmp:
        files_dir = os.path.join(tmp, "files")
        os.makedirs(files_dir, exist_ok=True)
        setup = zero_bridge.setup(str(ASSETS), files_dir, 9978)
        assert setup["ok"], "zero_bridge.setup failed: %s" % setup
        assert setup["port"] == 9978
        check = json.loads(zero_bridge.selfcheck())
        assert check["ready"] is True, check
        for mod in ("proxy_handler", "spider_test", "base.spider", "base.htmlParser", "base.localProxy"):
            assert check["modules"].get(mod) == "ok", "module %s not ok: %s" % (mod, check)
        assert zero_bridge.t4_api() == "http://127.0.0.1:9978/proxy?do=py"

        spider_a = os.path.join(tmp, "spider_a.py")
        spider_b = os.path.join(tmp, "spider_b.py")
        for path, code in ((spider_a, SPIDER_A), (spider_b, SPIDER_B)):
            with open(path, "w", encoding="utf-8") as f:
                f.write(code)

        for path, expected in ((spider_a, "测试源A"), (spider_b, "测试源B")):
            loaded = zero_bridge.get_spider(path)
            assert loaded["ok"], loaded
            assert loaded["name"] == expected, loaded

        home_a = invoke(spider_a, "homeContent", False)
        assert home_a["list"][0]["vod_name"] == "影片A", home_a
        home_b = invoke(spider_b, "homeContent", False)
        assert home_b["list"][0]["vod_name"] == "影片B", home_b

        category_a = invoke(spider_a, "categoryContent", "精选", "2", True, {})
        assert category_a["list"][0]["vod_name"] == "分类A-精选", category_a

        search_a = invoke(spider_a, "searchContent", "剑", False, "1")
        assert search_a["list"][0]["vod_name"] == "搜索A-剑", search_a
        search_b = invoke(spider_b, "searchContent", "剑", False, "1")
        assert search_b["list"][0]["vod_name"] == "搜索B-剑", search_b

        detail = invoke(spider_a, "detailContent", ["1"])
        show = detail["list"][0]
        assert show["vod_play_from"] == "线路A$$$线路B"
        assert "第2集$http://play/a2.m3u8" in show["vod_play_url"]

        player = invoke(spider_a, "playerContent", "线路A", "http://play/a1.m3u8", None)
        assert player["parse"] == 0
        assert player["playUrl"] == "http://play/a1.m3u8"
        assert player["header"]["User-Agent"] == "TestUA"

    print("runtime-python bridge validation passed")


if __name__ == "__main__":
    main()
