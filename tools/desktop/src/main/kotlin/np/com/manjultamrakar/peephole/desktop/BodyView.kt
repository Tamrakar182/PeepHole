package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.peephole.engine.format.BodyText
import np.com.manjultamrakar.peephole.protocol.Body

internal class Lines(formatted: BodyText.Formatted) {
    val text = formatted.text
    val colored = formatted.extension == "json" || formatted.extension == "graphql"
    val lines: List<String> = text.split('\n')

    val blocks: Map<Int, Int>

    init {
        val starts = IntArray(lines.size)
        for (i in 1 until lines.size) starts[i] = starts[i - 1] + lines[i - 1].length + 1
        fun lineAt(offset: Int) = starts.binarySearch(offset).let { if (it < 0) -it - 2 else it }
        blocks = formatted.folds().associate { lineAt(it.start) to lineAt(it.end - 1) }
    }

    fun visible(collapsed: Set<Int>): List<Int> = buildList {
        var i = 0
        while (i < lines.size) {
            add(i)
            i = if (i in collapsed) blocks.getValue(i) + 1 else i + 1
        }
    }

    fun shown(line: Int, collapsed: Boolean): String =
        if (collapsed) lines[line] + " … " + lines[blocks.getValue(line)].trim() else lines[line].let { if (it.length > MAX_LINE) it.take(MAX_LINE) + " … (long line, copy to see all)" else it }

    private companion object {
        const val MAX_LINE = 10_000
    }
}

@Composable
fun BodyView(body: Body?, emptyText: String, copyAll: Pair<String, () -> String?>? = null) {
    val description = remember(body, emptyText) { BodyText.describe(body, emptyText) }
    TextView(description.text, description.meta, description.contentType, copyAll = copyAll)
}

@Composable
fun TextView(
    text: String, meta: String? = null, contentType: String? = null, extension: String? = null, verbatim: Boolean = false,
    copyAll: Pair<String, () -> String?>? = null,
) = Column(Modifier.fillMaxSize()) {
    val formatted = remember(text, contentType, extension) { BodyText.format(text, contentType, extension, verbatim = verbatim) }
    val lines = remember(formatted) { Lines(formatted) }
    var collapsed by remember(lines) { mutableStateOf(emptySet<Int>()) }
    var find by remember { mutableStateOf("") }
    val hits = remember(lines, find) { if (find.isEmpty()) emptyList() else lines.lines.indices.filter { lines.lines[it].contains(find, ignoreCase = true) } }
    var hit by remember(lines, find) { mutableIntStateOf(0) }
    val visible = remember(lines, collapsed) { lines.visible(collapsed) }
    val list = rememberLazyListState()

    LaunchedEffect(lines) { list.scrollToItem(0) }
    LaunchedEffect(hits, hit) {
        val target = hits.getOrNull(hit) ?: return@LaunchedEffect
        collapsed = collapsed.filterTo(HashSet()) { target !in it + 1..lines.blocks.getValue(it) }
        list.scrollToItem((lines.visible(collapsed).indexOf(target) - 3).coerceAtLeast(0))
    }

    Bar {
        Hint(listOfNotNull(meta?.ifEmpty { null }, formatted.note).joinToString(" · "), Modifier.weight(1f))
        if (hits.isNotEmpty()) {
            Hint("${hit + 1}/${hits.size}")
            IconAction(Icons.Up, "Previous match") { hit = (hit + hits.size - 1) % hits.size }
            IconAction(Icons.Down, "Next match") { hit = (hit + 1) % hits.size }
        } else if (find.isNotEmpty()) Hint("Not found")
        Field(find, { find = it }, "Find", Modifier.width(150.dp), icon = Icons.Search)
        if (lines.blocks.isNotEmpty()) {
            if (collapsed.isEmpty()) Action("Collapse") { collapsed = lines.blocks.keys - 0 } else Action("Expand") { collapsed = emptySet() }
        }
        Action("Copy") { copyText(formatted.text) }
        copyAll?.let { (title, render) -> Action(title) { render()?.let(::copyText) } }
    }
    Box(Modifier.fillMaxSize()) {
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), list) {
                items(visible.size, key = { visible[it] }) { index ->
                    val line = visible[index]
                    BodyLine(lines, line, line in collapsed, find, hits.getOrNull(hit) == line) {
                        collapsed = if (line in collapsed) collapsed - line else collapsed + line
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun BodyLine(lines: Lines, line: Int, collapsed: Boolean, find: String, current: Boolean, onToggle: () -> Unit) {
    val signals = LocalSignals.current
    val colors = MaterialTheme.colorScheme
    val mark = colors.primary.copy(alpha = if (current) 0.55f else 0.25f)
    val text = remember(lines, line, collapsed, find, current, signals) { highlight(lines.shown(line, collapsed), lines.colored, signals, find, mark) }
    val foldable = line in lines.blocks
    Row(Modifier.fillMaxWidth()) {
        DisableSelection {
            Row(if (foldable) Modifier.clickable(onClick = onToggle) else Modifier) {
                Text("${line + 1}", Modifier.width(44.dp), color = colors.onSurfaceVariant.copy(alpha = 0.7f), textAlign = TextAlign.End, style = smallMono)
                Text(if (!foldable) "" else if (collapsed) "▸" else "▾", Modifier.width(18.dp), color = colors.onSurfaceVariant, textAlign = TextAlign.Center, style = smallMono)
            }
        }
        Text(text, Modifier.weight(1f), style = smallMono)
    }
}

private val TOKENS = Regex("\"(?:\\\\.|[^\"\\\\])*\"?(\\s*:)?|-?\\b\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?\\b|\\b(?:true|false|null|query|mutation|subscription|fragment|on)\\b|\\$\\w+")

internal fun highlight(line: String, colored: Boolean, signals: SignalColors, find: String, mark: Color): AnnotatedString = buildAnnotatedString {
    append(line)
    if (colored) {
        for (token in TOKENS.findAll(line)) {
            val color = when {
                token.groups[1] != null || token.value.startsWith("$") -> signals.name
                token.value.startsWith("\"") -> signals.string
                token.value[0].isDigit() || token.value[0] == '-' -> signals.number
                else -> signals.keyword
            }
            addStyle(SpanStyle(color = color), token.range.first, token.range.last + 1)
        }
    }
    if (find.isNotEmpty()) {
        var at = line.indexOf(find, ignoreCase = true)
        while (at >= 0) {
            addStyle(SpanStyle(background = mark), at, at + find.length)
            at = line.indexOf(find, at + find.length, ignoreCase = true)
        }
    }
}

@Composable
fun Pairs(rows: List<Pair<String, String>>, emptyText: String) {
    if (rows.isEmpty()) return Centered(emptyText)
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize().padding(end = 10.dp), list, contentPadding = PaddingValues(start = 12.dp, end = 2.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(rows.size) {
                    PairRow(rows[it], Modifier.clip(groupShape(it, rows.size, 18.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(vertical = 4.dp))
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@Composable
private fun PairRow(row: Pair<String, String>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
    Text(row.first, Modifier.width(170.dp).padding(end = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(row.second, Modifier.weight(1f))
}

@Composable
fun HeadersSection(rows: List<Pair<String, String>>, open: Boolean, onToggle: () -> Unit) = Column {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = rows.isNotEmpty(), role = Role.Button, onClick = onToggle).padding(horizontal = 12.dp, vertical = 7.dp),
        Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
    ) {
        Glyph(if (open && rows.isNotEmpty()) Icons.Down else Icons.Right, size = 14.dp)
        Label(if (rows.isEmpty()) "No headers" else "Headers", bold = rows.isNotEmpty())
        if (rows.isNotEmpty()) Hint("${rows.size}")
    }
    if (open && rows.isNotEmpty()) {
        val scroll = rememberScrollState()
        Box(Modifier.heightIn(max = 180.dp)) {
            SelectionContainer {
                Column(Modifier.verticalScroll(scroll).padding(end = 10.dp, bottom = 6.dp)) { rows.forEach { PairRow(it) } }
            }
            Box(Modifier.matchParentSize(), Alignment.CenterEnd) { VerticalScrollbar(rememberScrollbarAdapter(scroll), Modifier.fillMaxHeight()) }
        }
    }
    Line()
}
