package io.github.lillite.sevenzip.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Share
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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lillite.sevenzip.AppModel
import io.github.lillite.sevenzip.Dialog
import io.github.lillite.sevenzip.Entry
import io.github.lillite.sevenzip.R
import io.github.lillite.sevenzip.Sort
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ArchiveScreen(m: AppModel, snackHost: SnackbarHostState) {
    val ctx = LocalContext.current
    val archive = m.archive ?: return
    val selecting = m.selection.isNotEmpty()
    var sortMenu by remember { mutableStateOf(false) }
    val list = m.visible
    val listState = rememberLazyListState()
    LaunchedEffect(m.currentPath) { listState.scrollToItem(0) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackHost) },
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (selecting) {
                        IconButton(onClick = { m.selection = emptySet() }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.cancel))
                        }
                    } else {
                        IconButton(onClick = { m.closeArchive() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close))
                        }
                    }
                },
                title = {
                    val q = m.search
                    when {
                        selecting -> Text(stringResource(R.string.selected_n, m.selection.size))
                        q != null -> {
                            val focus = remember { FocusRequester() }
                            LaunchedEffect(Unit) { focus.requestFocus() }
                            TextField(
                                value = q,
                                onValueChange = { m.search = it },
                                placeholder = { Text(stringResource(R.string.search)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                ),
                                modifier = Modifier.focusRequester(focus),
                            )
                        }
                        else -> Text(archive.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                actions = {
                    if (selecting) {
                        IconButton(onClick = { m.selectAll() }) {
                            Icon(Icons.Outlined.SelectAll, stringResource(R.string.select_all))
                        }
                    } else if (m.search != null) {
                        IconButton(onClick = { m.search = null }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.cancel))
                        }
                    } else {
                        IconButton(onClick = { m.search = "" }) {
                            Icon(Icons.Outlined.Search, stringResource(R.string.search))
                        }
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.sort))
                            DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                                listOf(Sort.Name to R.string.col_name, Sort.Size to R.string.col_size,
                                    Sort.Date to R.string.col_modified).forEach { (s, label) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(label)) },
                                        leadingIcon = { RadioButton(selected = m.sort == s, onClick = null) },
                                        onClick = { m.sort = s; sortMenu = false },
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { m.dialog = Dialog.Info }) {
                            Icon(Icons.Outlined.Info, stringResource(R.string.tb_info))
                        }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = false,
                    onClick = { m.dialog = Dialog.Extract },
                    icon = { Icon(Icons.Outlined.Unarchive, null) },
                    label = { Text(stringResource(R.string.tb_extract)) },
                )
                NavigationBarItem(
                    selected = false,
                    enabled = selecting,
                    onClick = { m.shareSelection() },
                    icon = { Icon(Icons.Outlined.Share, null) },
                    label = { Text(stringResource(R.string.share)) },
                )
                NavigationBarItem(
                    selected = false,
                    onClick = { m.test() },
                    icon = { Icon(Icons.AutoMirrored.Outlined.FactCheck, null) },
                    label = { Text(stringResource(R.string.tb_test)) },
                )
                NavigationBarItem(
                    selected = false,
                    enabled = selecting && m.canDelete,
                    onClick = { m.dialog = Dialog.ConfirmDelete },
                    icon = { Icon(Icons.Outlined.Delete, null) },
                    label = { Text(stringResource(R.string.tb_delete)) },
                )
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                if (m.search == null) {
                    item(key = "__crumbs") { Crumbs(m, archive.name) }
                }
                items(list, key = { it.path }) { e ->
                    EntryRow(m, e, selecting)
                }
            }
            if (list.isEmpty() && !m.busy) {
                Text(
                    stringResource(if (m.search != null) R.string.no_results else R.string.empty_folder),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Crumbs(m: AppModel, archiveName: String) {
    val parts = if (m.currentPath.isEmpty()) emptyList() else m.currentPath.split('/')
    val state = rememberLazyListState()
    LaunchedEffect(parts.size) { state.scrollToItem(parts.size) }
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            FilterChip(
                selected = parts.isEmpty(),
                onClick = { m.goTo("") },
                label = { Text(archiveName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
        items(parts.size) { i ->
            FilterChip(
                selected = i == parts.lastIndex,
                onClick = { m.goTo(parts.take(i + 1).joinToString("/")) },
                label = { Text(parts[i], maxLines = 1) },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(m: AppModel, e: Entry, selecting: Boolean) {
    val ctx = LocalContext.current
    val sel = e.path in m.selection
    val sub = if (e.isFolder) {
        val n = m.children[e.path]?.size ?: 0
        stringResource(R.string.items_n, n)
    } else {
        buildList {
            e.size?.let { add(sizeText(ctx, it)) }
            e.ratio?.let { add(ctx.getString(R.string.ratio_n, (it * 100).roundToInt())) }
            e.modified?.let { add(dateText(it)) }
        }.joinToString(" · ")
    }
    ListItem(
        modifier = Modifier.combinedClickable(
            onClick = { m.tapEntry(e) },
            onLongClick = { m.toggle(e) },
        ),
        colors = if (sel) ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        else ListItemDefaults.colors(),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selecting) Checkbox(checked = sel, onCheckedChange = { m.toggle(e) })
                IconTile(iconFor(e.name, e.isFolder))
            }
        },
        headlineContent = { Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = if (e.encrypted) {
            { Icon(Icons.Outlined.Lock, stringResource(R.string.encrypted)) }
        } else null,
    )
}
