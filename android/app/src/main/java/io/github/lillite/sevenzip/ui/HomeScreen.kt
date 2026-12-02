package io.github.lillite.sevenzip.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lillite.sevenzip.AppModel
import io.github.lillite.sevenzip.R
import java.io.File
import java.util.Date

@Composable
fun HomeScreen(m: AppModel, access: AccessRequester) {
    val ctx = LocalContext.current
    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { m.openUri(it) }
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { list ->
        if (list.isNotEmpty()) m.compressUris(list)
    }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 16.dp),
            )
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ActionCard(
                    Modifier.weight(1f), Icons.Outlined.FolderOpen, stringResource(R.string.home_open),
                    MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer,
                ) { openDoc.launch(arrayOf("*/*")) }
                ActionCard(
                    Modifier.weight(1f), Icons.Outlined.Archive, stringResource(R.string.home_compress),
                    MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                ) {
                    if (m.hasAccess) {
                        m.tab = 1
                    } else pickMany.launch(arrayOf("*/*"))
                }
            }
        }
        if (!m.hasAccess) {
            item { AccessCard(access) }
        }
        item {
            Text(
                stringResource(R.string.home_recent),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
            )
        }
        if (m.recents.isEmpty()) {
            item {
                Text(
                    stringResource(R.string.home_norecent),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(m.recents, key = { it.path }) { f ->
            RecentRow(m, f, sub = listOfNotNull(
                f.parentFile?.name,
                sizeText(ctx, f.length()),
                dateText(Date(f.lastModified())),
            ).joinToString(" · "))
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun RecentRow(m: AppModel, f: File, sub: String) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { m.open(f) },
        leadingContent = { Badge(f.name) },
        headlineContent = { Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Outlined.MoreVert, stringResource(R.string.more))
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.show_folder)) },
                        onClick = { menu = false; f.parentFile?.let { m.showFolder(it) } },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.remove_recent)) },
                        onClick = { menu = false; m.removeRecent(f) },
                    )
                }
            }
        },
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ActionCard(
    modifier: Modifier, icon: ImageVector, label: String, bg: Color, fg: Color, onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = bg, contentColor = fg),
    ) {
        Column(Modifier.padding(16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Icon(icon, null)
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, minLines = 2)
        }
    }
}

@Composable
fun AccessCard(access: AccessRequester) {
    Card(
        modifier = Modifier.padding(16.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.access_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.access_msg),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = { access.request() }) { Text(stringResource(R.string.access_button)) }
        }
    }
}
