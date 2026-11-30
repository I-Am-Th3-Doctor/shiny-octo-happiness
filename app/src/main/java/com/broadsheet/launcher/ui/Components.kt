package com.broadsheet.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

@Composable
fun inkText(size: Int = 17, weight: FontWeight = FontWeight.Normal, color: Color? = null): TextStyle {
    val p = LocalPalette.current
    return TextStyle(fontFamily = Fonts.serif, fontSize = size.sp, fontWeight = weight, color = color ?: p.ink)
}

@Composable
fun labelText(size: Int = 13, color: Color? = null): TextStyle {
    val p = LocalPalette.current
    return TextStyle(fontFamily = Fonts.condensed, fontWeight = FontWeight.SemiBold, fontSize = size.sp,
        letterSpacing = 1.5.sp, color = color ?: p.ink)
}

/** A plain tap target with no ripple: paper doesn't glow. */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    this.clickable(enabled = enabled, interactionSource = MutableInteractionSource(), indication = null, onClick = onClick)

fun Modifier.rule(color: Color, top: Boolean = false, width: Dp = 1.dp) = drawBehind {
    val y = if (top) 0f else size.height - width.toPx() / 2
    drawLine(color, Offset(0f, y), Offset(size.width, y), width.toPx())
}

@Composable
fun SectionHeader(text: String) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 4.dp)) {
        BasicText(text.uppercase(), style = labelText(14, p.accent))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(2.dp).background(p.ink))
    }
}

@Composable
fun SettingRow(title: String, value: String? = null, subtitle: String? = null, enabled: Boolean = true, onClick: (() -> Unit)? = null) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .let { if (onClick != null) it.tap(enabled, onClick) else it }
            .rule(p.ink.copy(alpha = 0.25f))
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = inkText(17, color = if (enabled) p.ink else p.inkSoft))
            if (subtitle != null) BasicText(subtitle, style = inkText(13, color = p.inkSoft))
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            BasicText(value, style = labelText(14), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
        }
    }
}

@Composable
fun ToggleRow(title: String, checked: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).tap { onChange(!checked) }
            .rule(p.ink.copy(alpha = 0.25f)).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(title, style = inkText(17))
            if (subtitle != null) BasicText(subtitle, style = inkText(13, color = p.inkSoft))
        }
        Spacer(Modifier.width(12.dp))
        Toggle(checked)
    }
}

/** A printed switch: an ink outline with a solid block on the "on" side. */
@Composable
fun Toggle(checked: Boolean) {
    val p = LocalPalette.current
    Box(Modifier.size(46.dp, 24.dp).border(2.dp, p.ink, RectangleShape).padding(3.dp)) {
        Box(
            Modifier.size(18.dp).offset(x = if (checked) 22.dp else 0.dp)
                .background(if (checked) p.accent else p.ink.copy(alpha = 0.35f))
        )
    }
}

@Composable
fun InkButton(text: String, modifier: Modifier = Modifier, accent: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Box(
        modifier.border(2.dp, if (accent) p.accent else p.ink).tap(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text.uppercase(), style = labelText(14, if (accent) p.accent else p.ink), maxLines = 1)
    }
}

@Composable
fun InkTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    size: Int = 20,
    onDone: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        textStyle = inkText(size),
        cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(imeAction = if (onDone != null) ImeAction.Go else ImeAction.Done),
        keyboardActions = KeyboardActions(onGo = { onDone?.invoke() }, onDone = { onDone?.invoke() }),
        modifier = modifier.rule(p.ink, width = 2.dp).padding(vertical = 8.dp),
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) BasicText(placeholder, style = inkText(size, color = p.inkSoft))
                inner()
            }
        },
    )
}

/** A dialog printed on the same paper as the page. */
@Composable
fun PaperDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().background(p.paper).border(2.dp, p.ink)
                .padding(20.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            BasicText(title.uppercase(), style = labelText(16))
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(2.dp).background(p.ink))
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

/** One choice inside a [PaperDialog]. The selected one gets the accent rule. */
@Composable
fun ChoiceRow(text: String, selected: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).tap(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 4.dp, height = 22.dp).background(if (selected) p.accent else Color.Transparent))
        Spacer(Modifier.width(10.dp))
        BasicText(text, style = inkText(17, if (selected) FontWeight.SemiBold else FontWeight.Normal))
    }
}

@Composable
fun rememberNoRipple() = remember { MutableInteractionSource() }
