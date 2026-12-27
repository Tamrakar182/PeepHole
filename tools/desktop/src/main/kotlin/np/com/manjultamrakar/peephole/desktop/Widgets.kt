package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Cursor
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

private val shape = RoundedCornerShape(5.dp)

fun copyText(text: String) = Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)

@Composable
fun Label(text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, bold: Boolean = false, mono: Boolean = false) = Text(
    text, modifier, color = color, fontWeight = if (bold) FontWeight.SemiBold else null, fontFamily = if (mono) Mono else null,
    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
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
        Modifier.clip(shape).background(background).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 9.dp, vertical = 5.dp),
    ) { Label(text, color = content) }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, mono: Boolean = false, singleLine: Boolean = true) {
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
    BasicTextField(
        state,
        modifier.clip(shape).background(colors.surface).border(1.dp, colors.outlineVariant, shape).padding(horizontal = 8.dp, vertical = 5.dp)
            .semantics { contentDescription = hint },
        textStyle = LocalTextStyle.current.copy(fontFamily = if (mono) Mono else null),
        cursorBrush = SolidColor(colors.onSurface),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default,
        decorator = { field ->
            Box {
                if (state.text.isEmpty()) Label(hint, color = colors.onSurfaceVariant)
                field()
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
            Arrangement.spacedBy(8.dp),
        ) {
            Label(text, Modifier.weight(1f, fill = false))
            Label("▾", color = colors.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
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
fun Tabs(titles: List<String>, selected: String, onSelect: (String) -> Unit) = Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), Arrangement.spacedBy(2.dp)) {
    titles.forEach { Action(it, selected = it == selected) { onSelect(it) } }
}

@Composable
fun Bar(content: @Composable RowScope.() -> Unit) = Column {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 8.dp, vertical = 5.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically, content,
    )
    Line()
}

@Composable
fun Line() = HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun Centered(text: String) = Box(Modifier.fillMaxSize().padding(24.dp), Alignment.Center) { Hint(text) }

@Composable
fun Split(horizontal: Boolean, initial: Float, first: @Composable () -> Unit, second: @Composable () -> Unit) = BoxWithConstraints(Modifier.fillMaxSize()) {
    var fraction by remember { mutableFloatStateOf(initial) }
    val total = with(LocalDensity.current) { (if (horizontal) maxWidth else maxHeight).toPx() }
    val drag = Modifier.draggable(
        rememberDraggableState { fraction = (fraction + it / total).coerceIn(0.1f, 0.9f) },
        if (horizontal) Orientation.Horizontal else Orientation.Vertical,
    ).pointerHoverIcon(PointerIcon(Cursor(if (horizontal) Cursor.E_RESIZE_CURSOR else Cursor.N_RESIZE_CURSOR)))
    val line = MaterialTheme.colorScheme.outlineVariant
    if (horizontal) {
        Row {
            Box(Modifier.weight(fraction).fillMaxHeight()) { first() }
            Box(drag.width(7.dp).fillMaxHeight(), Alignment.Center) { Box(Modifier.width(1.dp).fillMaxHeight().background(line)) }
            Box(Modifier.weight(1 - fraction).fillMaxHeight()) { second() }
        }
    } else {
        Column {
            Box(Modifier.weight(fraction).fillMaxWidth()) { first() }
            Box(drag.height(7.dp).fillMaxWidth(), Alignment.Center) { Box(Modifier.height(1.dp).fillMaxWidth().background(line)) }
            Box(Modifier.weight(1 - fraction).fillMaxWidth()) { second() }
        }
    }
}

val smallMono @Composable get() = LocalTextStyle.current.copy(fontFamily = Mono, fontSize = 12.sp, lineHeight = 17.sp)
