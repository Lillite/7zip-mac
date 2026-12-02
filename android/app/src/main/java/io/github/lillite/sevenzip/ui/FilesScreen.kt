package io.github.lillite.sevenzip.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lillite.sevenzip.AppModel
import io.github.lillite.sevenzip.R
import io.github.lillite.sevenzip.Storage
import io.github.lillite.sevenzip.isArchive
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(m: AppModel, access: AccessRequester) {
    val ctx = LocalContext.current
    if (!m.hasAccess) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(title = { Text(stringResource(R.string.nav_files)) })
            AccessCard(access)
        }
        return
    }
    val volumes = remember { listOf(Storage.root) + Storage.volumes(ctx) }
    val atRoot = volumes.any { it == m.cwd }
    val selecting = m.fileSelection.isNotEmpty()
    var menu by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            navigationIcon = {
                if (selecting) {
                    IconButton(onClick = { m.fileSelection = emptySet() }) {
                        Icon(Icons.Outlined.Close, stringResource(R.string.cancel))
                    }
                } else if (!atRoot) {
                    IconButton(onClick = { m.filesUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_up))
                    }
                }
            },
            title = {
                if (selecting) {
                    Text(stringResource(R.string.selected_n, m.fileSelection.size))
                } else {
                    Column {
                        Text(
                            if (atRoot) volumeName(m.cwd) else m.cwd.name,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (!atRoot) {
                            Text(
                                m.cwd.path.removePrefix(Storage.root.path).ifEmpty { "/" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            },
            actions = {
                if (selecting) {
                    TextButton(onClick = { m.fileSelection = m.files.toSet() }) {
                        Text(stringResource(R.string.select_all))
                    }
                } else {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.show_hidden)) },
                                leadingIcon = { Checkbox(checked = m.showHidden, onCheckedChange = null) },
                                onClick = { menu = false; m.toggleHidden() },
                            )
                        }
                    }
                }
            },
        )
        if (atRoot && volumes.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(volumes) { v ->
                    FilterChip(
                        selected = v == m.cwd,
                        onClick = { m.showFolder(v) },
                        label = { Text(volumeName(v)) },
                        leadingIcon = {
                            Icon(if (v == Storage.root) Icons.Outlined.PhoneAndroid else Icons.Outlined.SdCard, null)
                        },
                    )
                }
            }
        }
        Box(Modifier.weight(1f)) {
            if (m.files.isEmpty()) {
                Text(
                    stringResource(R.string.empty_folder),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(m.files, key = { it.path }) { f ->
                    val sel = f in m.fileSelection
                    val sub = if (f.isDirectory) {
                        dateText(Date(f.lastModified()))
                    } else {
                        sizeText(ctx, f.length()) + " · " + dateText(Date(f.lastModified()))
                    }
                    ListItem(
                        modifier = Modifier.combinedClickable(
                            onClick = { m.tapFile(f) },
                            onLongClick = { m.toggleFile(f) },
                        ),
                        colors = if (sel) ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        ) else ListItemDefaults.colors(),
                        leadingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (selecting) Checkbox(checked = sel, onCheckedChange = { m.toggleFile(f) })
                                if (!f.isDirectory && isArchive(f.name)) Badge(f.name)
                                else IconTile(iconFor(f.name, f.isDirectory))
                            }
                        },
                        headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(sub, maxLines = 1) },
                    )
                }
            }
        }
        if (selecting) {
            val sel = m.fileSelection.toList()
            val allArchives = sel.all { it.isFile && isArchive(it.name) }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (allArchives) {
                        FilledTonalButton(onClick = { m.extractHere(sel) }) {
                            Icon(Icons.Outlined.Unarchive, null)
                            Text(" " + stringResource(R.string.extract_here))
                        }
                    }
                    FilledTonalButton(onClick = { m.compressSelection() }) {
                        Icon(Icons.Outlined.Archive, null)
                        Text(" " + stringResource(R.string.compress))
                    }
                }
            }
        }
    }
}

@Composable
private fun volumeName(f: java.io.File): String =
    if (f == Storage.root) stringResource(R.string.internal_storage) else f.name
