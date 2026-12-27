package np.com.manjultamrakar.peephole.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import np.com.manjultamrakar.peephole.desktop.resources.Res

internal class Project(val name: String, val version: String, val license: String, val textFile: String, val details: String)

private suspend fun readLicenseFile(name: String) = Res.readBytes("files/licenses/$name").decodeToString()

internal suspend fun loadProjects(): List<Project> = readLicenseFile("index.tsv").lines().filter { it.isNotEmpty() }.map { line ->
    val (name, version, license, textFile, details) = line.split('\t')
    Project(name, version, license, textFile, details)
}

internal suspend fun loadLicenseText(project: Project): String = readLicenseFile("${project.textFile}.txt")

@Composable
fun LicensesScreen() {
    val projects by produceState(emptyList<Project>()) { value = loadProjects() }
    var chosen by remember { mutableStateOf<Project?>(null) }
    val current = chosen ?: projects.firstOrNull() ?: return
    Split(true, 0.42f, { ProjectList(projects, current) { chosen = it } }) { key(current) { LicenseText(current) } }
}

@Composable
private fun ProjectList(projects: List<Project>, current: Project, onSelect: (Project) -> Unit) = Box(Modifier.fillMaxSize()) {
    val colors = MaterialTheme.colorScheme
    val list = rememberLazyListState()
    val (app, others) = projects.partition { it.name == "Peephole" }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        listOf("This app" to app, "Made with" to others).forEach { (title, group) ->
            item { GroupTitle(title, Modifier.padding(top = 6.dp, bottom = 6.dp)) }
            itemsIndexed(group) { index, project ->
                val selected = project === current
                Row(
                    Modifier.fillMaxWidth().clip(groupShape(index, group.size)).background(if (selected) colors.secondaryContainer else colors.surfaceVariant)
                        .selectable(selected) { onSelect(project) }.heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 9.dp),
                    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Title(project.name)
                        val more = listOf(project.version, project.details).filter { it.isNotEmpty() }.joinToString(" · ")
                        if (more.isNotEmpty()) Label(more, color = colors.onSurfaceVariant)
                    }
                    Label(project.license, Modifier.widthIn(max = 230.dp), colors.primary)
                }
            }
        }
    }
    VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
}

@Composable
private fun LicenseText(project: Project) = Column(Modifier.fillMaxSize()) {
    val text by produceState("") { value = loadLicenseText(project) }
    val paragraphs = remember(text) { text.trim('\n').split("\n\n") }
    val list = rememberLazyListState()
    Bar {
        Column(Modifier.weight(1f)) {
            Title(project.name)
            Hint(listOf(project.license, project.details).filter { it.isNotEmpty() }.joinToString(" · "))
        }
        Action("Copy") { copyText(text) }
    }
    Box(Modifier.fillMaxSize()) {
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(16.dp)) {
                items(paragraphs) { Text(it, Modifier.padding(bottom = 12.dp), style = smallMono) }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}
