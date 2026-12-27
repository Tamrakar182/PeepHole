package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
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
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import kotlinx.coroutines.delay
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

private enum class Column(val title: String, val width: Dp?, val text: (NetworkEntry) -> String, val order: Comparator<NetworkEntry>, val weight: Float = 1f) {
    TIME("Time", 106.dp, { EntryText.time(it.startTime) }, compareBy { it.startTime }),
    TYPE("Type", 72.dp, EntryText::typeLabel, compareBy { EntryText.typeLabel(it) }),
    METHOD("Method", 66.dp, EntryText::methodLabel, compareBy { EntryText.methodLabel(it) }),
    STATUS("Status", 84.dp, EntryText::status, compareBy { EntryText.statusSortKey(it) }),
    PATH("Path", null, EntryText::pathLabel, compareBy { EntryText.pathLabel(it) }, weight = 2.2f),
    HOST("Host", null, NetworkEntry::host, compareBy { it.host }),
    DURATION("Duration", 72.dp, EntryText::durationLabel, compareBy { EntryText.durationSortKey(it) }),
    SIZE("Size", 72.dp, EntryText::sizeLabel, compareBy { EntryText.sizeSortKey(it) }),
}

@Composable
fun NetworkScreen(state: AppState) = Column(Modifier.fillMaxSize()) {
    val filter = state.filter
    val filterFocus = remember { FocusRequester() }
    var sort by remember { mutableStateOf(Column.TIME to false) }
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
    val selected = all.firstOrNull { it.id == state.selectedId }

    LaunchedEffect(state.filterFocusRequests) { if (state.filterFocusRequests > 0) filterFocus.requestFocus() }
    LaunchedEffect(message) {
        delay(4_000)
        message = null
    }

    Bar {
        Field(
            filter.query, { state.filter = state.filter.copy(query = it) }, "Filter by URL, operation, status or body",
            Modifier.width(320.dp).focusRequester(filterFocus), icon = Icons.Search,
        )
        Segments(kindFilters.keys.toList(), kindFilters.entries.firstOrNull { it.value == filter.kinds }?.key.orEmpty()) {
            state.filter = filter.copy(kinds = kindFilters.getValue(it))
        }
        Picker(filter.status.label, StatusFilter.entries, option = { Label(it.label, bold = it == filter.status) }) { state.filter = filter.copy(status = it) }
        Box(Modifier.weight(1f), Alignment.CenterEnd) {
            Label(
                message ?: if (all.isEmpty()) "" else if (shown.size == all.size) "${all.size} calls" else "${shown.size} of ${all.size} calls",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconAction(if (state.paused) Icons.Play else Icons.Pause, if (state.paused) "Resume recording" else "Pause recording", selected = state.paused) { state.pause(!state.paused) }
        IconAction(Icons.Export, "Export HAR", shown.any { it is HttpEntry }) { exportHar(shown.filterIsInstance<HttpEntry>())?.let { message = it } }
        IconAction(Icons.Trash, "Clear calls ($SHORTCUT_KEY K)", all.isNotEmpty()) { state.clear() }
    }
    Split(
        horizontal = true, initial = 0.45f,
        first = {
            if (shown.isEmpty()) NoCalls(state, all.isNotEmpty()) else {
                CallList(shown, revision, state.selectedId, sort, { sort = if (sort.first == it) it to !sort.second else it to false }) { state.selectedId = it }
            }
        },
        second = selected?.let { { key(it.id) { Details(state, it, revision) } } },
    )
}

private val kindFilters = mapOf(
    "All" to EntryKind.entries.toSet(), "REST" to setOf(EntryKind.REST), "GraphQL" to setOf(EntryKind.GRAPHQL), "WebSocket" to setOf(EntryKind.WEBSOCKET),
)

@Composable
private fun NoCalls(state: AppState, filtered: Boolean) {
    val snapshot = state.snapshot
    val setUp = "Set up an app" to { state.screen = Screen.CONNECT }
    when {
        filtered -> EmptyState(Icons.Search, "No calls match the filters", action = "Clear filters" to { state.filter = EntryFilter() })
        state.key != null && state.paused -> EmptyState(Icons.Pause, "Recording is paused", "New calls aren't captured.", "Resume" to { state.pause(false) })
        state.key != null -> EmptyState(Icons.Network, "Waiting for network traffic…", "Use the app and its calls show up here.")
        snapshot.error != null -> EmptyState(Icons.Device, "Can't look for devices", snapshot.error, "Open Settings" to { state.screen = Screen.SETTINGS })
        !snapshot.available -> EmptyState(Icons.Device, "Looking for devices…")
        else -> EmptyState(Icons.Device, "No app to inspect yet", "Run a debug build that uses Peephole on a device, emulator or simulator.", setUp)
    }
}

@Composable
private fun CallList(
    entries: List<NetworkEntry>, revision: Int, selectedId: String?, sort: Pair<Column, Boolean>, onSort: (Column) -> Unit, onSelect: (String) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val hidden = when {
        maxWidth < 560.dp -> setOf(Column.TYPE, Column.HOST, Column.SIZE)
        maxWidth < 720.dp -> setOf(Column.TYPE)
        else -> emptySet()
    }
    CallTable(entries, Column.entries - hidden, revision, selectedId, sort, onSort, onSelect)
}

@Composable
private fun CallTable(
    entries: List<NetworkEntry>, columns: List<Column>, revision: Int, selectedId: String?, sort: Pair<Column, Boolean>,
    onSort: (Column) -> Unit, onSelect: (String) -> Unit,
) = Column(Modifier.fillMaxSize()) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 18.dp)) {
        columns.forEach { c ->
            Box(cell(c).clickable { onSort(c) }.padding(vertical = 6.dp)) {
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
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(vertical = 4.dp)) {
            items(entries.size, key = { entries[it].id }) { i ->
                CallRow(entries[i], columns, entries[i].version, revision, entries[i].id == selectedId) {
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
private fun CallRow(e: NetworkEntry, columns: List<Column>, version: Int, revision: Int, selected: Boolean, onClick: () -> Unit) {
    val signals = LocalSignals.current
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val background = if (selected) colors.secondaryContainer else if (hovered) colors.onSurface.copy(alpha = 0.05f) else Color.Transparent
    ContextMenuArea({
        listOfNotNull(
            ContextMenuItem("Copy URL") { copyText(e.url) },
            (e as? HttpEntry)?.request?.let { ContextMenuItem("Copy as cURL") { copyText(CurlExporter.toCurl(it)) } },
            (e as? HttpEntry)?.request?.let { ContextMenuItem("Copy request") { copyText(HttpTextExporter.request(it)) } },
            (e as? HttpEntry)?.response?.let { ContextMenuItem("Copy response") { copyText(HttpTextExporter.response(it)) } },
        )
    }) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp).clip(RoundedCornerShape(7.dp)).background(background)
                .clickable(source, null, onClick = onClick).padding(start = 8.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        ) {
            columns.forEach { c ->
                if (c == Column.STATUS) Box(cell(c)) { Pill(c.text(e), signals.status(e) ?: colors.onSurfaceVariant) } else {
                    val color = when (c) {
                        Column.TYPE -> signals.type(e) ?: colors.onSurfaceVariant
                        Column.PATH -> colors.onSurface
                        Column.METHOD -> signals.type(e) ?: colors.onSurface
                        else -> colors.onSurfaceVariant
                    }
                    Label(c.text(e), cell(c), color)
                }
            }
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
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp),
            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
        ) {
            Pill(EntryText.status(e), LocalSignals.current.status(e) ?: MaterialTheme.colorScheme.onSurfaceVariant)
            Label(EntryText.methodLabel(e), bold = true)
            Label(e.url, Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant)
            IconAction(Icons.Close, "Close details (Esc)") { state.selectedId = null }
        }
        Bar {
            Segments(titles, tab) { state.detailsTab = it }
            Box(Modifier.weight(1f))
            if (e is HttpEntry) Action("Copy as cURL", e.request != null) { e.request?.let { copyText(CurlExporter.toCurl(it)) } }
            Action("Copy URL") { copyText(e.url) }
        }
        when (e) {
            is HttpEntry -> HttpDetails(state, e, tab)
            is WsEntry -> SocketDetails(e, tab)
        }
    }
}

private fun rows(headers: List<Header>?) = headers.orEmpty().map { it.name to it.value }

@Composable
private fun HttpDetails(state: AppState, e: HttpEntry, tab: String) {
    val request = e.request
    val response = e.response
    when (tab) {
        "Request" -> Column(Modifier.fillMaxSize()) {
            HeadersSection(rows(request?.headers), state.headersOpen) { state.headersOpen = !state.headersOpen }
            BodyView(request?.body, "No request body", "Copy request" to { request?.let(HttpTextExporter::request) })
        }
        "Response" -> Column(Modifier.fillMaxSize()) {
            if (response != null) HeadersSection(rows(response.headers), state.headersOpen) { state.headersOpen = !state.headersOpen }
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
    if (messages.isEmpty()) return EmptyState(Icons.Network, "No messages yet")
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
        Label(EntryText.time(m.timestamp), Modifier.width(106.dp), colors.onSurfaceVariant)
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
