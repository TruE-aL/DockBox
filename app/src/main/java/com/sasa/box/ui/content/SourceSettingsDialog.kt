package com.sasa.box.ui.content

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceAccountState
import com.sasa.box.kernel.source.SourceField
import com.sasa.box.kernel.source.SourceFieldType
import com.sasa.box.kernel.source.SourceLoginMethod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * 通用「源设置 / 登录」界面。
 *
 * 不依赖具体源引擎：
 * - 设置项来自 [ContentSource.configFields]
 * - 登录方式来自 [ContentSource.accountState]（密码 / Cookie / 网页登录）
 * - Mihon 的 ConfigurableSource 偏好、Venera 的 settings 与 account 都走同一套 UI
 */
@Composable
fun SourceSettingsDialog(
    source: ContentSource,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loading by remember { mutableStateOf(true) }
    var fields by remember { mutableStateOf<List<SourceField>>(emptyList()) }
    var account by remember { mutableStateOf<SourceAccountState?>(null) }
    var reload by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var savingKey by remember { mutableStateOf<String?>(null) }
    var webLoginUrl by remember { mutableStateOf<String?>(null) }

    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var cookieValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }

    LaunchedEffect(source.id, reload) {
        loading = true
        val (loadedAccount, loadedFields) = withContext(Dispatchers.IO) {
            val acc = runCatching { source.accountState() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrNull()
            val list = runCatching { source.configFields() }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptyList())
            acc to list
        }
        account = loadedAccount
        fields = loadedFields
        loadedAccount?.username?.let { if (username.isBlank()) username = it }
        loading = false
    }

    fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = source.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "源设置与登录 · ${source.meta.engine}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                if (loading && fields.isEmpty() && account == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .navigationBarsPadding(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        account?.let { state ->
                            item(key = "__account_header") {
                                Text(
                                    text = "账号与登录",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            item(key = "__account_card") {
                                AccountSection(
                                    account = state,
                                    busy = busy,
                                    username = username,
                                    onUsernameChange = { username = it },
                                    password = password,
                                    onPasswordChange = { password = it },
                                    cookieValues = cookieValues,
                                    onCookieChange = { key, value ->
                                        cookieValues = cookieValues + (key to value)
                                    },
                                    onLogin = {
                                        if (!busy) {
                                            busy = true
                                            scope.launch {
                                                val result = withContext(Dispatchers.IO) {
                                                    source.login(username.trim(), password)
                                                }
                                                busy = false
                                                if (result == null) {
                                                    showToast("该源不支持账号密码登录")
                                                } else if (result.isSuccess) {
                                                    password = ""
                                                    showToast(result.getOrNull() ?: "登录成功")
                                                    reload += 1
                                                } else {
                                                    showToast(
                                                        "登录失败：${result.exceptionOrNull()?.message ?: "未知错误"}",
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onCookieLogin = {
                                        if (!busy) {
                                            busy = true
                                            scope.launch {
                                                val result = withContext(Dispatchers.IO) {
                                                    source.loginWithCookies(cookieValues)
                                                }
                                                busy = false
                                                if (result == null) {
                                                    showToast("该源不支持 Cookie 登录")
                                                } else if (result.isSuccess) {
                                                    showToast(result.getOrNull() ?: "登录成功")
                                                    reload += 1
                                                } else {
                                                    showToast(
                                                        "登录失败：${result.exceptionOrNull()?.message ?: "Cookie 无效"}",
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onLogout = {
                                        if (!busy) {
                                            busy = true
                                            scope.launch {
                                                val result = withContext(Dispatchers.IO) {
                                                    source.logout()
                                                }
                                                busy = false
                                                if (result?.isSuccess == true) {
                                                    showToast("已退出登录")
                                                } else if (result == null) {
                                                    showToast("该源不支持退出登录")
                                                } else {
                                                    showToast(
                                                        "退出失败：${result?.exceptionOrNull()?.message ?: "未知错误"}",
                                                    )
                                                }
                                                reload += 1
                                            }
                                        }
                                    },
                                    onWebLogin = {
                                        val url = state.webLoginUrl
                                        if (url.isNullOrBlank()) {
                                            showToast("该源没有提供网页登录地址")
                                        } else {
                                            webLoginUrl = url
                                        }
                                    },
                                    onOpenUrl = { url ->
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }.onFailure { showToast("无法打开链接：$url") }
                                    },
                                )
                            }
                        }

                        if (fields.isNotEmpty()) {
                            item(key = "__settings_header") {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "源设置",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            fields.forEachIndexed { index, field ->
                                val previousGroup = fields.getOrNull(index - 1)?.group
                                if (!field.group.isNullOrBlank() && field.group != previousGroup) {
                                    item(key = "__group_${field.group}_$index") {
                                        Text(
                                            text = field.group.orEmpty(),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                item(key = "field_${field.key}") {
                                    ConfigFieldRow(
                                        field = field,
                                        saving = savingKey == field.key,
                                        onSave = { value ->
                                            if (savingKey == null) {
                                                savingKey = field.key
                                                scope.launch {
                                                    val ok = withContext(Dispatchers.IO) {
                                                        runCatching {
                                                            source.saveConfigField(field.key, value)
                                                        }.onFailure {
                                                            if (it is CancellationException) throw it
                                                        }.getOrDefault(false)
                                                    }
                                                    savingKey = null
                                                    if (ok) {
                                                        reload += 1
                                                    } else {
                                                        showToast("保存失败：${field.title}")
                                                    }
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (account == null && fields.isEmpty()) {
                            item(key = "__empty") {
                                Text(
                                    text = "这个源没有可配置的设置项或登录入口",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    webLoginUrl?.let { url ->
        WebLoginDialog(
            source = source,
            initialUrl = url,
            onDismiss = { webLoginUrl = null },
            onSuccess = {
                webLoginUrl = null
                reload += 1
            },
        )
    }
}
