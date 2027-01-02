package com.sasa.box.ui.calm

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class CalmTone { Accent, Success, Warning, Danger, Neutral }

enum class CalmButtonVariant { Primary, Tonal, Secondary, Ghost, Danger }

@Composable
private fun pressScale(interactionSource: MutableInteractionSource): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) CalmMotion.PRESS_SCALE else 1f,
        animationSpec = tween(CalmMotion.FAST_MS),
        label = "calmPressScale",
    )
    return scale
}

@Composable
fun CalmSurface(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = CalmShapes.card,
    color: Color = Calm.colors.surface,
    border: Boolean = true,
    shadow: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val colors = Calm.colors
    val interaction = remember { MutableInteractionSource() }
    val scale = if (onClick != null) pressScale(interaction) else 1f
    val base = modifier
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(
            if (shadow) {
                Modifier.shadow(
                    elevation = if (colors.isDark) 1.dp else 3.dp,
                    shape = shape,
                    ambientColor = colors.shadowColor,
                    spotColor = colors.shadowColor,
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(color)
        .then(if (border) Modifier.border(1.dp, colors.border, shape) else Modifier)
        .then(
            if (onClick != null) {
                Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                )
            } else {
                Modifier
            },
        )
    Box(base, content = content)
}

@Composable
fun CalmCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    color: Color = Calm.colors.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    CalmSurface(modifier = modifier.fillMaxWidth(), color = color, onClick = onClick) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
fun CalmSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    countText: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    accentColor: Color? = null,
) {
    val colors = Calm.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(17.dp)
                .clip(CircleShape)
                .background(accentColor ?: colors.accent),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!countText.isNullOrBlank()) {
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall,
                color = colors.text3,
                fontFamily = FontFamily.Monospace,
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.width(8.dp))
            CalmButton(
                text = actionLabel,
                onClick = onAction,
                variant = CalmButtonVariant.Ghost,
                modifier = Modifier.height(32.dp),
            )
        }
    }
}

@Composable
fun CalmButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: CalmButtonVariant = CalmButtonVariant.Secondary,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = Calm.colors
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    val container = when (variant) {
        CalmButtonVariant.Primary -> colors.accent
        CalmButtonVariant.Tonal -> colors.accentSoft
        CalmButtonVariant.Secondary -> colors.surface
        CalmButtonVariant.Ghost -> Color.Transparent
        CalmButtonVariant.Danger -> colors.danger
    }
    val contentColor = when (variant) {
        CalmButtonVariant.Primary -> colors.accentFg
        CalmButtonVariant.Tonal -> colors.accent
        CalmButtonVariant.Secondary -> colors.text
        CalmButtonVariant.Ghost -> colors.text2
        CalmButtonVariant.Danger -> colors.onDanger
    }
    val alpha = if (enabled) 1f else 0.45f
    val border = when (variant) {
        CalmButtonVariant.Secondary -> BorderStroke(1.dp, colors.borderStrong)
        CalmButtonVariant.Tonal -> BorderStroke(1.dp, colors.accentBorder)
        else -> null
    }
    Row(
        modifier = modifier
            .height(Calm.metrics.buttonHeight)
            .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
            .clip(CalmShapes.button)
            .background(container)
            .then(if (border != null) Modifier.border(border, CalmShapes.button) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = contentColor,
            )
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun CalmIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
) {
    val colors = Calm.colors
    val interaction = remember { MutableInteractionSource() }
    val scale = pressScale(interaction)
    Box(
        modifier = modifier
            .size(Calm.metrics.iconButtonSize)
            .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else 0.4f }
            .clip(CircleShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint ?: colors.text2,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
fun CalmChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val colors = Calm.colors
    val bg by animateColorAsState(
        if (selected) colors.accentSoft else colors.surface2,
        animationSpec = tween(CalmMotion.FAST_MS),
        label = "calmChipBg",
    )
    val fg = if (selected) colors.accent else colors.text2
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(Calm.metrics.chipHeight)
                .clip(CircleShape)
                .background(bg)
                .border(1.dp, if (selected) colors.accentBorder else colors.border, CircleShape)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun CalmTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: ImageVector? = null,
) {
    val colors = Calm.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it, color = colors.text3) } },
        singleLine = singleLine,
        enabled = enabled,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        leadingIcon = leadingIcon?.let { { Icon(it, contentDescription = null, tint = colors.text3) } },
        shape = CalmShapes.input,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.borderStrong,
            focusedContainerColor = colors.surface2,
            unfocusedContainerColor = colors.surface2,
            disabledContainerColor = colors.surface2,
            focusedTextColor = colors.text,
            unfocusedTextColor = colors.text,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.text2,
            cursorColor = colors.accent,
        ),
    )
}

@Composable
fun CalmSearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "Search",
    onSearch: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    CalmTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        placeholder = placeholder,
        singleLine = true,
        enabled = enabled,
        leadingIcon = Icons.Default.Search,
        keyboardOptions = KeyboardOptions.Default.copy(
            imeAction = androidx.compose.ui.text.input.ImeAction.Search,
        ),
        keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
    )
}

@Composable
fun CalmSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = Calm.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = colors.accentFg,
            checkedTrackColor = colors.accent,
            uncheckedThumbColor = colors.surface,
            uncheckedTrackColor = colors.surface2,
            uncheckedBorderColor = colors.borderStrong,
        ),
    )
}

@Composable
fun CalmSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
) {
    Slider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        valueRange = valueRange,
        colors = SliderDefaults.colors(
            thumbColor = Calm.colors.accent,
            activeTrackColor = Calm.colors.accent,
            inactiveTrackColor = Calm.colors.surface2,
        ),
    )
}

@Composable
fun CalmSegmented(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Calm.colors
    Row(
        modifier = modifier
            .clip(CalmShapes.button)
            .background(colors.surface2)
            .border(1.dp, colors.border, CalmShapes.button)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { (key, label) ->
            val selected = key == selectedKey
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (selected) colors.surface else Color.Transparent)
                    .then(if (selected) Modifier.border(1.dp, colors.border, RoundedCornerShape(9.dp)) else Modifier)
                    .clickable(role = Role.Tab) { onSelect(key) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) colors.text else colors.text2,
                )
            }
        }
    }
}

@Composable
fun CalmBadge(
    text: String,
    modifier: Modifier = Modifier,
    tone: CalmTone = CalmTone.Neutral,
) {
    val colors = Calm.colors
    val (bg, fg) = when (tone) {
        CalmTone.Accent -> colors.accentSoft to colors.accent
        CalmTone.Success -> colors.successSoft to colors.success
        CalmTone.Warning -> colors.warningSoft to colors.warning
        CalmTone.Danger -> colors.dangerSoft to colors.danger
        CalmTone.Neutral -> colors.surface2 to colors.text2
    }
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
fun CalmTag(text: String, modifier: Modifier = Modifier, tone: CalmTone = CalmTone.Neutral) =
    CalmBadge(text = text, modifier = modifier, tone = tone)

@Composable
fun CalmListItem(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    meta: String? = null,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = Calm.colors
    val padding = Calm.metrics.rowVPadding
    val base = modifier
        .fillMaxWidth()
        .defaultMinSize(minHeight = 48.dp)
        .then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        )
        .padding(vertical = padding)
    Row(base, verticalAlignment = Alignment.CenterVertically) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.text2,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!meta.isNullOrBlank()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.text3,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
fun CalmSettingsGroup(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            CalmSectionHeader(title = title)
        }
        CalmCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            content()
        }
    }
}

@Composable
fun CalmDivider(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(Calm.colors.border),
    )
}

@Composable
fun CalmSettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Calm.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .padding(vertical = Calm.metrics.rowVPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = colors.text)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.text2)
        }
        Spacer(Modifier.width(12.dp))
        CalmSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
fun CalmReorderButtons(
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    moveUpLabel: String = "Move up",
    moveDownLabel: String = "Move down",
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CalmIconButton(
            icon = Icons.Default.KeyboardArrowUp,
            contentDescription = moveUpLabel,
            onClick = onMoveUp,
            enabled = canMoveUp,
        )
        CalmIconButton(
            icon = Icons.Default.KeyboardArrowDown,
            contentDescription = moveDownLabel,
            onClick = onMoveDown,
            enabled = canMoveDown,
        )
    }
}

@Composable
fun CalmCheckRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = Calm.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(if (checked) colors.accent else colors.surface2)
                .border(1.dp, if (checked) colors.accent else colors.borderStrong, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(Icons.Default.Check, contentDescription = null, tint = colors.accentFg, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = colors.text)
    }
}

@Composable
fun CalmStat(value: String, label: String, modifier: Modifier = Modifier, tone: CalmTone = CalmTone.Accent) {
    val colors = Calm.colors
    val fg = when (tone) {
        CalmTone.Accent -> colors.accent
        CalmTone.Success -> colors.success
        CalmTone.Warning -> colors.warning
        CalmTone.Danger -> colors.danger
        CalmTone.Neutral -> colors.text2
    }
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = fg, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.text3)
    }
}

@Composable
fun CalmHorizontalScrollRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
fun CalmTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color? = null) {
    val colors = Calm.colors
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .clip(CalmShapes.button)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) (color ?: colors.accent) else colors.text3.copy(alpha = 0.5f),
            maxLines = 1,
        )
    }
}

@Composable
fun CalmSpacer(height: Dp = 12.dp) = Spacer(Modifier.height(height))

@Composable
fun CalmAvatar(icon: ImageVector, modifier: Modifier = Modifier, tone: CalmTone = CalmTone.Accent) {
    val colors = Calm.colors
    val (bg, fg) = when (tone) {
        CalmTone.Accent -> colors.accentSoft to colors.accent
        CalmTone.Success -> colors.successSoft to colors.success
        CalmTone.Warning -> colors.warningSoft to colors.warning
        CalmTone.Danger -> colors.dangerSoft to colors.danger
        CalmTone.Neutral -> colors.surface2 to colors.text2
    }
    Box(
        modifier = modifier.size(40.dp).clip(CalmShapes.button).background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun CalmInlineMessage(text: String, modifier: Modifier = Modifier, tone: CalmTone = CalmTone.Neutral) {
    val colors = Calm.colors
    val fg = when (tone) {
        CalmTone.Accent -> colors.accent
        CalmTone.Success -> colors.success
        CalmTone.Warning -> colors.warning
        CalmTone.Danger -> colors.danger
        CalmTone.Neutral -> colors.text2
    }
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = fg, modifier = modifier)
}

@Composable
fun CalmMinHeightBox(modifier: Modifier = Modifier, minHeight: Dp = 48.dp, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.defaultMinSize(minHeight = minHeight), content = content)
}
