"""jsonpath 兼容 shim。

背景
────
hipy 的 `base/htmlParser.pyc` 里这样用：

    from jsonpath import jsonpath
    result = jsonpath(html_or_dict, '$..name')

也就是说它依赖的是 PyPI 上那个老包 `jsonpath`（`jsonpath.jsonpath(expr, data)`）。

但那个包在 Chaquopy 的 Android wheel 仓库里不存在，无法安装。
`jsonpath-ng` 有，但 API 完全不同（`parse(expr).find(data)`）。

本文件把 `jsonpath-ng` 包装成老包的调用形式，让 hipy 的 pyc 无需修改即可运行。

老包 API
────────
    jsonpath(data, expr, result_type='VALUE', debug=0, use_eval=True)
    返回匹配列表，无匹配时返回 False

注意参数顺序：**data 在前，expr 在后**
（这是老 `jsonpath` 包的顺序，容易和 jsonpath-ng 的 expr 在前搞混）
"""
import json as _json

try:
    from jsonpath_ng.ext import parse as _ng_parse
    _HAS_NG = True
except ImportError:  # pragma: no cover
    try:
        from jsonpath_ng import parse as _ng_parse
        _HAS_NG = True
    except ImportError:
        _HAS_NG = False


def jsonpath(data, expr, result_type='VALUE', debug=0, use_eval=True):
    """兼容老 `jsonpath` 包的接口。

    Args:
        data:        被查询的对象（dict / list / JSON 字符串）
        expr:        JSONPath 表达式，如 '$..name'
        result_type: 'VALUE'（默认）或 'PATH'
        debug:       忽略（老包用于打印调试）
        use_eval:    忽略

    Returns:
        list: 匹配到的值（result_type='VALUE'）
        list: 匹配到的路径字符串（result_type='PATH'）
        False: 无匹配（老包的行为，保持兼容）
    """
    if not _HAS_NG:
        raise ImportError("jsonpath_ng 未安装，无法提供 jsonpath 兼容层")

    # 允许传 JSON 字符串
    if isinstance(data, (str, bytes)):
        try:
            data = _json.loads(data)
        except Exception:
            return False

    try:
        compiled = _ng_parse(expr)
    except Exception:
        return False

    matches = compiled.find(data)
    if not matches:
        return False

    if result_type == 'PATH':
        return [str(m.full_path) for m in matches]
    return [m.value for m in matches]


# 老包还导出 JsonPath 类，部分源会用到
class JsonPath:
    """极简 JsonPath 包装，对应老包的 jsonpath.JsonPath。"""

    def __init__(self, expr):
        self.expr = expr

    def find(self, data):
        result = jsonpath(data, self.expr)
        return [] if result is False else result

    def parse(self, data):
        return self.find(data)
