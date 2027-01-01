package com.sasa.box.ui.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.source.SourceAccountState
import com.sasa.box.kernel.source.SourceField
import com.sasa.box.kernel.source.SourceFieldType
import com.sasa.box.kernel.source.SourceLoginMethod

@Composable
internal fun AccountSection(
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
                if (account.loggedIn == true) {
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
internal fun ConfigFieldRow(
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
