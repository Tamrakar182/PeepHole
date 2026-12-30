package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.peephole.engine.export.WsTextExporter
import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.InspectorEvent

private class RowSelection {
    var rows by mutableStateOf(emptySet<Int>())
        private set
    private var kept = emptySet<Int>()
    private var anchor = -1

    fun press(row: Int, toggle: Boolean = false, extend: Boolean = false) {
        if (extend && anchor >= 0) return dragTo(row)
        kept = if (toggle) rows - row else emptySet()
        anchor = row
        rows = if (toggle && row in rows) kept else kept + row
    }

    fun dragTo(row: Int) {
        rows = kept + (minOf(anchor, row)..maxOf(anchor, row))
    }

    fun selectAll(all: IntRange) {
        kept = emptySet()
        anchor = all.first
        rows = all.toSet()
    }
}

@Composable
internal fun Messages(e: WsEntry) {
    val messages = e.messages
    if (messages.isEmpty()) return EmptyState(Icons.Network, "No messages yet")
    val selection = remember { RowSelection() }
    val first = e.droppedMessages
    val chosen = selection.rows.filter { it >= first }.sorted().mapNotNull { messages.getOrNull(it - first) }
    fun copy() = copyText(WsTextExporter.messages(chosen.ifEmpty { messages.toList() }))
    Split(false, 0.5f, {
        Column(Modifier.fillMaxSize()) {
            Bar {
                Hint(if (chosen.size > 1) "${chosen.size} of ${messages.size} messages selected" else "Drag over messages to select several", Modifier.weight(1f))
                Action("Copy selected", chosen.isNotEmpty(), onClick = ::copy)
                Action("Copy all") { copyText(WsTextExporter.messages(messages.toList())) }
            }
            ContextMenuArea({
                listOf(
                    ContextMenuItem(if (chosen.size > 1) "Copy ${chosen.size} messages" else "Copy message", ::copy),
                    ContextMenuItem("Select all") { selection.selectAll(first until first + messages.size) },
                )
            }) { MessageList(messages, first, selection, ::copy) }
        }
    }) {
        when (val m = chosen.singleOrNull()) {
            null -> Centered(if (chosen.isEmpty()) "Select a message to see it in full" else "${chosen.size} messages selected")
            is InspectorEvent.WsFrame -> BodyView(m.payload, "Empty message")
            else -> TextView(describe(m))
        }
    }
}

@Composable
private fun MessageList(messages: List<InspectorEvent>, first: Int, selection: RowSelection, copy: () -> Unit) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = messages.size)
    val focus = remember { FocusRequester() }
    val offset by rememberUpdatedState(first)
    var dragY by remember { mutableStateOf<Float?>(null) }
    FollowEnd(list, messages.size, enabled = dragY == null)
    LaunchedEffect(dragY != null) {
        while (dragY != null) {
            withFrameNanos {}
            val y = dragY ?: break
            val height = list.layoutInfo.viewportSize.height
            val beyond = if (y < 0) y else if (y > height) y - height else continue
            list.scrollBy(beyond / 4)
            list.rowAt(y)?.let { selection.dragTo(it + offset) }
        }
    }
    val mouse = Modifier.pointerInput(list) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                val y = event.changes.first().position.y
                val row = list.rowAt(y)?.plus(offset)
                when (event.type) {
                    PointerEventType.Press if row != null -> {
                        focus.requestFocus()
                        if (event.buttons.isSecondaryPressed) {
                            if (row !in selection.rows) selection.press(row)
                        } else if (event.buttons.isPrimaryPressed) {
                            val keys = event.keyboardModifiers
                            selection.press(row, toggle = if (isMac) keys.isMetaPressed else keys.isCtrlPressed, extend = keys.isShiftPressed)
                            dragY = y
                        }
                    }
                    PointerEventType.Move if dragY != null -> {
                        if (row != null && row != dragY?.let(list::rowAt)?.plus(offset)) selection.dragTo(row)
                        dragY = y
                    }
                    PointerEventType.Release -> dragY = null
                    else -> Unit
                }
            }
        }
    }
    Box(Modifier.fillMaxSize().focusRequester(focus).focusable().onKeyEvent {
        when {
            it.type != KeyEventType.KeyDown || !(if (isMac) it.isMetaPressed else it.isCtrlPressed) -> false
            it.key == Key.C -> true.also { copy() }
            it.key == Key.A -> true.also { selection.selectAll(first until first + messages.size) }
            else -> false
        }
    }) {
        LazyColumn(Modifier.fillMaxSize().then(mouse), list) {
            items(messages.size) { i -> MessageRow(messages[i], first + i in selection.rows) { selection.press(first + i) } }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

private fun LazyListState.rowAt(y: Float): Int? {
    val rows = layoutInfo.visibleItemsInfo
    return (rows.firstOrNull { y < it.offset + it.size } ?: rows.lastOrNull())?.index
}

@Composable
private fun MessageRow(m: InspectorEvent, isSelected: Boolean, select: () -> Unit) {
    val signals = LocalSignals.current
    val colors = MaterialTheme.colorScheme
    val (arrow, color) = when ((m as? InspectorEvent.WsFrame)?.direction) {
        Direction.SENT -> "↑" to signals.success
        Direction.RECEIVED -> "↓" to signals.redirect
        null -> "•" to colors.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().background(if (isSelected) colors.secondaryContainer else Color.Transparent)
            .semantics {
                selected = isSelected
                onClick { true.also { select() } }
            }
            .padding(start = 8.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Label(arrow, Modifier.width(20.dp), color, bold = true)
        Label(EntryText.time(m.timestamp), Modifier.width(106.dp), colors.onSurfaceVariant)
        val frame = m as? InspectorEvent.WsFrame
        Label(frame?.label?.let { "$it  " }.orEmpty() + describe(m), Modifier.weight(1f).padding(end = 8.dp))
        if (frame != null) Label(EntryText.size(frame.payload.size), color = colors.onSurfaceVariant)
    }
}
