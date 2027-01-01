package eu.kanade.tachiyomi.network

/**
 * Mihon 网络异常兼容类型。源在解析响应时可能 `throw HttpException(code)`。
 */
class HttpException(val code: Int) : Exception("HTTP error $code")
