package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Cursor
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

private val shape = RoundedCornerShape(8.dp)

fun copyText(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, bold: Boolean = false, mono: Boolean = false) = Text(
    text, modifier, color = color, fontWeight = if (bold) FontWeight.SemiBold else null, fontFamily = if (mono) Mono else null,
    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Title(text: String, modifier: Modifier = Modifier, size: TextUnit = 14.sp, textAlign: TextAlign? = null) = Text(
    text, modifier, fontFamily = LocalTitleFont.current, fontSize = size, lineHeight = size * 1.35f, fontWeight = FontWeight.Bold,
    textAlign = textAlign, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) = Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Action(text: String, enabled: Boolean = true, selected: Boolean = false, primary: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        primary && enabled -> colors.primary
        selected -> colors.secondaryContainer
        else -> Color.Transparent
    }
    val content = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.5f)
        primary -> colors.onPrimary
        else -> colors.onSurface
    }
    Box(
        Modifier.clip(shape).background(background).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
    ) { Label(text, color = content) }
}

@Composable
fun Glyph(icon: ImageVector, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant, size: Dp = 16.dp) =
    Icon(icon, null, modifier.size(size), tint)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Tip(text: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    TooltipArea(tooltip = {
        Box(Modifier.background(colors.inverseSurface, shape).padding(horizontal = 9.dp, vertical = 5.dp)) { Label(text, color = colors.inverseOnSurface) }
    }, content = content)
}

@Composable
fun IconAction(icon: ImageVector, description: String, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Tip(description) {
        Box(
            Modifier.clip(shape).background(if (selected) colors.secondaryContainer else Color.Transparent)
                .clickable(enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = description }.padding(7.dp),
        ) { Glyph(icon, tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.35f), size = 17.dp) }
    }
}

@Composable
fun Segments(titles: List<String>, selected: String, onSelect: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.clip(shape).background(colors.surfaceVariant).padding(2.dp)) {
        titles.forEach { title ->
            val on = title == selected
            Box(
                Modifier.clip(RoundedCornerShape(6.dp)).background(if (on) colors.secondaryContainer else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(title) }.padding(horizontal = 10.dp, vertical = 4.dp),
            ) { Label(title, color = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant) }
        }
    }
}

@Composable
fun Pill(text: String, color: Color) = Box(Modifier.clip(RoundedCornerShape(5.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 6.dp)) {
    Label(text, color = color, bold = true)
}

private val groupCorner = 22.dp

fun groupShape(index: Int, count: Int, corner: Dp = groupCorner): Shape {
    val top = if (index == 0) corner else 0.dp
    val bottom = if (index == count - 1) corner else 0.dp
    return RoundedCornerShape(top, top, bottom, bottom)
}

@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier.padding(start = 4.dp), MaterialTheme.colorScheme.primary,
    fontFamily = LocalTitleFont.current, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
)

@Composable
fun Group(title: String, content: @Composable () -> Unit) = Column(Modifier.padding(bottom = 10.dp), Arrangement.spacedBy(8.dp)) {
    GroupTitle(title)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(groupCorner)), Arrangement.spacedBy(2.dp)) { content() }
}

@Composable
fun GroupRow(title: String, details: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) = Row(
    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).then(modifier).heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 12.dp),
    Arrangement.spacedBy(20.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
        Title(title)
        details?.let { Hint(it) }
    }
    trailing()
}

@Composable
fun EmptyState(icon: ImageVector, title: String, text: String? = null, action: Pair<String, () -> Unit>? = null) =
    Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) {
        val colors = MaterialTheme.colorScheme
        Column(Modifier.widthIn(max = 400.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
            Box(Modifier.padding(bottom = 8.dp).size(56.dp).background(colors.secondaryContainer, CircleShape), Alignment.Center) {
                Glyph(icon, tint = colors.onSecondaryContainer, size = 26.dp)
            }
            Title(title, size = 17.sp, textAlign = TextAlign.Center)
            text?.let { Text(it, color = colors.onSurfaceVariant, textAlign = TextAlign.Center) }
            action?.let { (label, onClick) -> Box(Modifier.padding(top = 10.dp)) { Action(label, primary = true, onClick = onClick) } }
        }
    }

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, mono: Boolean = false, singleLine: Boolean = true, icon: ImageVector? = null) {
    val colors = MaterialTheme.colorScheme
    val state = remember { TextFieldState(value) }
    val report by rememberUpdatedState(onChange)
    var known by remember { mutableStateOf(value) }
    LaunchedEffect(value) {
        if (value != known) {
            known = value
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != known) {
                known = it
                report(it)
            }
        }
    }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    BasicTextField(
        state,
        modifier.clip(shape).background(colors.surfaceVariant).border(1.dp, if (focused) colors.primary else colors.outlineVariant, shape)
            .padding(horizontal = 9.dp, vertical = 5.dp)
            .semantics { contentDescription = hint },
        textStyle = LocalTextStyle.current.copy(fontFamily = if (mono) Mono else null),
        cursorBrush = SolidColor(colors.onSurface),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
        interactionSource = source,
        decorator = { field ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top) {
                icon?.let { Glyph(it, size = 14.dp) }
                Box(Modifier.weight(1f)) {
                    if (state.text.isEmpty()) Label(hint, color = colors.onSurfaceVariant)
                    field()
                }
                if (icon != null && state.text.isNotEmpty()) {
                    Glyph(
                        Icons.Close,
                        Modifier.clip(CircleShape).pointerHoverIcon(PointerIcon.Default)
                            .clickable(onClickLabel = "Clear", role = Role.Button) { state.clearText() },
                        size = 14.dp,
                    )
                }
            }
        },
    )
}

@Composable
fun <T> Picker(text: String, options: List<T>, enabled: Boolean = true, maxWidth: Dp = 420.dp, option: @Composable RowScope.(T) -> Unit, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        Row(
            Modifier.widthIn(max = maxWidth).clip(shape).border(1.dp, colors.outlineVariant, shape)
                .clickable(enabled && options.isNotEmpty(), role = Role.DropdownList) { open = true }.padding(horizontal = 9.dp, vertical = 5.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Label(text, Modifier.weight(1f, fill = false), if (enabled) Color.Unspecified else colors.onSurfaceVariant.copy(alpha = 0.5f))
            Glyph(Icons.Down, size = 14.dp)
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(10.dp)) {
            options.forEach {
                Row(
                    Modifier.fillMaxWidth().clickable {
                        open = false
                        onPick(it)
                    }.padding(horizontal = 14.dp, vertical = 7.dp),
                    Arrangement.spacedBy(8.dp),
                ) { option(it) }
            }
        }
    }
}

@Composable
fun Bar(content: @Composable RowScope.() -> Unit) = Column {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content,
    )
    Line()
}

@Composable
fun Line() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun Centered(text: String) = Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) { Hint(text) }

@Composable
fun Split(horizontal: Boolean, initial: Float, first: @Composable () -> Unit, second: (@Composable () -> Unit)?) = BoxWithConstraints(Modifier.fillMaxSize()) {
    var fraction by remember { mutableFloatStateOf(initial) }
    val total = with(LocalDensity.current) { (if (horizontal) maxWidth else maxHeight).toPx() }
    val drag = Modifier.draggable(
        rememberDraggableState { fraction = (fraction + it / total).coerceIn(0.1f, 0.9f) },
        if (horizontal) Orientation.Horizontal else Orientation.Vertical,
    ).pointerHoverIcon(PointerIcon(Cursor(if (horizontal) Cursor.E_RESIZE_CURSOR else Cursor.N_RESIZE_CURSOR)))
    val line = MaterialTheme.colorScheme.outlineVariant
    if (horizontal) {
        Row {
            Box(Modifier.weight(if (second == null) 1f else fraction).fillMaxHeight()) { first() }
            if (second == null) return@Row
            Box(drag.width(7.dp).fillMaxHeight(), Alignment.Center) { Box(Modifier.width(1.dp).fillMaxHeight().background(line)) }
            Box(Modifier.weight(1 - fraction).fillMaxHeight()) { second() }
        }
    } else {
        Column {
            Box(Modifier.weight(if (second == null) 1f else fraction).fillMaxWidth()) { first() }
            if (second == null) return@Column
            Box(drag.height(7.dp).fillMaxWidth(), Alignment.Center) { Box(Modifier.height(1.dp).fillMaxWidth().background(line)) }
            Box(Modifier.weight(1 - fraction).fillMaxWidth()) { second() }
        }
    }
}

val smallMono @Composable get() = LocalTextStyle.current.copy(fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp)
