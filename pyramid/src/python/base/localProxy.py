# -*- coding: utf-8 -*-
"""
本地代理模块
用于获取本地代理服务器的 URL 和端口

本文件由归零box（com.example.peekpro v1.5.8）的 base/localProxy.pyc 逆向还原而成。

与 AVBox 旧版的差异（关键）：
    AVBox 依赖 com.github.catvod.Proxy（Kotlin/Java 侧实现）
    归零box 是纯 Python 自持实现，端口由 Android 端通过 set_port() 注入
    → 这样 Python 层不再依赖 catvod 的 Java 桥，可独立运行
"""

_proxy_port = 9978


def set_port(port):
    """设置代理端口（由 Android 端调用）"""
    global _proxy_port
    _proxy_port = port


def get_port():
    """获取代理端口"""
    return _proxy_port


class Proxy:
    """代理类，提供获取代理 URL 和端口的方法"""

    def getUrl(self, local=True):
        """获取代理 URL

        Args:
            local: 是否使用本地地址 (127.0.0.1)，否则使用设备 IP

        Returns:
            代理 URL，如 http://127.0.0.1:9978/proxy
        """
        host = '127.0.0.1' if local else self._get_device_ip()
        return f'http://{host}:{get_port()}/proxy'

    def getPort(self):
        """获取代理端口"""
        return get_port()

    def _get_device_ip(self):
        """获取设备 IP 地址"""
        try:
            import socket

            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            try:
                s.connect(('8.8.8.8', 80))
                ip = s.getsockname()[0]
            finally:
                s.close()
            return ip
        except Exception:
            return '127.0.0.1'


_proxy_instance = Proxy()


def getUrl(local=True):
    """获取代理 URL（全局函数）"""
    return _proxy_instance.getUrl(local)


def getPort():
    """获取代理端口（全局函数）"""
    return _proxy_instance.getPort()