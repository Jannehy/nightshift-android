package com.jannehy.nightshift.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.ParentDataModifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * iOS' forms: groups of rows on a card, a grey heading over them and a grey
 * note under them.
 */

private val GroupShape = RoundedCornerShape(26.dp)
private val RowPad = 20.dp

/** A group of rows, a hairline between each two of them. */
@Composable
fun Group(header: String? = null, footer: String? = null, modifier: Modifier = Modifier, rows: @Composable () -> Unit) {
    val palette = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(bottom = 22.dp)) {
        if (header != null) Text(header, Modifier.padding(start = RowPad, end = RowPad, bottom = 8.dp).semantics { heading() }, Type.headline, palette.secondary)
        // Filled by the layout, read by the drawing after it.
        val lines = remember { ArrayList<Offset>() }
        Layout(
            rows,
            Modifier.fillMaxWidth().clip(GroupShape).background(palette.card).drawWithContent {
                drawContent()
                val thick = 0.5.dp.toPx().coerceAtLeast(1f)
                lines.forEach { drawRect(palette.separator, Offset(it.x, it.y - thick / 2), Size(size.width - it.x - RowPad.toPx(), thick)) }
            },
        ) { measurables, constraints ->
            val placed = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
            lines.clear()
            var y = 0
            placed.forEachIndexed { i, row ->
                if (y > 0 && row.height > 0) lines += Offset(((measurables[i].parentData as? LineStart)?.from ?: RowPad).toPx(), y.toFloat())
                y += row.height
            }
            layout(constraints.maxWidth, y) { var at = 0; placed.forEach { it.place(0, at); at += it.height } }
        }
        if (footer != null) Text(footer, Modifier.padding(start = RowPad, end = RowPad, top = 8.dp), Type.footnote, palette.secondary)
    }
}

/** The line over this row begins only at its words. */
private data class LineStart(val from: Dp) : ParentDataModifier {
    override fun Density.modifyParentData(parentData: Any?) = this@LineStart
}

private fun Modifier.lineFrom(from: Dp): Modifier = this then LineStart(from)

/** A row's frame: 52 dp at least, grey while it is touched. */
@Composable
fun FormRow(modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: (() -> Unit)? = null, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val palette = LocalPalette.current
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    Row(
        modifier.then(if (icon != null) Modifier.lineFrom(58.dp) else Modifier).fillMaxWidth().heightIn(min = 52.dp)
            .background(if (pressed) palette.fill else androidx.compose.ui.graphics.Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(touch, null, enabled = enabled, role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = RowPad, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Symbol(icon, 26.dp, palette.accent)
        content()
    }
}

/** A name and what it stands at. */
@Composable
fun ValueRow(name: String, value: String, modifier: Modifier = Modifier) = FormRow(modifier) {
    Text(name)
    Text(value, Modifier.weight(1f), color = LocalPalette.current.secondary, align = TextAlign.End, maxLines = 2)
}

/** Leads to a page of its own. */
@Composable
fun LinkRow(name: String, icon: ImageVector? = null, value: String? = null, onClick: () -> Unit) = FormRow(icon = icon, onClick = onClick) {
    val palette = LocalPalette.current
    Text(name, Modifier.weight(1f))
    if (value != null) Text(value, Modifier.widthIn(max = 180.dp), color = palette.secondary, maxLines = 1)
    Symbol(Icons.chevronRight, 19.dp, palette.tertiary)
}

/** Does something: words in the app's colour, or in red. */
@Composable
fun ActionRow(name: String, icon: ImageVector? = null, danger: Boolean = false, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) =
    FormRow(icon = icon, onClick = onClick, enabled = enabled && !busy) {
        val palette = LocalPalette.current
        Text(name, Modifier.weight(1f), color = if (!enabled) palette.tertiary else if (danger) palette.red else palette.accent)
        if (busy) Spinner()
    }

@Composable
fun SwitchRow(name: String, on: Boolean, note: String? = null, enabled: Boolean = true, onChange: (Boolean) -> Unit) = FormRow(
    Modifier.toggleable(on, remember { MutableInteractionSource() }, null, enabled, Role.Switch, onChange),
) {
    Column(Modifier.weight(1f)) {
        Text(name)
        if (note != null) Text(note, Modifier.padding(top = 2.dp), Type.footnote, LocalPalette.current.secondary)
    }
    Switch(on, enabled)
}

/** One of several, chosen from a menu at the row's end. */
@Composable
fun <T> ChoiceRow(name: String, chosen: T, options: List<Pair<T, String>>, icon: ImageVector? = null, enabled: Boolean = true, onChoose: (T) -> Unit) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    FormRow(icon = icon, enabled = enabled, onClick = {
        overlay.menu(anchor, options.map { (value, text) -> MenuItem(text, checked = value == chosen) { onChoose(value) } })
    }) {
        Text(name, Modifier.weight(1f))
        Row(Modifier.anchor(anchor), verticalAlignment = Alignment.CenterVertically) {
            Text(options.firstOrNull { it.first == chosen }?.second ?: "", Modifier.widthIn(max = 190.dp), color = if (enabled) palette.secondary else palette.tertiary, maxLines = 1)
            Symbol(Icons.upDown, 18.dp, if (enabled) palette.secondary else palette.tertiary)
        }
    }
}

/** A row to type in; with [name] the words stand at its end. */
@Composable
fun FieldRow(
    text: String, hint: String, name: String? = null, secret: Boolean = false, type: KeyboardType = KeyboardType.Text, action: ImeAction = ImeAction.Next,
    capitals: Boolean = false, lines: Int = 1, enabled: Boolean = true, onAction: (() -> Unit)? = null, onText: (String) -> Unit,
) = FormRow {
    if (name != null) Text(name)
    TypeField(
        text, hint, onText, Modifier.weight(1f), if (name != null) Type.body.copy(textAlign = TextAlign.End) else Type.body,
        secret, type, action, capitals, lines, enabled, onAction,
    )
}

/** Rows that hold something of their own (colours, a slider). */
@Composable
fun FreeRow(modifier: Modifier = Modifier, content: @Composable () -> Unit) = Box(modifier.fillMaxWidth().padding(horizontal = RowPad, vertical = 14.dp)) { content() }
