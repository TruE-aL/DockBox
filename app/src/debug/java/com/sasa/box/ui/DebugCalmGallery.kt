package com.sasa.box.ui

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.Dialog
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmGalleryScreen

/** Debug-only whole-scene design system gallery; release variant compiles a no-op stub. */
@Composable
internal fun DebugCalmGalleryDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(color = Calm.colors.bg) {
            CalmGalleryScreen()
        }
    }
}
