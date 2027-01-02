package com.sasa.box.ui.content

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sasa.box.kernel.source.ContentSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebLoginDialog(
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
                        .onFailure { if (it is CancellationException) throw it }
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
                    runCatching { source.checkWebLogin(url, title) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrDefault(false)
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
