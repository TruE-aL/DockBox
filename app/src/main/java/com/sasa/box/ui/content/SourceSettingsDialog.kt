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
            val acc = runCatching { source.accountState() }.getOrNull()
            val list = runCatching { source.configFields() }.getOrDefault(emptyList())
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

@Composable
private fun AccountSection(
    account: SourceAccountState,
    busy: Boolean,
    username: String,
    onUsernameChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    cookieValues: Map<String, String>,
    onCookieChange: (String, String) -> Unit,
    onLogin: () -> Unit,
    onCookieLogin: () -> Unit,
    onLogout: () -> Unit,
    onWebLogin: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val status = when (account.loggedIn) {
                    true -> "已登录"
                    false -> "未登录"
                    null -> "登录状态未知"
                }
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (account.loggedIn == true) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.weight(1f),
                )
                if (account.loggedIn != false) {
                    TextButton(
                        enabled = !busy,
                        onClick = onLogout,
                    ) { Text("退出登录") }
                }
            }

            if (SourceLoginMethod.PASSWORD in account.methods) {
                OutlinedTextField(
                    value = username,
                    onValueChange = onUsernameChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("账号 / 用户名") },
                    singleLine = true,
                    enabled = !busy,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("密码") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                )
                Button(
                    onClick = onLogin,
                    enabled = !busy && username.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "登录中…" else "登录") }
            }

            if (SourceLoginMethod.COOKIES in account.methods && account.cookieFields.isNotEmpty()) {
                if (SourceLoginMethod.PASSWORD in account.methods) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                account.cookieFields.forEach { fieldName ->
                    OutlinedTextField(
                        value = cookieValues[fieldName].orEmpty(),
                        onValueChange = { onCookieChange(fieldName, it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(fieldName) },
                        singleLine = true,
                        enabled = !busy,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
                Button(
                    onClick = onCookieLogin,
                    enabled = !busy && account.cookieFields.any { !cookieValues[it].isNullOrBlank() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "验证中…" else "验证 Cookie 并登录") }
            }

            if (SourceLoginMethod.WEBVIEW in account.methods && !account.webLoginUrl.isNullOrBlank()) {
                TextButton(
                    onClick = onWebLogin,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("网页登录（自动同步 Cookie）") }
            }

            account.registerUrl?.takeIf { it.isNotBlank() }?.let { url ->
                TextButton(
                    onClick = { onOpenUrl(url) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("注册账号") }
            }
        }
    }
}

@Composable
private fun ConfigFieldRow(
    field: SourceField,
    saving: Boolean,
    onSave: (String) -> Unit,
) {
    var text by remember(field.key, field.value) { mutableStateOf(field.value) }
    var showOptions by remember(field.key) { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (field.type) {
                SourceFieldType.SWITCH -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = field.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            field.summary?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Switch(
                            checked = field.value == "true",
                            onCheckedChange = { checked ->
                                if (!saving && field.enabled) onSave(checked.toString())
                            },
                            enabled = field.enabled && !saving,
                        )
                    }
                }
                SourceFieldType.SELECT -> {
                    val currentLabel = field.options
                        .firstOrNull { it.value == field.value }?.label
                        ?: field.value.ifBlank { "未选择" }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = field.enabled && !saving) {
                                showOptions = true
                            },
                    ) {
                        Text(
                            text = field.title,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = currentLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (saving) "保存中…" else "点击切换",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        field.summary?.takeIf { it.isNotBlank() }?.let {
                            Text(
                                text = it,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (showOptions) {
                        AlertDialog(
                            onDismissRequest = { showOptions = false },
                            title = { Text(field.title) },
                            text = {
                                LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                                    items(field.options, key = { it.value }) { option ->
                                        TextButton(
                                            onClick = {
                                                showOptions = false
                                                if (option.value != field.value) onSave(option.value)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = option.label,
                                                color = if (option.value == field.value) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = { showOptions = false }) { Text("取消") }
                            },
                        )
                    }
                }
                SourceFieldType.TEXT, SourceFieldType.PASSWORD, SourceFieldType.MULTILINE -> {
                    val summaryText = field.summary?.takeIf { it.isNotBlank() }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(field.title) },
                        supportingText = if (summaryText != null) {
                            { Text(summaryText, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        } else {
                            null
                        },
                        singleLine = field.type != SourceFieldType.MULTILINE,
                        minLines = if (field.type == SourceFieldType.MULTILINE) 2 else 1,
                        enabled = field.enabled && !saving,
                        visualTransformation = if (field.type == SourceFieldType.PASSWORD) {
                            PasswordVisualTransformation()
                        } else {
                            VisualTransformation.None
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            enabled = !saving && field.enabled && text != field.value,
                            onClick = { onSave(text) },
                        ) { Text(if (saving) "保存中…" else "保存") }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebLoginDialog(
    source: ContentSource,
    initialUrl: String,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var completed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun showToast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val finishLogin: (String) -> Unit = { url ->
        if (!completed && !busy) {
            busy = true
            scope.launch {
                val cookieManager = CookieManager.getInstance()
                val cookieHeader = cookieManager.getCookie(url).orEmpty()
                val cookies = cookieHeader.split(';').mapNotNull { part ->
                    val index = part.indexOf('=')
                    if (index <= 0) {
                        null
                    } else {
                        part.substring(0, index).trim() to part.substring(index + 1).trim()
                    }
                }
                val view = webViewRef
                val localStorage = if (view == null) {
                    emptyMap()
                } else {
                    withTimeoutOrNull(1500) { readWebLocalStorage(view) }.orEmpty()
                }
                val result = withContext(Dispatchers.IO) {
                    runCatching { source.completeWebLogin(url, cookies, localStorage) }
                        .getOrNull()
                }
                busy = false
                if (result == null) {
                    showToast("该源不支持网页登录")
                } else if (result.isSuccess) {
                    completed = true
                    showToast(result.getOrNull() ?: "登录成功")
                    onSuccess()
                } else {
                    showToast(
                        "同步登录状态失败：${result.exceptionOrNull()?.message ?: "未知错误"}",
                    )
                }
            }
        }
    }

    val checkLogin: (String, String) -> Unit = { url, title ->
        if (!completed && !busy) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { source.checkWebLogin(url, title) }.getOrDefault(false)
                }
                if (ok) finishLogin(url)
            }
        }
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
                    IconButton(onClick = onDismiss, enabled = !busy) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "网页登录",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = source.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                    TextButton(
                        enabled = !busy && !completed,
                        onClick = { finishLogin(currentUrl) },
                    ) { Text("完成") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    factory = { viewContext ->
                        WebView(viewContext).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.loadWithOverviewMode = true
                            settings.useWideViewPort = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val target = url ?: return
                                    currentUrl = target
                                    checkLogin(target, view?.title.orEmpty())
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    super.onReceivedTitle(view, title)
                                    val target = view?.url ?: currentUrl
                                    checkLogin(target, title.orEmpty())
                                }
                            }
                            webViewRef = this
                            loadUrl(initialUrl)
                        }
                    },
                )
            }
        }
    }
}

private suspend fun readWebLocalStorage(webView: WebView): Map<String, String> =
    suspendCancellableCoroutine { continuation ->
        val script = """
            (function() {
                try {
                    var out = {};
                    for (var i = 0; i < window.localStorage.length; i++) {
                        var key = window.localStorage.key(i);
                        if (key != null) out[key] = window.localStorage.getItem(key);
                    }
                    return JSON.stringify(out);
                } catch (e) {
                    return '{}';
                }
            })()
        """.trimIndent()
        webView.evaluateJavascript(script) { raw ->
            if (continuation.isActive) {
                continuation.resume(parseLocalStorageJson(raw))
            }
        }
    }

private fun parseLocalStorageJson(raw: String?): Map<String, String> {
    if (raw.isNullOrBlank() || raw == "null") return emptyMap()
    return runCatching {
        val unquoted = (JSONTokener(raw).nextValue() as? String) ?: raw
        val obj = JSONObject(unquoted)
        val result = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            result[key] = obj.optString(key, "")
        }
        result
    }.getOrDefault(emptyMap())
}
