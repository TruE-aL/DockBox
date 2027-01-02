package com.sasa.box.ui

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * 全局轻提示出口（对应 Venera message.dart 的 Snackbar 行为）。
 * 由 SasaBoxApp 提供，写入 AppViewModel.notice 后由全局 SnackbarHost 展示；
 * 未提供时退化为无操作，避免对话框/独立预览环境引入 Toast。
 */
internal val LocalUiNotice = staticCompositionLocalOf<(String) -> Unit> { {} }
