package com.kharcha.app.ui.ios

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kharcha.app.ui.theme.LocalIos

/*
 * iPhone-style building blocks. Several keep the names and parameters of the Material widgets they replace
 * (Button, OutlinedButton, Switch, AlertDialog, OutlinedTextField, FilterChip), so a screen switches to the
 * iOS look by importing these instead.
 */

private val ButtonShape = RoundedCornerShape(12.dp)

/** Filled button (iOS "filled" style): tint background, white bold label, 50 dp tall. */
@Composable
fun Button(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit,
) = androidx.compose.material3.Button(
    onClick, modifier.defaultMinSize(minHeight = 50.dp), enabled, ButtonShape, colors,
    elevation = null, contentPadding = contentPadding,
) { ProvideWeight(content) }

/** Secondary button (iOS "tinted" style): light tint background, tint label. Replaces Material's outlined button. */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors? = null,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val tint = MaterialTheme.colorScheme.primary
    androidx.compose.material3.Button(
        onClick, modifier.defaultMinSize(minHeight = 50.dp), enabled, ButtonShape,
        colors ?: ButtonDefaults.buttonColors(
            containerColor = tint.copy(alpha = if (LocalIos.current.dark) 0.22f else 0.12f), contentColor = tint,
            disabledContainerColor = LocalIos.current.fill, disabledContentColor = LocalIos.current.tertiaryLabel,
        ),
        elevation = null, contentPadding = contentPadding,
    ) { ProvideWeight(content) }
}

@Composable
private fun RowScope.ProvideWeight(content: @Composable RowScope.() -> Unit) {
    CompositionLocalProvider(
        androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    ) { content() }
}

/** iOS switch: green when on, white knob with a soft shadow. */
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val ios = LocalIos.current
    val track by animateColorAsState(if (checked) ios.switchOn else ios.fill.copy(alpha = if (ios.dark) 0.32f else 0.16f), label = "track")
    val x by animateDpAsState(if (checked) 22.dp else 2.dp, spring(dampingRatio = 0.75f, stiffness = 700f), label = "knob")
    Box(
        modifier
            .size(51.dp, 31.dp)
            .clip(CircleShape)
            .background(if (ios.dark || checked) track else Color(0xFFE9E9EA))
            .then(
                if (onCheckedChange != null) Modifier.toggleable(
                    value = checked, enabled = enabled, role = Role.Switch,
                    interactionSource = remember { MutableInteractionSource() }, indication = null,
                    onValueChange = onCheckedChange,
                ) else Modifier
            ),
    ) {
        Box(
            Modifier.offset(x = x, y = 2.dp).size(27.dp)
                .shadow(2.dp, CircleShape).clip(CircleShape).background(Color.White)
        )
    }
}

/** iOS alert: centred title, content, and full-width buttons separated by hairlines. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
) {
    val ios = LocalIos.current
    Dialog(onDismissRequest, DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(
                modifier.fillMaxWidth(0.86f).widthIn(max = 420.dp).heightIn(max = maxHeight * 0.9f),
                shape = RoundedCornerShape(14.dp),
                color = if (ios.dark) Color(0xFF2C2C2E) else Color(0xFFF7F7F7),
            ) {
                CompositionLocalProvider(com.kharcha.app.ui.theme.LocalOnCell provides true) { Column {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 16.dp).weight(1f, fill = false)) {
                        title?.let {
                            CompositionLocalProvider(
                                androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                            ) { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { it() } }
                            Spacer(Modifier.height(6.dp))
                        }
                        text?.let {
                            CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp)) {
                                Box(Modifier.fillMaxWidth()) { it() }
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = ios.separator)
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).heightIn(min = 46.dp)) {
                        if (dismissButton != null) {
                            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { dismissButton() }
                            VerticalDivider(thickness = 0.5.dp, color = ios.separator)
                        }
                        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                            CompositionLocalProvider(
                                androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            ) { confirmButton() }
                        }
                    }
                } }
            }
        }
    }
}

/** Grey rounded text field (iOS form style). Same parameters as Material's outlined field. */
@Composable
fun OutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
) {
    val ios = LocalIos.current
    // White field on the grey background; grey field inside a white card or alert, as in iOS forms.
    val onCell = com.kharcha.app.ui.theme.LocalOnCell.current
    val fill = if (!onCell) ios.cell else if (ios.dark) Color(0xFF2C2C2E) else Color(0xFFEFEFF4)
    TextField(
        value, onValueChange, modifier, enabled, readOnly, textStyle, label, placeholder, leadingIcon, trailingIcon,
        prefix, suffix, supportingText, isError, visualTransformation, keyboardOptions, keyboardActions, singleLine,
        maxLines, minLines,
        shape = RoundedCornerShape(10.dp),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = fill, unfocusedContainerColor = fill, disabledContainerColor = fill, errorContainerColor = fill,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
            focusedLabelColor = MaterialTheme.colorScheme.primary, unfocusedLabelColor = ios.secondaryLabel,
        ),
    )
}

/** Capsule chip: tint fill when selected, grey fill otherwise. Same core parameters as Material's FilterChip. */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") colors: SelectableChipColors? = null,
) {
    val ios = LocalIos.current
    val bg = if (selected) MaterialTheme.colorScheme.primary else ios.fill
    val fg = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
    Row(
        modifier.height(34.dp).clip(CircleShape).background(bg).clickable(enabled = enabled, onClick = onClick)
            .padding(start = if (leadingIcon != null) 6.dp else 14.dp, end = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) { leadingIcon(); Spacer(Modifier.width(6.dp)) }
        CompositionLocalProvider(
            LocalContentColor provides fg,
            androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium, color = fg),
        ) { label() }
    }
}

/** iOS segmented control: grey track, white sliding "pill" for the selected option. */
@Composable
fun SegmentedControl(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable (Int) -> Unit)? = null,
) {
    val ios = LocalIos.current
    BoxWithConstraints(modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(9.dp)).background(ios.fill).padding(2.dp)) {
        val w = maxWidth / options.size.coerceAtLeast(1)
        val x by animateDpAsState(w * selected.coerceAtLeast(0), spring(dampingRatio = 0.85f, stiffness = 600f), label = "seg")
        if (selected >= 0) Box(
            Modifier.offset(x = x).width(w).fillMaxHeight()
                .shadow(if (ios.dark) 0.dp else 2.dp, RoundedCornerShape(7.dp))
                .clip(RoundedCornerShape(7.dp))
                .background(if (ios.dark) Color(0xFF636366) else Color.White)
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight()) {
            options.forEachIndexed { i, o ->
                Row(
                    Modifier.weight(1f).fillMaxHeight().clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                    ) { onSelect(i) },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    leading?.let { it(i); Spacer(Modifier.width(5.dp)) }
                    Text(
                        o, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 13.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/** A white rounded group of rows ("inset grouped" list). Put [ListRow]s inside; separators are added between them. */
@Composable
fun ListGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(com.kharcha.app.ui.theme.LocalOnCell provides true) {
        Column(modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalIos.current.cell), content = content)
    }
}

/** Settings-style row: coloured rounded-square icon, title, optional value, chevron. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconColor: Color = MaterialTheme.colorScheme.primary,
    subtitle: String? = null,
    value: String? = null,
    titleColor: Color = Color.Unspecified,
    chevron: Boolean = true,
    divider: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val ios = LocalIos.current
    Column(modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                SquareIcon(icon, iconColor, 30.dp)
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                val onSurface = MaterialTheme.colorScheme.onSurface
                Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor.takeOrElse { onSurface }, maxLines = 2)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ios.secondaryLabel, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
            value?.let {
                Spacer(Modifier.width(8.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = ios.secondaryLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
            }
            trailing?.let { Spacer(Modifier.width(8.dp)); it() }
            if (chevron && onClick != null && trailing == null) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = ios.tertiaryLabel)
            }
        }
        if (divider) Separator(start = if (icon != null) 60.dp else 16.dp)
    }
}

private fun Color.takeOrElse(block: () -> Color) = if (this == Color.Unspecified) block() else this

/** Hairline that starts at the row's text, like UITableView separators. */
@Composable
fun Separator(start: Dp = 16.dp) {
    HorizontalDivider(Modifier.padding(start = start), thickness = 0.5.dp, color = LocalIos.current.separator)
}

/** Settings-app icon: white glyph on a coloured rounded square. */
@Composable
fun SquareIcon(icon: ImageVector, color: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.23f)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.62f))
    }
}

/** Replaces Material's outlined card: a plain white (dark: #1C1C1E) rounded cell. */
@Composable
fun OutlinedCard(
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    CompositionLocalProvider(com.kharcha.app.ui.theme.LocalOnCell provides true) {
        Column(modifier.clip(RoundedCornerShape(12.dp)).background(LocalIos.current.cell), content = content)
    }
}

/** Shown in the navigation bar (see ScreenScaffold), so it is a plain tint icon button rather than a floating one. */
@Composable
fun FloatingActionButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.material3.IconButton(onClick, modifier) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.primary) {
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) { content() }
        }
    }
}
