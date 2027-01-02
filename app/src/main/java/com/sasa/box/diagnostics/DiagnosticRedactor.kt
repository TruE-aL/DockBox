package com.sasa.box.diagnostics

/**
 * 诊断日志脱敏。
 *
 * 规则覆盖：Authorization / Cookie / Set-Cookie 等请求头、token/password/secret 等键值、
 * Bearer 令牌、PEM 私钥块、URL 查询参数、本地路径中的用户名。
 * 业务代码仍应避免主动记录 HTTP body、书签正文、Cookie 值或签名私钥。
 */
object DiagnosticRedactor {

    private data class Rule(val regex: Regex, val replacement: (MatchResult) -> String)

    private val rules: List<Rule> = listOf(
        Rule(
            Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"),
        ) { "-----BEGIN PRIVATE KEY----- <redacted> -----END PRIVATE KEY-----" },
        Rule(
            Regex(
                "(?i)\\b(Authorization|Proxy-Authorization|Cookie|Set-Cookie|X-Auth-Token|X-Api-Key)" +
                    "\\s*:\\s*([^\\r\\n]+)",
            ),
        ) { m -> "${m.groupValues[1]}: <redacted>" },
        Rule(
            Regex("(?i)\\b(access_token|refresh_token|id_token|token|password|passwd|pwd|secret|" +
                "client_secret|api_key|apikey|session|cookie|DOCKBOX_PLUGIN_SIGNING_KEY)" +
                "\\s*([:=])\\s*(\"[^\"]*\"|'[^']*'|[^\\s&;,\"'}\\]]+)"),
        ) { m -> "${m.groupValues[1]}${m.groupValues[2]}<redacted>" },
        Rule(Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+")) { "Bearer <redacted>" },
        Rule(Regex("(https?://[^\\s?#]+)\\?[^\\s#]+")) { m -> "${m.groupValues[1]}?<redacted>" },
        Rule(Regex("(/home/|/Users/)([^/\\s]+)")) { m -> "${m.groupValues[1]}<user>" },
        Rule(Regex("([A-Za-z]:\\\\Users\\\\)([^\\\\\\s]+)")) { m -> "${m.groupValues[1]}<user>" },
    )

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        var result = text
        rules.forEach { rule ->
            result = rule.regex.replace(result, rule.replacement)
        }
        return result
    }
}
