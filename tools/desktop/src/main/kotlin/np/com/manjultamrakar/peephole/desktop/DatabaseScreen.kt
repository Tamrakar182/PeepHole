package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import np.com.manjultamrakar.peephole.engine.connection.ConnectionState
import np.com.manjultamrakar.peephole.engine.format.DbText
import np.com.manjultamrakar.peephole.engine.format.EntryText
import np.com.manjultamrakar.peephole.protocol.DbColumn
import np.com.manjultamrakar.peephole.protocol.DbInfo
import np.com.manjultamrakar.peephole.protocol.DbRequest
import np.com.manjultamrakar.peephole.protocol.DbResult
import np.com.manjultamrakar.peephole.protocol.DbRow
import np.com.manjultamrakar.peephole.protocol.DbTable
import np.com.manjultamrakar.peephole.protocol.DbValue

private const val PAGE_SIZE = 100
private const val MAX_ROWS = 1000

@Composable
fun DatabaseScreen(state: AppState) {
    val connected = state.status.state == ConnectionState.CONNECTED
    when {
        state.key == null -> return EmptyState(Icons.Database, "No app selected", "Connect an Android or iOS app to browse and edit its databases while it runs.", "Set up an app" to { state.screen = Screen.CONNECT })
        !connected -> return EmptyState(Icons.Database, "Waiting for the app…", state.status.message)
        !state.supportsDatabase -> return EmptyState(Icons.Database, "Not available for this app", "Android apps need version 0.2.0 or newer of the Peephole library. React Native and Expo apps aren't supported yet.")
    }
    var databases by remember(state.key) { mutableStateOf<List<DbInfo>?>(null) }
    var tables by remember(state.key) { mutableStateOf(emptyMap<String, List<DbTable>>()) }
    var problem by remember(state.key) { mutableStateOf<String?>(null) }
    var selected by remember(state.key) { mutableStateOf<Pair<DbInfo, DbTable>?>(null) }
    var tab by remember { mutableStateOf("Data") }

    fun loadTables(database: String) = state.request(DbRequest.ListTables(database)) { result ->
        when (result) {
            is DbResult.Tables -> {
                tables = tables + (database to result.tables.sortedBy { it.isSystem })
                selected = selected?.let { (db, table) ->
                    if (db.name != database) db to table else result.tables.firstOrNull { it.name == table.name }?.let { db to it }
                }
            }
            is DbResult.Error -> problem = result.message
            else -> Unit
        }
    }

    fun load() = state.request(DbRequest.ListDatabases) { result ->
        when (result) {
            is DbResult.Databases -> {
                databases = result.databases
                problem = null
                result.databases.filter { it.unavailableReason == null }.forEach { loadTables(it.name) }
            }
            is DbResult.Error -> problem = result.message
            else -> Unit
        }
    }
    LaunchedEffect(state.key) { load() }

    Split(true, 0.2f, {
        Column(Modifier.fillMaxSize()) {
            Bar {
                Hint(problem ?: "Databases", Modifier.weight(1f))
                IconAction(Icons.Refresh, "Reload databases") { load() }
            }
            val list = rememberLazyListState()
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                databases?.forEach { db ->
                    item {
                        Column(Modifier.padding(top = 4.dp, bottom = 6.dp)) {
                            GroupTitle(db.name)
                            Hint(modifier = Modifier.padding(start = 4.dp), text = listOfNotNull(db.kind, db.size.takeIf { it >= 0 }?.let(EntryText::size), db.unavailableReason ?: db.readOnlyReason?.let { "read-only" }).joinToString(" · "))
                        }
                    }
                    val dbTables = tables[db.name].orEmpty()
                    items(dbTables.size) { index ->
                        val table = dbTables[index]
                        val current = selected?.let { it.first.name == db.name && it.second.name == table.name } == true
                        val colors = MaterialTheme.colorScheme
                        Row(
                            Modifier.fillMaxWidth().clip(groupShape(index, dbTables.size, 16.dp))
                                .background(if (current) colors.secondaryContainer else colors.surfaceVariant)
                                .clickable {
                                    selected = db to table
                                    tab = "Data"
                                }.padding(horizontal = 14.dp, vertical = 8.dp),
                            Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
                        ) {
                            Glyph(Icons.Table, size = 14.dp)
                            Label(
                                table.name + if (table.isView) "  (view)" else "", Modifier.weight(1f),
                                if (current) colors.onSecondaryContainer else if (table.isSystem) colors.onSurfaceVariant else colors.onSurface,
                            )
                        }
                    }
                }
                if (databases?.isEmpty() == true) item { Hint("No databases", Modifier.padding(10.dp)) }
            }
        }
    }) {
        Column(Modifier.fillMaxSize()) {
            Bar { Segments(listOf("Data", "SQL"), tab) { tab = it } }
            val target = selected
            when {
                tab == "SQL" -> SqlConsole(state, databases.orEmpty().filter { it.unavailableReason == null }, target?.first) { loadTables(it) }
                target == null -> EmptyState(Icons.Table, "Select a table", "Its rows show up here. Double-click a value to view or edit it.")
                else -> androidx.compose.runtime.key(target.first.name, target.second.name) { TableData(state, target.first, target.second) }
            }
        }
    }
}

@Composable
private fun TableData(state: AppState, db: DbInfo, table: DbTable) = Column(Modifier.fillMaxSize()) {
    var request by remember { mutableStateOf(DbRequest.Rows(db.name, table.name, 0, PAGE_SIZE)) }
    var search by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<DbResult.Rows?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var changes by remember { mutableStateOf(0) }
    var follow by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf<Pair<DbRow, Int>?>(null) }
    val readOnly = db.readOnlyReason ?: if (table.isView) "Views can't be edited" else null

    fun load() {
        val sent = request
        state.request(sent) { reply ->
            if (sent != request) return@request
            when (reply) {
                is DbResult.Rows -> {
                    if (reply.rows.isEmpty() && sent.offset > 0) {
                        request = sent.copy(offset = if (reply.total == 0L) 0 else (reply.total - 1) / PAGE_SIZE * PAGE_SIZE)
                    } else if (reply.rows.any { it.values.size != table.columns.size }) {
                        problem = "The structure of ${table.name} changed. Reload the databases."
                    } else {
                        result = reply
                        problem = null
                    }
                }
                is DbResult.Error -> problem = reply.message
                else -> Unit
            }
        }
    }
    LaunchedEffect(request, changes, table) { load() }
    LaunchedEffect(search) {
        delay(300)
        request = search.ifEmpty { null }.let { if (it == request.search) request else request.copy(search = it, offset = 0) }
    }
    LaunchedEffect(follow) {
        while (follow) {
            delay(2_000)
            load()
        }
    }

    fun modify(change: DbRequest) = state.request(change) { reply ->
        if (reply is DbResult.Error) problem = reply.message else changes++
    }

    val total = result?.total ?: 0
    Bar {
        Field(search, { search = it }, "Search in all columns", Modifier.width(240.dp), icon = Icons.Search)
        IconAction(Icons.Refresh, "Refresh rows") { changes++ }
        Action("Auto-refresh", selected = follow) { follow = !follow }
        Box(Modifier.weight(1f)) { readOnly?.let { Label("Read-only: $it", color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        result?.let {
            Hint(if (total == 0L) "0 rows" else "${request.offset + 1}–${request.offset + it.rows.size} of $total")
        }
        IconAction(Icons.Left, "Previous page", request.offset > 0) { request = request.copy(offset = (request.offset - PAGE_SIZE).coerceAtLeast(0)) }
        IconAction(Icons.Right, "Next page", request.offset + PAGE_SIZE < total) { request = request.copy(offset = request.offset + PAGE_SIZE) }
    }
    problem?.let { Problem(it) }
    Grid(table.columns, result?.rows.orEmpty(), request.orderBy, request.descending, {
        request = when {
            request.orderBy != it.name -> request.copy(orderBy = it.name, descending = false, offset = 0)
            !request.descending -> request.copy(descending = true, offset = 0)
            else -> request.copy(orderBy = null, descending = false, offset = 0)
        }
    }) { row, column -> open = row to column }

    open?.let { (row, index) ->
        val column = table.columns[index]
        val value = row.values[index]
        var full by remember(row, index) { mutableStateOf(value.takeUnless { it.isTruncated || row.key.isEmpty() && it.isTruncated }) }
        LaunchedEffect(row, index) {
            if (value.isTruncated) {
                if (row.key.isEmpty()) full = value else state.request(DbRequest.Cell(db.name, table.name, row.key, column.name)) { reply ->
                    if (reply is DbResult.Cell) full = reply.value else {
                        problem = (reply as? DbResult.Error)?.message
                        open = null
                    }
                }
            }
        }
        val loaded = full ?: return@let
        val editable = readOnly == null && !column.generated && row.key.isNotEmpty()
        ValueDialog(column, loaded, editable, { open = null }, {
            open = null
            modify(DbRequest.Update(db.name, table.name, row.key, column.name, it))
        }) {
            open = null
            modify(DbRequest.Delete(db.name, table.name, listOf(row.key)))
        }
    }
}

@Composable
private fun Problem(text: String) = Text(text, Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp), color = LocalSignals.current.serverError)

@Composable
private fun ValueDialog(column: DbColumn, value: DbValue, editable: Boolean, onClose: () -> Unit, onSave: (DbValue) -> Unit, onDeleteRow: () -> Unit) {
    val original = remember { if (value == DbValue.Null) "" else DbText.plain(value) }
    var text by remember { mutableStateOf(original) }
    var problem by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val json = remember { DbText.isJson(value) }
    Panel("${column.name}  ${column.type.lowercase()}" + if (value == DbValue.Null) "  (NULL)" else "", onClose) {
        if (json) Box(Modifier.fillMaxWidth().height(240.dp)) { TextView(DbText.plain(value), "Formatted", extension = "json", verbatim = true) }
        if (editable) Field(text, { text = it }, if (value == DbValue.Null) "NULL" else "Empty", Modifier.fillMaxWidth().widthIn(min = 200.dp), mono = true, singleLine = false)
        else if (!json) Text(DbText.plain(value), style = smallMono)
        problem?.let { Problem(it) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Action("Copy") { copyText(DbText.plain(value)) }
            if (editable) {
                Action("Set NULL", !column.notNull && value != DbValue.Null) { onSave(DbValue.Null) }
                Action(if (confirmDelete) "Really delete this row?" else "Delete row") { if (confirmDelete) onDeleteRow() else confirmDelete = true }
                Box(Modifier.weight(1f))
                Action("Save", enabled = text != original || value == DbValue.Null, primary = true) {
                    try {
                        onSave(DbText.parse(text, column, value.takeIf { it != DbValue.Null }))
                    } catch (e: IllegalArgumentException) {
                        problem = e.message
                    }
                }
            }
        }
    }
}

@Composable
private fun SqlConsole(state: AppState, databases: List<DbInfo>, preferred: DbInfo?, onModified: (String) -> Unit) = Column(Modifier.fillMaxSize()) {
    var chosen by remember(preferred?.name) { mutableStateOf(preferred?.name) }
    val database = chosen?.takeIf { name -> databases.any { it.name == name } } ?: databases.firstOrNull()?.name
    var running by remember(state.key) { mutableStateOf(false) }
    var result by remember(state.key) { mutableStateOf<DbResult?>(null) }

    fun run() {
        if (database == null || running || state.sql.isBlank()) return
        running = true
        state.request(DbRequest.Execute(database, state.sql, MAX_ROWS)) {
            running = false
            result = it
            if ((it as? DbResult.Executed)?.modified == true) onModified(database)
        }
    }

    Bar {
        Picker(database ?: "No database", databases, option = { Label(it.name) }) { chosen = it.name }
        Action(if (running) "Running…" else "Run", enabled = !running && database != null && state.sql.isNotBlank(), primary = true) { run() }
        Hint("$SHORTCUT_KEY Enter runs it. Statements separated by ; run in one transaction.")
    }
    Split(false, 0.3f, {
        Field(
            state.sql, { state.sql = it }, "SELECT * FROM …",
            Modifier.fillMaxSize().padding(12.dp).onPreviewKeyEvent {
                (it.key == Key.Enter && (it.isMetaPressed || it.isCtrlPressed)).also { run -> if (run && it.type == KeyEventType.KeyDown) run() }
            },
            mono = true, singleLine = false,
        )
    }) {
        Column(Modifier.fillMaxSize()) {
            when (val r = result) {
                is DbResult.Executed -> {
                    Hint(
                        listOfNotNull(
                            r.columns?.let { count(r.rows.size, "row") + if (r.truncated) " (more available, add a LIMIT / OFFSET)" else "" },
                            if (r.changes > 0 || (r.modified && r.columns == null)) count(r.changes, "row") + " changed" else null,
                            if (r.statements > 1) "${r.statements} statements" else null,
                            EntryText.duration(r.durationMs),
                        ).joinToString(" · "),
                        Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                    r.columns?.let { names -> Grid(names.map { DbColumn(it, "") }, r.rows, null, false, {}) { row, column -> copyText(DbText.plain(row.values[column])) } }
                }
                is DbResult.Error -> Problem(r.message)
                else -> Centered("Run a query to see its result. Double-click a value to copy it.")
            }
        }
    }
}

private fun count(n: Int, noun: String) = "$n $noun" + if (n == 1) "" else "s"

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Grid(
    columns: List<DbColumn>, rows: List<DbRow>, orderBy: String?, descending: Boolean, onSort: (DbColumn) -> Unit, onOpen: (DbRow, Int) -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val widths = remember(columns, rows) {
        columns.mapIndexed { i, c ->
            val longest = maxOf(c.name.length + 3, rows.take(50).maxOfOrNull { DbText.display(it.values[i]).length } ?: 0)
            (longest * 8f + 18).coerceIn(60f, 320f).dp
        }
    }
    val across = rememberScrollState()
    val down = rememberLazyListState()
    val width = maxOf(maxWidth, widths.fold(0.dp, Dp::plus))
    var selected by remember(rows) { mutableStateOf<Pair<Int, Int>?>(null) }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().padding(bottom = 9.dp).horizontalScroll(across)) {
        Column(Modifier.width(width).fillMaxHeight()) {
            Row(Modifier.background(colors.surfaceVariant).fillMaxWidth()) {
                columns.forEachIndexed { i, c ->
                    Box(Modifier.width(widths[i]).clickable { onSort(c) }.padding(horizontal = 8.dp, vertical = 5.dp)) {
                        Label((if (c.primaryKey > 0) "⚷ " else "") + c.name + if (c.name != orderBy) "" else if (descending) " ↓" else " ↑", bold = true)
                    }
                }
            }
            Line()
            LazyColumn(Modifier.fillMaxSize(), down) {
                items(rows.size) { r ->
                    Row(Modifier.fillMaxWidth().background(if (r % 2 == 1) colors.surfaceVariant.copy(alpha = 0.5f) else Color.Transparent)) {
                        columns.indices.forEach { c ->
                            val value = rows[r].values[c]
                            Box(
                                Modifier.width(widths[c]).background(if (selected == r to c) colors.secondaryContainer else Color.Transparent)
                                    .combinedClickable(onDoubleClick = { onOpen(rows[r], c) }) { selected = r to c }.padding(horizontal = 8.dp, vertical = 4.dp),
                            ) { Label(DbText.display(value), color = if (value == DbValue.Null) colors.onSurfaceVariant else Color.Unspecified, mono = value is DbValue.Blob) }
                        }
                    }
                }
            }
        }
    }
    VerticalScrollbar(rememberScrollbarAdapter(down), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    HorizontalScrollbar(rememberScrollbarAdapter(across), Modifier.align(Alignment.BottomCenter).fillMaxWidth())
}
