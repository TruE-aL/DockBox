package com.sasa.box.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sasa.box.BuildConfig
import com.sasa.box.R
import com.sasa.box.backup.BackupArchive
import com.sasa.box.backup.BackupImportMode
import com.sasa.box.backup.BackupManager
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.EncryptionHealth
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmDensity
import com.sasa.box.ui.calm.CalmDialog
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSeed
import com.sasa.box.ui.calm.CalmSegmented
import com.sasa.box.ui.calm.CalmSettingSwitch
import com.sasa.box.ui.calm.CalmSettingsGroup
import com.sasa.box.ui.calm.CalmSurface
import com.sasa.box.ui.calm.CalmTextField
import com.sasa.box.ui.calm.CalmTone
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun SeedSwatch(
    seed: CalmSeed,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(CalmShapesDialog)
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(seed.swatch)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Calm.colors.text else Calm.colors.borderStrong,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Text("✓", color = Calm.colors.surface, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            text = stringResource(seedLabelRes(seed.key)),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) Calm.colors.accent else Calm.colors.text3,
        )
    }
}

private fun seedLabelRes(key: String): Int = when (key) {
    "sky" -> R.string.theme_seed_sky
    "mint" -> R.string.theme_seed_mint
    "coral" -> R.string.theme_seed_coral
    "tangerine" -> R.string.theme_seed_tangerine
    "iris" -> R.string.theme_seed_iris
    "sakura" -> R.string.theme_seed_sakura
    else -> R.string.theme_seed_title
}

@Composable
internal fun HostRow(
    host: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondLabel: String? = null,
    onSecond: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = host,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = Calm.colors.text,
            modifier = Modifier.weight(1f),
        )
        if (secondLabel != null && onSecond != null) {
            CalmButton(
                text = secondLabel,
                onClick = onSecond,
                variant = CalmButtonVariant.Ghost,
            )
        }
        CalmButton(
            text = actionLabel,
            onClick = onAction,
            variant = CalmButtonVariant.Tonal,
        )
    }
}

@Composable
internal fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    CalmSettingSwitch(title, subtitle, checked, onCheckedChange)
}
