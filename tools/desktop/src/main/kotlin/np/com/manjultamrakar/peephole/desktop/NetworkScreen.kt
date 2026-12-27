package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import np.com.manjultamrakar.peephole.engine.TOOLS_VERSION
import np.com.manjultamrakar.peephole.engine.export.CurlExporter
import np.com.manjultamrakar.peephole.engine.export.HarExporter
import np.com.manjultamrakar.peephole.engine.export.HttpTextExporter
import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.engine.model.EntryFilter
import np.com.manjultamrakar.peephole.engine.model.EntryKind
import np.com.manjultamrakar.peephole.engine.model.HttpEntry
import np.com.manjultamrakar.peephole.engine.model.NetworkEntry
import np.com.manjultamrakar.peephole.engine.model.StatusFilter
import np.com.manjultamrakar.peephole.engine.model.WsEntry
import np.com.manjultamrakar.peephole.protocol.Direction
import np.com.manjultamrakar.peephole.protocol.Header
import np.com.manjultamrakar.peephole.protocol.InspectorEvent
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException

private enum class Column(val title: String, val width: Dp?, val text: (NetworkEntry) -> String, val order: Comparator<NetworkEntry>, val weight: Float = 1f) {
    TIME("Time", 92.dp, { EntryText.time(it.startTime) }, compareBy { it.startTime }),
    TYPE("Type", 72.dp, EntryText::typeLabel, compareBy { EntryText.typeLabel(it) }),
    METHOD("Method", 66.dp, EntryText::methodLabel, compareBy { EntryText.methodLabel(it) }),
    STATUS("Status", 84.dp, EntryText::status, compareBy { EntryText.statusSortKey(it) }),
    PATH("Path", null, EntryText::pathLabel, compareBy { EntryText.pathLabel(it) }, weight = 2.2f),
    HOST("Host", null, NetworkEntry::host, compareBy { it.host }),
    DURATION("Duration", 66.dp, EntryText::durationLabel, compareBy { EntryText.durationSortKey(it) }),
    SIZE("Size", 66.dp, EntryText::sizeLabel, compareBy { EntryText.sizeSortKey(it) }),
}

@Composable
fun NetworkScreen(state: AppState) = Column(Modifier.fillMaxSize()) {
    var filter by remember { mutableStateOf(EntryFilter()) }
    var sort by remember { mutableStateOf(Column.TIME to false) }
    var selectedId by remember(state.key) { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val revision = state.revision
    val all = state.entries()
    val shown = remember(revision, state.key, filter, sort) {
        val matches = all.filter(filter::matches)
        when {
            sort == Column.TIME to false -> matches
            sort.second -> matches.sortedWith(sort.first.order.reversed())
            else -> matches.sortedWith(sort.first.order)
        }
    }
    val selected = all.firstOrNull { it.id == selectedId }

    Bar {
        Field(filter.query, { filter = filter.copy(query = it) }, "Filter by URL, operation, status or body", Modifier.width(280.dp))
        listOf("REST" to EntryKind.REST, "GraphQL" to EntryKind.GRAPHQL, "WebSocket" to EntryKind.WEBSOCKET).forEach { (title, kind) ->
            val on = kind in filter.kinds
            Action(title, selected = on) { filter = filter.copy(kinds = if (on) filter.kinds - kind else filter.kinds + kind) }
        }
        Picker(filter.status.label, StatusFilter.entries, option = { Label(it.label) }) { filter = filter.copy(status = it) }
        Box(Modifier.weight(1f))
        message?.let { Hint(it) }
        Action(if (state.paused) "Resume" else "Pause", selected = state.paused) { state.pause(!state.paused) }
        Action("Clear", all.isNotEmpty()) { state.clear() }
        Action("Export HAR", shown.any { it is HttpEntry }) { exportHar(shown.filterIsInstance<HttpEntry>())?.let { message = it } }
    }
    Split(
        horizontal = true, initial = 0.55f,
        first = {
            if (shown.isEmpty()) Centered(emptyText(state, all.isNotEmpty())) else {
                CallList(shown, revision, selectedId, sort, { sort = if (sort.first == it) it to !sort.second else it to false }) { selectedId = it }
            }
        },
        second = { if (selected == null) Centered("Select a call to see its details") else key(selected.id) { Details(state, selected, revision) } },
    )
}

private fun emptyText(state: AppState, filtered: Boolean): String {
    val snapshot = state.snapshot
    return when {
        filtered -> "No calls match the filters"
        state.key != null -> "Waiting for network traffic…"
        snapshot.error != null -> snapshot.error!!
        !snapshot.available -> "Looking for devices…"
        else -> "No app to inspect yet. Run a debug build that uses Peephole on a device, emulator or simulator.\nSee “Connect” for the setup."
    }
}

@Composable
private fun CallList(
    entries: List<NetworkEntry>, revision: Int, selectedId: String?, sort: Pair<Column, Boolean>, onSort: (Column) -> Unit, onSelect: (String) -> Unit,
) = Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 14.dp)) {
        Column.entries.forEach { c ->
            Box(cell(c).clickable { onSort(c) }.padding(vertical = 5.dp)) {
                Label(c.title + if (sort.first != c) "" else if (sort.second) " ↓" else " ↑", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Line()
    val list = rememberLazyListState(initialFirstVisibleItemIndex = entries.size)
    FollowEnd(list, entries.size, enabled = sort == Column.TIME to false)
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val source = remember { MutableInteractionSource() }
    fun move(by: Int): Boolean {
        val target = (entries.indexOfFirst { it.id == selectedId } + by).coerceIn(entries.indices)
        onSelect(entries[target].id)
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.none { it.index == target } || target == visible.last().index) scope.launch { list.scrollToItem((target - visible.size / 2).coerceAtLeast(0)) }
        return true
    }
    Box(Modifier.fillMaxSize().focusRequester(focus).focusable(interactionSource = source).onKeyEvent {
        when {
            it.type != KeyEventType.KeyDown -> false
            it.key == Key.DirectionDown -> move(1)
            it.key == Key.DirectionUp -> move(-1)
            else -> false
        }
    }) {
        LazyColumn(Modifier.fillMaxSize(), list) {
            items(entries.size, key = { entries[it].id }) { i ->
                CallRow(entries[i], entries[i].version, revision, entries[i].id == selectedId) {
                    focus.requestFocus()
                    onSelect(entries[i].id)
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun FollowEnd(list: LazyListState, size: Int, enabled: Boolean) {
    var last by remember { mutableStateOf(size) }
    LaunchedEffect(size, enabled) {
        val end = list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        if (enabled && size > last && end >= last - 2) list.scrollToItem(size - 1)
        last = size
    }
}

private fun RowScope.cell(c: Column) = (if (c.width != null) Modifier.width(c.width) else Modifier.weight(c.weight)).padding(end = 8.dp)

@Suppress("UNUSED_PARAMETER")
@Composable
private fun CallRow(e: NetworkEntry, version: Int, revision: Int, selected: Boolean, onClick: () -> Unit) {
    val signals = LocalSignals.current
    val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        Modifier.fillMaxWidth().background(background).clickable(remember { MutableInteractionSource() }, null, onClick = onClick)
            .padding(start = 8.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Column.entries.forEach { c ->
            val color = when (c) {
                Column.TYPE -> signals.type(e)
                Column.STATUS -> signals.status(e) ?: MaterialTheme.colorScheme.onSurfaceVariant
                Column.TIME, Column.HOST -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> null
            }
            Label(c.text(e), cell(c), color ?: Color.Unspecified, bold = c == Column.STATUS)
        }
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
private fun Details(state: AppState, e: NetworkEntry, revision: Int) {
    val titles = when (e) {
        is HttpEntry -> listOfNotNull("Overview", "Request", "Response", "GraphQL".takeIf { e.request?.graphql != null })
        is WsEntry -> listOf("Messages", "Overview", "Handshake")
    }
    val tab = state.detailsTab.takeIf { it in titles } ?: if (e is HttpEntry) "Response" else "Messages"
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Tabs(titles, tab) { state.detailsTab = it }
            Box(Modifier.weight(1f))
            if (e is HttpEntry) Action("Copy as cURL", e.request != null) { e.request?.let { copyText(CurlExporter.toCurl(it)) } }
            Action("Copy URL") { copyText(e.url) }
        }
        Line()
        when (e) {
            is HttpEntry -> HttpDetails(e, tab)
            is WsEntry -> SocketDetails(e, tab)
        }
    }
}

private fun rows(headers: List<Header>?) = headers.orEmpty().map { it.name to it.value }

@Composable
private fun HttpDetails(e: HttpEntry, tab: String) {
    val request = e.request
    val response = e.response
    when (tab) {
        "Request" -> Split(false, 0.35f, { Pairs(rows(request?.headers), "No headers") }) {
            BodyView(request?.body, "No request body", "Copy request" to { request?.let(HttpTextExporter::request) })
        }
        "Response" -> Split(false, 0.35f, { Pairs(rows(response?.headers), "No headers") }) {
            val failure = e.failure
            when {
                failure != null -> TextView(failure.error, "Request failed")
                response == null -> Centered("Waiting for the response…")
                else -> BodyView(response.body, "No response body", "Copy response" to { HttpTextExporter.response(response) })
            }
        }
        "GraphQL" -> request?.graphql?.let { gql ->
            Split(false, 0.65f, {
                TextView(
                    gql.query ?: "Persisted query: the client sent only a hash, not the query document.",
                    "${gql.operationType.name.lowercase()} ${gql.operationName.orEmpty()}".trim(), extension = if (gql.query != null) "graphql" else null,
                )
            }) { TextView(gql.variables ?: "{}", "Variables", "application/json") }
        }
        else -> Pairs(
            buildList {
                add("URL" to e.url)
                add("Method" to request?.method.orEmpty())
                add("Status" to when {
                    e.failure != null -> "Failed"
                    response == null -> "Pending…"
                    else -> "${response.code} ${response.message}".trim()
                })
                e.failure?.let { add("Error" to it.error) }
                response?.protocol?.let { add("Protocol" to it) }
                add("Client" to EntryText.clientName(request?.client))
                add("Started" to EntryText.dateTime(e.startTime))
                e.durationMs?.let { add("Duration" to EntryText.duration(it)) }
                request?.body?.let { add("Request size" to EntryText.size(it.size)) }
                response?.body?.let { add("Response size" to EntryText.size(it.size) + if (it.truncated) " (only the start was captured)" else "") }
                request?.graphql?.let { add("GraphQL operation" to "${it.operationType.name.lowercase()} ${it.operationName ?: "(anonymous)"}") }
            },
            "",
        )
    }
}

@Composable
private fun SocketDetails(e: WsEntry, tab: String) = when (tab) {
    "Handshake" -> Split(false, 0.5f, { Pairs(rows(e.connect?.headers), "No request headers") }) { Pairs(rows(e.open?.headers), "No response headers") }
    "Overview" -> Pairs(
        buildList {
            add("URL" to e.url)
            add("Status" to EntryText.status(e))
            e.open?.let { add("Handshake" to "HTTP ${it.code}") }
            e.closed?.let { add("Close" to "${it.code} ${it.reason}".trim()) }
            e.failure?.let { add("Error" to it.error) }
            add("Client" to EntryText.clientName(e.connect?.client))
            add("Started" to EntryText.dateTime(e.startTime))
            add("Duration" to EntryText.durationLabel(e))
            add("Messages" to "${e.sentCount} sent · ${e.receivedCount} received")
            if (e.droppedMessages > 0) add("Note" to "Older messages were dropped to save memory")
        },
        "",
    )
    else -> Messages(e)
}

@Composable
private fun Messages(e: WsEntry) {
    var selected by remember { mutableStateOf<InspectorEvent?>(null) }
    val messages = e.messages
    if (messages.isEmpty()) return Centered("No messages yet")
    Split(false, 0.5f, {
        val list = rememberLazyListState(initialFirstVisibleItemIndex = messages.size)
        FollowEnd(list, messages.size, enabled = true)
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), list) {
                items(messages.size) { i -> MessageRow(messages[i], messages[i] === selected) { selected = messages[i] } }
            }
            VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }) {
        when (val m = selected) {
            null -> Centered("Select a message to see it in full")
            is InspectorEvent.WsFrame -> BodyView(m.payload, "Empty message")
            else -> TextView(describe(m))
        }
    }
}

@Composable
private fun MessageRow(m: InspectorEvent, selected: Boolean, onClick: () -> Unit) {
    val signals = LocalSignals.current
    val colors = MaterialTheme.colorScheme
    val (arrow, color) = when ((m as? InspectorEvent.WsFrame)?.direction) {
        Direction.SENT -> "↑" to signals.success
        Direction.RECEIVED -> "↓" to signals.redirect
        null -> "•" to colors.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().background(if (selected) colors.secondaryContainer else Color.Transparent).clickable(onClick = onClick)
            .padding(start = 8.dp, end = 14.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Label(arrow, Modifier.width(20.dp), color, bold = true)
        Label(EntryText.time(m.timestamp), Modifier.width(96.dp), colors.onSurfaceVariant)
        val frame = m as? InspectorEvent.WsFrame
        Label(frame?.label?.let { "$it  " }.orEmpty() + describe(m), Modifier.weight(1f).padding(end = 8.dp))
        if (frame != null) Label(EntryText.size(frame.payload.size), color = colors.onSurfaceVariant)
    }
}

private fun describe(m: InspectorEvent): String = when (m) {
    is InspectorEvent.WsFrame -> m.payload.text?.take(500)?.replace('\n', ' ') ?: m.payload.omittedReason ?: "Binary message"
    is InspectorEvent.WsClosing -> "Closing ${m.code} ${m.reason}".trim()
    is InspectorEvent.WsClosed -> "Closed ${m.code} ${m.reason}".trim()
    is InspectorEvent.WsFailure -> "Failed: ${m.error}"
    else -> ""
}

private fun exportHar(entries: List<HttpEntry>): String? {
    val dialog = FileDialog(null as Frame?, "Export HAR", FileDialog.SAVE).apply {
        file = "network.har"
        isVisible = true
    }
    val file = File(dialog.directory ?: return null, dialog.file ?: return null)
    return try {
        file.writeText(HarExporter.toHar(entries, TOOLS_VERSION))
        "Exported ${entries.size} calls"
    } catch (e: IOException) {
        "Export failed: ${e.message}"
    }
}
