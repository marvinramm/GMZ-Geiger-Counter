// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gmz.connect.R
import kotlin.math.roundToInt

/** A scrolling page with a title. Its content is never wider than is comfortable to read. */
@Composable
fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    maxWidth: Dp = 640.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sides = WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(sides),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PageHeader(title, onBack, actions, Modifier.widthIn(max = maxWidth))
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime).only(WindowInsetsSides.Bottom)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = maxWidth).fillMaxWidth().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
fun PageHeader(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).heightIn(min = 64.dp)
            .padding(start = if (onBack == null) 20.dp else 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.Back, stringResource(R.string.back)) }
            Spacer(Modifier.width(4.dp))
        }
        Text(
            title,
            style = if (onBack == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        actions()
    }
}

/** The standard container: calm surface, large radius. */
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
    padding: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    if (onClick == null) {
        Surface(modifier.fillMaxWidth(), shape = shape, color = color) { Column(Modifier.padding(padding), content = content) }
    } else {
        Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color) { Column(Modifier.padding(padding), content = content) }
    }
}

/** A panel with rows. Rows bring their own padding, so the whole width reacts to touch. */
@Composable
fun RowPanel(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) SectionTitle(title)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.padding(vertical = 6.dp), content = content)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 6.dp, top = 10.dp, bottom = 8.dp).semantics { heading() },
    )
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.bodyMedium) {
    Text(text, modifier, style = style, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun RowDivider() = HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

/** An icon on a tinted circle, as the start of a row or a panel. */
@Composable
fun Badge(icon: ImageVector, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondaryContainer, tint: Color = MaterialTheme.colorScheme.onSecondaryContainer, size: Dp = 42.dp) {
    Box(modifier.size(size).background(color, CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.52f), tint = tint)
    }
}

@Composable
fun Entry(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    trailing: @Composable (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            if (danger) Badge(icon, color = MaterialTheme.colorScheme.errorContainer, tint = MaterialTheme.colorScheme.onErrorContainer) else Badge(icon)
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        } else if (onClick != null) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Chevron, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun SwitchEntry(title: String, checked: Boolean, subtitle: String? = null, icon: ImageVector? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val haptics = LocalHapticFeedback.current
    Entry(
        title, subtitle = subtitle, icon = icon, enabled = enabled,
        modifier = Modifier.toggleable(checked, enabled = enabled, role = Role.Switch) {
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onChange(it)
        },
        trailing = { Switch(checked, onCheckedChange = null, enabled = enabled) },
    )
}

/** Shows the current value and opens a list to choose from. */
@Composable
fun <T> ChoiceEntry(title: String, value: T, options: List<Pair<T, String>>, subtitle: String? = null, leading: @Composable ((T) -> Unit)? = null, onChange: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val label = options.firstOrNull { it.first == value }?.second.orEmpty()
    Entry(title, subtitle = subtitle ?: label, onClick = { open = true }, trailing = leading?.let { { it(value) } })
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                for ((option, text) in options) {
                    Row(
                        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                            .selectable(option == value, role = Role.RadioButton) {
                                open = false
                                if (option != value) onChange(option)
                            }.heightIn(min = 52.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(option == value, onClick = null, Modifier.padding(horizontal = 8.dp))
                        Spacer(Modifier.width(8.dp))
                        if (leading != null) {
                            leading(option)
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The value is only sent when the finger is lifted. */
@Composable
fun SliderEntry(title: String, value: Int, range: IntRange, text: (Int) -> String, onChange: (Int) -> Unit) {
    var dragged by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(text(dragged.roundToInt()), style = MaterialTheme.typography.titleMedium.digits(), color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            dragged, onValueChange = { dragged = it }, valueRange = range.first.toFloat()..range.last.toFloat(),
            onValueChangeFinished = { if (dragged.roundToInt() != value) onChange(dragged.roundToInt()) },
        )
    }
}

/** Opens a dialog with a text field. [parse] returns null for values that are not allowed. */
@Composable
fun <T : Any> InputEntry(
    title: String,
    shown: String,
    initial: String,
    hint: String,
    parse: (String) -> T?,
    suffix: String? = null,
    keyboard: KeyboardType = KeyboardType.Number,
    onChange: (T) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Entry(title, subtitle = shown, onClick = { open = true })
    if (open) InputDialog(title, initial, hint, parse, suffix, keyboard, onDismiss = { open = false }) {
        open = false
        onChange(it)
    }
}

@Composable
fun <T : Any> InputDialog(
    title: String, initial: String, hint: String, parse: (String) -> T?, suffix: String? = null,
    keyboard: KeyboardType = KeyboardType.Number, onDismiss: () -> Unit, onDone: (T) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val parsed = parse(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text, onValueChange = { text = it }, singleLine = true, isError = parsed == null, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text(hint) }, suffix = suffix?.let { { Text(it) } }, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            )
        },
        confirmButton = { TextButton(onClick = { parsed?.let(onDone) }, enabled = parsed != null) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, danger: Boolean = false, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    onDismiss()
                    onConfirm()
                },
            ) { Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Two to four short options side by side. */
@Composable
fun <T> Segments(value: T, options: List<Pair<T, String>>, modifier: Modifier = Modifier, enabled: Boolean = true, onChange: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { index, (option, label) ->
            SegmentedButton(
                selected = option == value, onClick = { onChange(option) }, enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                // The fill already shows the selection, a check mark would squeeze long translations
                icon = {},
            ) { FitText(label) }
        }
    }
}

/** A single line that becomes smaller instead of being cut off. */
@Composable
fun FitText(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, min: Float = 9f) {
    BasicText(
        text, modifier, style = style.copy(color = if (style.color == Color.Unspecified) LocalContentColor.current else style.color), maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = min.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

/** Two values of a list, e.g. "Firmware  2.0.0". The value moves below a label that is too long. */
@Composable
fun Fact(label: String, value: String) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.padding(end = 16.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge.digits(), fontWeight = FontWeight.Medium)
    }
}
