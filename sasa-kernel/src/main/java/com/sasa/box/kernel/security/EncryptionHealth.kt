package com.sasa.box.kernel.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * 敏感数据加密健康状态：记录因加密失败而降级明文落盘的文件，供设置页展示并提供重试入口。
 *
 * 降级明文是为了避免丢失 Cookie / 登录态 / 源配置；但降级不能无声无息。
 */
object EncryptionHealth {

    data class Issue(
        val filePath: String,
        val fileName: String,
        val reason: String,
    )

    private val issues = LinkedHashMap<String, Issue>()
    private val retryActions = HashMap<String, () -> Boolean>()
    private val _issuesFlow = MutableStateFlow<List<Issue>>(emptyList())
    val issuesFlow: StateFlow<List<Issue>> = _issuesFlow.asStateFlow()

    @Synchronized
    fun recordFallback(file: File, reason: String, retry: () -> Boolean) {
        val key = file.absolutePath
        issues[key] = Issue(filePath = key, fileName = file.name, reason = reason)
        retryActions[key] = retry
        publish()
    }

    @Synchronized
    fun clear(file: File) {
        val key = file.absolutePath
        val changed = issues.remove(key) != null || retryActions.remove(key) != null
        if (changed) publish()
    }

    @Synchronized
    fun snapshot(): List<Issue> = issues.values.toList()

    /** 重试所有降级文件；返回仍未成功的列表。 */
    @Synchronized
    fun retryAll(): List<Issue> {
        val keys = retryActions.keys.toList()
        keys.forEach { key ->
            runCatching { retryActions[key]?.invoke() }
        }
        publish()
        return issues.values.toList()
    }

    private fun publish() {
        _issuesFlow.value = issues.values.toList()
    }
}
