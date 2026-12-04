package com.listen.app.blacklist

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOff
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.listen.app.theme.tabular
import com.listen.app.ui.EmptyState
import com.listen.app.ui.LocalActions
import com.listen.app.ui.LocalAppGraph
import com.listen.app.ui.LocalContentBottom
import com.listen.app.ui.ScreenHeader
import com.listen.app.ui.songCount
import com.listen.domain.BlacklistRule
import com.listen.domain.FolderPath
import com.listen.domain.LibrarySnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class RuleRow(val rule: BlacklistRule, val hiddenCount: Int)

/** A device folder with everything indexed in it; [hiddenBy] is the folder rule covering it, if any. */
private data class FolderRow(val folder: FolderPath, val trackCount: Int, val hiddenBy: BlacklistRule.Folder?)

private class BlacklistModel(val rules: List<RuleRow>, val folders: List<FolderRow>) {
    companion object {
        val Empty = BlacklistModel(emptyList(), emptyList())

        fun of(snapshot: LibrarySnapshot): BlacklistModel {
            val hiddenBy = snapshot.hidden.groupingBy { it.by }.eachCount()
            val folderRules = snapshot.rules.filterIsInstance<BlacklistRule.Folder>()
            val counts = HashMap<FolderPath, Int>()
            for (track in snapshot.visible) counts.merge(track.path.folder, 1, Int::plus)
            for (hidden in snapshot.hidden) counts.merge(hidden.track.path.folder, 1, Int::plus)
            val folders = counts.entries
                .map { (folder, n) -> FolderRow(folder, n, folderRules.firstOrNull { folder.raw.startsWith(it.folder.raw) }) }
                .sortedBy { it.folder.raw.lowercase() }
            return BlacklistModel(snapshot.rules.map { RuleRow(it, hiddenBy[it] ?: 0) }, folders)
        }
    }
}

fun FolderPath.label(): String {
    val path = relativePath.trimEnd('/')
    val volumeName = if (volume == "external_primary") "Internal storage" else volume
    return if (path.isEmpty()) volumeName else path
}

@Composable
fun BlacklistScreen(onBack: () -> Unit) {
    val graph = LocalAppGraph.current
    val actions = LocalActions.current
    val snapshot by graph.library.snapshot.collectAsStateWithLifecycle()
    val model by produceState(BlacklistModel.Empty, snapshot) { value = withContext(Dispatchers.Default) { BlacklistModel.of(snapshot) } }
    var tab by rememberSaveable { mutableIntStateOf(0) }

    fun restore(rule: BlacklistRule) = actions.launch {
        library.restore(listOf(rule))
        "Restored"
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Blacklist", subtitle = "${songCount(snapshot.hidden.size)} hidden", onBack = onBack)
        PrimaryTabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Active rules (${model.rules.size})") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Device folders") })
        }
        val bottom = PaddingValues(bottom = LocalContentBottom.current)
        when (tab) {
            0 -> if (model.rules.isEmpty()) {
                EmptyState(
                    Icons.Rounded.VisibilityOff,
                    "Nothing is hidden",
                    "Blacklist songs from Songs with a long-press, or hide whole folders from Device folders. Files are never deleted.",
                )
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = bottom) {
                    item(key = "all") {
                        TextButton(onClick = {
                            val rules = snapshot.rules
                            actions.launch {
                                library.restore(rules)
                                "Restored everything"
                            }
                        }, modifier = Modifier) { Text("Restore all") }
                    }
                    items(model.rules, key = { it.rule.toString() }) { row ->
                        val (icon, title, detail) = when (val rule = row.rule) {
                            is BlacklistRule.File -> Triple(Icons.AutoMirrored.Rounded.InsertDriveFile, rule.path.fileName, rule.path.folder.label())
                            is BlacklistRule.Folder -> Triple(Icons.Rounded.FolderOff, rule.folder.label(), "Folder · ${songCount(row.hiddenCount)} hidden")
                        }
                        ListItem(
                            headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            supportingContent = { Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.tabular()) },
                            leadingContent = { Icon(icon, contentDescription = null) },
                            trailingContent = { FilledTonalButton(onClick = { restore(row.rule) }) { Text("Restore") } },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = bottom) {
                items(model.folders, key = { it.folder.raw }) { row ->
                    val hidden = row.hiddenBy
                    ListItem(
                        headlineContent = { Text(row.folder.label(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                when {
                                    hidden == null -> songCount(row.trackCount)
                                    hidden.folder == row.folder -> "Hidden · ${songCount(row.trackCount)}"
                                    else -> "Hidden by ${hidden.folder.label()}"
                                },
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        leadingContent = {
                            Icon(
                                if (hidden == null) Icons.Rounded.Folder else Icons.Rounded.FolderOff,
                                contentDescription = null,
                                tint = if (hidden == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                            )
                        },
                        trailingContent = {
                            if (hidden == null) {
                                OutlinedButton(onClick = {
                                    actions.launchUndoable(
                                        message = "Hid ${row.folder.label()}",
                                        undo = { library.restore(listOf(BlacklistRule.Folder(row.folder))) },
                                    ) { library.blacklist(listOf(BlacklistRule.Folder(row.folder))) }
                                }) { Text("Hide") }
                            } else {
                                FilledTonalButton(onClick = { restore(hidden) }) { Text("Restore") }
                            }
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        }
    }
}
