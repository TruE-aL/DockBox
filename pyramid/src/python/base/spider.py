# -*- coding: utf-8 -*-
"""
爬虫基类 - Windows 版本
兼容 drpy-node hipy 的 BaseSpider

本文件由归零box（com.example.peekpro v1.5.8）的 base/spider.pyc 逆向还原而成。
还原策略：行为等价（behavior-equivalent），实现使用地道 Python 写法。
每个方法均与原始字节码逐一对照，见 zerobox-reverse/analysis/02-disasm/spider.dis.txt

原始模块级全局变量（保持同名以兼容子类引用）：
    _HAS_LXML / _HAS_SOURCE_LOADER / _HAS_URLLIB3 / _HAS_CRYPTO / _ENV / _log
"""

import os
import re
import io
import json
import time
import zlib
import gzip
import base64
import hashlib
import tempfile
import tokenize
import warnings
from abc import abstractmethod, ABCMeta
from urllib.parse import urljoin, quote, unquote

# ── 可选依赖探测 ────────────────────────────────────────────────
try:
    import requests
except ImportError:  # pragma: no cover
    requests = None

try:
    from lxml import etree

    _HAS_LXML = True
except ImportError:
    etree = None
    _HAS_LXML = False

try:
    from importlib.machinery import SourceFileLoader

    _HAS_SOURCE_LOADER = True
except ImportError:
    SourceFileLoader = None
    _HAS_SOURCE_LOADER = False

try:
    from urllib3 import encode_multipart_formdata

    _HAS_URLLIB3 = True
except ImportError:
    encode_multipart_formdata = None
    _HAS_URLLIB3 = False

try:
    from Crypto.Cipher import AES
    from Crypto.Cipher import PKCS1_v1_5 as PKCS1_cipher
    from Crypto.Util.Padding import unpad
    from Crypto.PublicKey import RSA

    _HAS_CRYPTO = True
except ImportError:
    AES = None
    PKCS1_cipher = None
    unpad = None
    RSA = None
    _HAS_CRYPTO = False

# ── 全局配置 ────────────────────────────────────────────────────
_ENV = 'T4'
_log = print

warnings.filterwarnings('ignore')
try:
    if requests is not None:
        requests.packages.urllib3.disable_warnings()
except Exception:
    pass


class Spider(metaclass=ABCMeta):
    """
    爬虫基类，所有爬虫源都需要继承此类，兼容 drpy-node hipy
    """

    ENV = _ENV
    _instance = None

    def __init__(self, query_params=None, t4_api=None):
        self.query_params = query_params if query_params is not None else {}
        self.t4_api = t4_api if t4_api is not None else ''
        self.extend = ''
        self._cache = {}

    def __new__(cls, *args, **kwargs):
        if cls._instance:
            return cls._instance
        cls._instance = super().__new__(cls)
        return cls._instance

    # ── CatVod 契约（由子类实现） ───────────────────────────────
    @abstractmethod
    def init(self, extend=""):
        """初始化爬虫，可以接收扩展参数"""

    def homeContent(self, filter):
        """返回首页内容"""
        return {}

    def homeVideoContent(self):
        """返回首页视频内容"""
        return {}

    def categoryContent(self, tid, pg, filter, extend):
        """返回分类内容"""
        return {}

    def detailContent(self, ids):
        """返回详情内容"""
        return {}

    def searchContent(self, key, quick, pg="1"):
        return {}

    def playerContent(self, flag, id, vipFlags):
        """返回播放内容"""
        return {}

    def liveContent(self, url):
        return {}

    def localProxy(self, param):
        return None

    def isVideoFormat(self, url):
        """判断是否为视频格式"""
        return False

    def manualVideoCheck(self):
        """手动视频检查"""
        return False

    def action(self, action):
        return None

    def destroy(self):
        return None

    def getName(self):
        """获取爬虫名称"""
        return 'BaseSpider'

    def init_api_ext_file(self):
        """初始化API扩展文件"""
        return None

    def getDependence(self):
        """获取依赖的爬虫文件列表"""
        return []

    def setExtendInfo(self, extend):
        """设置扩展信息"""
        self.extend = extend

    def loadSpider(self, name):
        return self.loadModule(name).Spider()

    # ── 模块加载 ─────────────────────────────────────────────────
    def loadModule(self, name, fileName=None):
        if not _HAS_SOURCE_LOADER:
            raise ImportError('SourceFileLoader is required for loadModule')
        if fileName is None:
            fileName = name
        return SourceFileLoader(name, fileName).load_module()

    # ── 缓存目录（Android/Chaquopy 优先，回退临时目录） ─────────
    def _get_cache_dir(self):
        try:
            from com.chaquo.python import Python

            cache_dir = Python.getPlatform().getApplication().getCacheDir().getAbsolutePath()
            py_cache_dir = os.path.join(cache_dir, 'py_cache')
        except Exception:
            py_cache_dir = os.path.join(tempfile.gettempdir(), 'piliplus_spider')
        try:
            os.makedirs(py_cache_dir, exist_ok=True)
        except Exception:
            pass
        return py_cache_dir

    def _get_cache_file(self, key):
        key_hash = hashlib.md5(str(key).encode('utf-8')).hexdigest()
        return os.path.join(self._get_cache_dir(), f'{key_hash}.json')

    def _write_cache_file(self, key, item):
        try:
            with open(self._get_cache_file(key), 'w', encoding='utf-8') as f:
                json.dump(item, f, ensure_ascii=False)
        except Exception:
            pass

    def _read_cache_file(self, key):
        cache_file = self._get_cache_file(key)
        if not os.path.exists(cache_file):
            return None
        try:
            with open(cache_file, 'r', encoding='utf-8') as f:
                return json.load(f)
        except Exception:
            return None

    def _delete_cache_file(self, key):
        cache_file = self._get_cache_file(key)
        try:
            if os.path.exists(cache_file):
                os.remove(cache_file)
        except Exception:
            pass

    # ── 本地代理 ─────────────────────────────────────────────────
    def getProxyUrl(self, flag=True):
        """获取本地代理地址

        @param flag: True 表示只走 127.0.0.1，False 使用设备局域网 IP
        @return: 代理 URL
        """
        if 't4' == str(self.ENV).lower():
            return self.t4_api
        try:
            from base.localProxy import Proxy

            proxy = Proxy()
            return f'{proxy.getUrl(flag)}?do=py'
        except ImportError:
            return 'http://127.0.0.1:9978/proxy?do=py'

    def getProxyPort(self):
        """获取本地代理端口"""
        try:
            from base.localProxy import get_port

            return get_port()
        except ImportError:
            return 9978

    # ── 缓存（内存 + 文件双层 + expire） ─────────────────────────
    def setCache(self, key, value, expire=None):
        """设置缓存键值对，可选的过期时间"""
        item = {
            'value': value,
        }
        if expire:
            item['expire'] = time.time() + expire
        self._cache[key] = item
        self._write_cache_file(key, item)

    def getCache(self, key, default=None):
        """获取缓存值，如果已过期则返回 None 并删除该键"""
        item = self._cache.get(key)
        if item is None:
            item = self._read_cache_file(key)
            if item is not None:
                self._cache[key] = item
        if item is None:
            return default
        if item and 'expire' in item and item['expire']:
            if time.time() > item['expire']:
                if key in self._cache:
                    del self._cache[key]
                self._delete_cache_file(key)
                return default
            return item.get('value', default)
        return item

    def clearCache(self, key=None):
        if key is None:
            self._cache.clear()
            try:
                cache_dir = self._get_cache_dir()
                for file_name in os.listdir(cache_dir):
                    if file_name.endswith('.json'):
                        os.remove(os.path.join(cache_dir, file_name))
            except Exception:
                pass
            return
        if key in self._cache:
            del self._cache[key]
            self._delete_cache_file(key)
            return
        self._delete_cache_file(key)

    def cleanup(self):
        """清理所有过期的缓存项"""
        current_time = time.time()
        expired_keys = [
            key
            for key, item in self._cache.items()
            if isinstance(item, dict) and item.get('expire') and item['expire'] < current_time
        ]
        for key in expired_keys:
            self._cache.pop(key, None)
            self._delete_cache_file(key)

    # ── 正则 / 文本 ──────────────────────────────────────────────
    def regStr(self, src, reg, group=1):
        """正则提取字符串"""
        m = re.search(reg, src)
        src = ''
        if m:
            src = m.group(group)
        return src

    def custom_RegexGetText(self, Text, RegexText, Index=0, find_all=False):
        """改进版：支持返回所有匹配结果或单个匹配"""
        if not find_all:
            match = re.search(RegexText, Text, re.S | re.M)
            return match.group(Index) if match else ''
        return [m.group(Index) for m in re.finditer(RegexText, Text, re.S | re.M)]

    def removeHtmlTags(self, src):
        """移除HTML标签"""
        clean = re.compile('<.*?>')
        return re.sub(clean, '', src)

    def cleanText(self, src):
        """清理文本，移除 emoji 等"""
        clean = re.sub(
            '[\U0001F600-\U0001F64F\U0001F300-\U0001F5FF'
            '\U0001F680-\U0001F6FF\U0001F1E0-\U0001F1FF\u2600-\u26FF\u2700-\u27BF]',
            '',
            src,
        )
        return clean

    def cleanCharacters(self, text):
        """清理特殊控制字符"""
        if not text:
            return ''
        return re.sub('[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f]', '', str(text))

    @staticmethod
    def replaceAll(text, mtext, rtext):
        """字符串替换全部"""
        return re.sub(mtext, rtext, text)

    # ── HTTP ─────────────────────────────────────────────────────
    def fetch(self, url, params=None, headers=None, cookies=None, timeout=15,
              verify=True, allow_redirects=True, stream=False):
        """GET请求"""
        rsp = requests.get(url, params=params, headers=headers, cookies=cookies,
                           timeout=timeout, verify=verify,
                           allow_redirects=allow_redirects, stream=stream)
        rsp.encoding = 'utf-8'
        return rsp

    def post(self, url, data=None, headers=None, cookies=None, timeout=15,
             verify=True, allow_redirects=True, stream=False, json_data=None):
        """POST请求"""
        rsp = requests.post(url, data=data, headers=headers, cookies=cookies,
                            timeout=timeout, verify=verify,
                            allow_redirects=allow_redirects, stream=stream, json=json_data)
        rsp.encoding = 'utf-8'
        return rsp

    def postJson(self, url, json_data=None, headers=None, cookies=None, timeout=15,
                 verify=True, allow_redirects=True, stream=False, **kwargs):
        """POST JSON请求"""
        if json_data is None:
            json_data = kwargs.get('json')
        rsp = requests.post(url, json=json_data, headers=headers, cookies=cookies,
                            timeout=timeout, verify=verify,
                            allow_redirects=allow_redirects, stream=stream)
        rsp.encoding = 'utf-8'
        return rsp

    def postBinary(self, url, data=None, boundary=None, headers=None, cookies=None,
                   timeout=15, verify=True, allow_redirects=True, stream=False):
        """POST Binary请求（multipart/form-data）"""
        if not _HAS_URLLIB3:
            raise ImportError('urllib3 is required for postBinary')
        if boundary is None:
            boundary = f'--dio-boundary-{int(time.time())}'
        if headers is None:
            headers = {}
        headers['Content-Type'] = f'multipart/form-data; boundary={boundary}'
        fields = []
        for key, value in (data or {}).items():
            fields.append((key, (None, value, None)))
        body, content_type = encode_multipart_formdata(fields, boundary=boundary)
        rsp = requests.post(url, data=body, headers=headers, cookies=cookies,
                            timeout=timeout, verify=verify,
                            allow_redirects=allow_redirects, stream=stream)
        rsp.encoding = 'utf-8'
        return rsp

    # ── HTML / XPath ─────────────────────────────────────────────
    def html(self, content):
        """解析HTML"""
        if not _HAS_LXML:
            return None
        return etree.HTML(content)

    def xpText(self, root, expr):
        """XPath提取文本"""
        ele = root.xpath(expr)
        if len(ele) == 0:
            return ''
        return ele[0]

    # ── JSON ─────────────────────────────────────────────────────
    @staticmethod
    def str2json(s):
        """字符串转JSON"""
        return json.loads(s)

    @staticmethod
    def json2str(obj):
        """JSON转字符串"""
        return json.dumps(obj, ensure_ascii=False)

    def safeJson(self, response, default=None):
        """安全解析响应JSON，失败返回默认值"""
        try:
            return response.json()
        except Exception as e:
            content = None
            try:
                content = (response.text or '')[:200]
            except Exception:
                content = '空'
            self.log(f'JSON解析失败: {e}, 响应内容: {content}')
            return {} if default is None else default

    def log(self, msg):
        if isinstance(msg, (dict, list)):
            msg = self.json2str(msg)
        else:
            msg = f'{msg}'
        _log(msg)

    # ── 编码 / 编解码 ────────────────────────────────────────────
    @staticmethod
    def encodeStr(input_str, encoding='utf-8'):
        """指定字符串编码（URL quote）"""
        return quote(input_str.encode(encoding, 'ignore'))

    @staticmethod
    def decodeStr(input_str, encoding='utf-8'):
        """指定字符串解码（URL unquote）"""
        return unquote(input_str, encoding)

    @staticmethod
    def hexStringTobytes(_str):
        """将hex字符串转成byte字节"""
        _str = _str.replace(' ', '')
        return bytes.fromhex(_str)

    @staticmethod
    def bytesToHexString(_bytes, no_space=True):
        """将byte字节转成hex字符串"""
        _str = ''.join('%02X ' % b for b in _bytes)
        if no_space:
            _str = _str.replace(' ', '')
        return _str

    @staticmethod
    def urljoin(base_url, path):
        return urljoin(base_url, path)

    @staticmethod
    def coverDict2form(data):
        """字典转form"""
        forms = []
        for k, v in (data or {}).items():
            forms.append(f'{k}={v}')
        return '&'.join(forms)

    @staticmethod
    def buildUrl(url, obj=None):
        """构建URL：把 obj 合并进 url 的 query 参数"""
        if obj is None:
            return url
        old_params = {}
        if '?' in url:
            old_query = url.split('?', 1)[1]
            for text in old_query.split('&'):
                parts = text.split('=', 1)
                if 2 == len(parts):
                    old_params[parts[0]] = parts[1]
        new_obj = old_params.copy()
        new_obj.update(obj)
        param_list = [f'{i}={new_obj[i]}' for i in new_obj]
        prs = '&'.join(param_list)
        if param_list:
            url = url.split('?', 1)[0] + '?' + prs
        return url

    @staticmethod
    def to_lower_camel_case(x):
        """转小驼峰法命名"""
        s = re.sub('_([a-zA-Z])', lambda m: m.group(1).upper(), x)
        return s[0].lower() + s[1:] if s else s

    @staticmethod
    def md5(text):
        """md5加密"""
        return hashlib.md5(str(text).encode('utf-8')).hexdigest()

    def hash(self, s, start=None, end=None):
        """计算字符串的MD5哈希值，并返回指定范围的子串"""
        hash_hex = self.md5(s)
        return hash_hex[start:end]

    # ── 压缩 ─────────────────────────────────────────────────────
    @staticmethod
    def gzinflate(compressed):
        """gzip解压(raw deflate)"""
        return zlib.decompress(compressed, -zlib.MAX_WBITS)

    @staticmethod
    def gzipCompress(compressed):
        """gzip解压"""
        return gzip.decompress(compressed)

    @staticmethod
    def gzip(input_str):
        """将字符串进行 gzip 压缩，并返回 base64 编码的结果"""
        try:
            utf8_bytes = input_str.encode('utf-8')
            compressed_data = zlib.compress(utf8_bytes, zlib.Z_BEST_COMPRESSION, zlib.MAX_WBITS | 16)
            b64_data = base64.b64encode(compressed_data).decode('ascii')
            return b64_data
        except Exception:
            raise

    @staticmethod
    def ungzip(b64_data):
        """解码 base64 字符串，进行 gzip 解压缩"""
        try:
            compressed_data = base64.b64decode(b64_data)
            decompressed_data = zlib.decompress(compressed_data, zlib.MAX_WBITS | 32)
            return decompressed_data.decode('utf-8')
        except Exception:
            raise

    # ── Base64 ───────────────────────────────────────────────────
    @staticmethod
    def base64Encode(text):
        """base64编码文本"""
        return base64.b64encode(text.encode('utf-8')).decode('utf-8')

    @staticmethod
    def base64Decode(text):
        """base64文本解码"""
        return base64.b64decode(text).decode('utf-8')

    @staticmethod
    def atob(text):
        """base64解码-同浏览器"""
        return base64.b64decode(text.encode('utf-8')).decode('latin1')

    @staticmethod
    def btoa(text):
        """base64编码-同浏览器"""
        return base64.b64encode(text.encode('latin1')).decode('utf-8')

    def base64_encode(self, data):
        """Base64 编码"""
        if isinstance(data, str):
            data = data.encode('utf-8')
        return base64.b64encode(data).decode('utf-8')

    def base64_decode(self, data):
        """Base64 解码"""
        return base64.b64decode(data).decode('utf-8')

    @staticmethod
    def utf8_array_to_str(data):
        """将整数列表（字节值）转换为 UTF-8 字符串"""
        byte_array = bytes(data)
        return byte_array.decode('utf-8')

    @staticmethod
    def bytes2stream(some_bytes):
        """字节转文件流"""
        return io.BytesIO(some_bytes)

    @staticmethod
    def stream2bytes(some_stream):
        """文件流转字节"""
        return some_stream.read()

    def skip_bytes(self, some_bytes, pos):
        """跳过位置之前的字节并返回"""
        some_stream = self.bytes2stream(some_bytes)
        some_stream.seek(pos)
        return self.stream2bytes(some_stream)

    # ── 加密 ─────────────────────────────────────────────────────
    @staticmethod
    def aes_cbc_decode(ciphertext, key, iv):
        """aes cbc格式解密"""
        if not _HAS_CRYPTO:
            raise ImportError('pycryptodome is required for AES decryption')
        ciphertext = base64.b64decode(ciphertext)
        decrypter = AES.new(key.encode(), AES.MODE_CBC, iv.encode())
        plaintext = decrypter.decrypt(ciphertext)
        plaintext = unpad(plaintext, AES.block_size)
        return plaintext.decode('utf-8')

    @staticmethod
    def rsa_private_decode(ciphertext, private_key, default_length=256):
        """rsa私钥解密"""
        if not _HAS_CRYPTO:
            raise ImportError('pycryptodome is required for RSA decryption')
        b64_ciphertext = ciphertext
        num_padding = 4 - (len(b64_ciphertext) % 4)
        if 4 > num_padding:
            b64_ciphertext = b64_ciphertext + '=' * num_padding
        ciphertext = base64.b64decode(b64_ciphertext)
        private_key = f'-----BEGIN RSA PRIVATE KEY-----\n{private_key}\n-----END RSA PRIVATE KEY-----'
        pri_Key = RSA.importKey(private_key)
        decrypter = PKCS1_cipher.new(pri_Key)
        length = len(ciphertext)
        if default_length >= length:
            plaintext = b''.join(decrypter.decrypt(ciphertext, b' '))
        else:
            offset = 0
            res = []
            while offset < length:
                if offset + default_length >= length:
                    res.append(decrypter.decrypt(ciphertext[offset:], b' '))
                else:
                    res.append(decrypter.decrypt(ciphertext[offset:offset + default_length], b' '))
                offset += default_length
            plaintext = b''.join(res)
        return plaintext.decode('utf-8')

    @staticmethod
    def rsa_public_encode(text, public_key, default_length=256):
        """rsa公钥加密"""
        if not _HAS_CRYPTO:
            raise ImportError('pycryptodome is required for RSA encryption')
        public_key = '-----BEGIN RSA PRIVATE KEY-----\n' + public_key + '\n-----END RSA PRIVATE KEY-----'
        pub_key = RSA.importKey(public_key)
        cipher = PKCS1_cipher.new(pub_key)
        text = text.encode('utf-8')
        length = len(text)
        if default_length >= length:
            rsa_text = base64.b64encode(cipher.encrypt(text))
        else:
            offset = 0
            res = []
            while offset < length:
                if offset + default_length >= length:
                    res.append(cipher.encrypt(text[offset:]))
                else:
                    res.append(cipher.encrypt(text[offset:offset + default_length]))
                offset += default_length
            byte_data = b''.join(res)
            rsa_text = base64.b64encode(byte_data)
        ciphertext = rsa_text.decode('utf-8')
        return ciphertext

    # ── 安全 eval ────────────────────────────────────────────────
    @staticmethod
    def check_unsafe_attributes(string):
        """安全检测需要exec执行的python代码"""
        g = tokenize.tokenize(io.BytesIO(string.encode('utf-8')).readline)
        pre_op = ''
        for toktype, tokval, _, _, _ in g:
            if tokenize.NAME == toktype and '.' == pre_op and tokval.startswith('_'):
                attr = tokval
                msg = "access to attribute '{0}' is unsafe.".format(attr)
                raise Exception(msg)
            if tokenize.OP == toktype:
                pre_op = tokval

    @staticmethod
    def remove_comments(text):
        """字符串删除注释"""
        pattern = re.compile('\\s*[\\\'\\"]{3}[\\S\\s]*?[\\\'\\"]{3}')
        text = pattern.sub('', text)
        pattern = re.compile('\\s*/\\*[\\S\\s]*?\\*/')
        text = pattern.sub('', text)
        lines = text.splitlines()
        lines = [
            txt for txt in lines
            if not txt.strip().startswith('//') and not txt.strip().startswith('#')
        ]
        text = '\n'.join(lines)
        return text.strip()

    def superStr2dict(self, text):
        """超级字符串转字典"""
        text = self.remove_comments(text)
        localdict = {'true': True, 'false': False, 'null': None}
        self.safe_eval(f'result={text}', localdict)
        return localdict.get('result', {})

    def eval_computer(self, text):
        """自定义的字符串安全计算器"""
        localdict = {}
        self.safe_eval('ret=' + text.replace('=', ''), localdict)
        return localdict.get('ret', None)

    def safe_eval(self, code, localdict=None):
        """安全执行python代码"""
        code = code.strip()
        if not code:
            return {}
        if localdict is None:
            localdict = {}
        builtins = __builtins__
        if isinstance(builtins, dict):
            builtins = builtins.copy()
        else:
            builtins = builtins.__dict__.copy()
        for key in ('__import__', 'eval', 'exec', 'globals', 'dir',
                    'copyright', 'open', 'quit'):
            builtins.pop(key, None)
        global_dict = {
            '__builtins__': builtins,
            'json': json,
            'print': print,
            're': re,
            'time': time,
            'base64': base64,
        }
        self.check_unsafe_attributes(code)
        exec(code, global_dict, localdict)
        return localdict

    # ── M3U8 去广告（核心能力） ──────────────────────────────────
    def fixAdM3u8(self, m3u8_text, m3u8_url, ad_remove):
        """修复带广告的m3u8文本

        算法：
          1. 解析 ad_remove 前缀
             'reg:<pattern>' → pattern，正则命中则该分段丢弃
             'js:<code>'     → code，交由 run_js 判定
             其它            → None，只做配对规范化
          2. 切出 m3u8_start（首个 #EXTINF 之前）与 m3u8_end（#EXT-X-ENDLIST 起）
          3. 按行扫描主体：
               遇 #EXTINF            → 收 2 行（EXTINF + 紧随的 URI），用 '&' 拼接
               遇 #EXT-X-DISCONTINUITY → 收 3 行（DISCONTINUITY + EXTINF + URI），用 '&' 拼接
               其它                  → 结束扫描
          4. 对每个配对：
               ad_remove 命中 → 丢弃
               末段非 http 且 m3u8_url 是 http → urljoin 补全
          5. 重组：'\n'.join([start, body, end]).strip()
        """
        if ad_remove.startswith('reg:'):
            ad_remove = ad_remove[4:]
            ad_mode = 'reg'
        elif ad_remove.startswith('js:'):
            ad_remove = ad_remove[3:]
            ad_mode = 'js'
        else:
            ad_remove = None
            ad_mode = None

        idx = m3u8_text.find('#EXTINF')
        m3u8_start = m3u8_text[:idx].strip()
        m3u8_body = m3u8_text[idx:m3u8_text.find('#EXT-X-ENDLIST')].strip()
        m3u8_end = m3u8_text[m3u8_text.find('#EXT-X-ENDLIST'):].strip()

        murls = []
        m3_body_list = m3u8_body.splitlines()
        m3_len = len(m3_body_list)
        i = 0
        while i < m3_len:
            mi = m3_body_list[i]
            # mi_1 在分支之前统一计算（与字节码一致：offset 560~602）
            mi_1 = m3_body_list[i + 1] if i + 1 < m3_len else ''
            if mi.startswith('#EXTINF'):
                murls.append('&'.join([mi, mi_1]))
                i += 2
            elif mi.startswith('#EXT-X-DISCONTINUITY'):
                mi_2 = m3_body_list[i + 2] if i + 2 < m3_len else ''
                murls.append('&'.join([mi, mi_1, mi_2]))
                i += 3
            else:
                break

        new_m3u8_body = []
        for murl in murls:
            if ad_remove:
                if ad_mode == 'reg':
                    if self.regStr(murl, ad_remove):
                        continue
                elif ad_mode == 'js':
                    if self.run_js(ad_remove):
                        continue
            murl_list = murl.split('&')
            last = murl_list[-1]
            if not last.startswith('http') and m3u8_url.startswith('http'):
                murl_list[-1] = self.urljoin(m3u8_url, last)
            new_m3u8_body.extend(murl_list)

        new_m3u8_body = '\n'.join(new_m3u8_body).strip()
        m3u8_text = '\n'.join([m3u8_start, new_m3u8_body, m3u8_end]).strip()
        return m3u8_text

    @staticmethod
    def isVideo():
        """返回是否为视频的匹配字符串"""
        return ''

    @staticmethod
    def adRemove():
        """m3u8广告移除函数"""
        return None

    # ── 随机 ─────────────────────────────────────────────────────
    def random32(self):
        """生成32字节的随机数据，并编码为base64字符串"""
        import secrets

        random_bytes = secrets.token_bytes(32)
        return base64.b64encode(random_bytes).decode('utf-8')

    def random11(self):
        """生成11位随机十六进制字符串"""
        import secrets

        return ''.join(secrets.choice('0123456789ABCDEF') for _ in range(11))

    def randomString(self, length, charset='0123456789ABCDEF'):
        """生成指定长度的随机字符串"""
        import secrets

        return ''.join(secrets.choice(charset) for _ in range(length))

    # ── JS 执行 ──────────────────────────────────────────────────
    def run_js(self, js_code):
        """执行 JavaScript 代码（基于 js2py）"""
        try:
            import js2py

            context = js2py.EvalJs()
            result = context.eval(js_code)
            if result is None:
                return ''
            if isinstance(result, (dict, list)):
                return json.dumps(result, ensure_ascii=False)
            return str(result)
        except ImportError:
            self.log('警告: js2py 未安装，无法执行 JavaScript')
            return ''
        except Exception as e:
            self.log(f'执行 JavaScript 失败: {e}')
            return ''

    def evalJs(self, js_code):
        """执行 JavaScript 代码的别名方法"""
        return self.run_js(js_code)


BaseSpider = Spider
