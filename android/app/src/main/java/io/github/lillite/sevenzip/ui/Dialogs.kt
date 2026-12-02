package io.github.lillite.sevenzip.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import io.github.lillite.sevenzip.AppModel
import io.github.lillite.sevenzip.CompressOptions
import io.github.lillite.sevenzip.Dialog
import io.github.lillite.sevenzip.ExtractOptions
import io.github.lillite.sevenzip.Format
import io.github.lillite.sevenzip.Overwrite
import io.github.lillite.sevenzip.R
import io.github.lillite.sevenzip.Storage
import io.github.lillite.sevenzip.levels
import io.github.lillite.sevenzip.splitSizes
import java.io.File
import kotlin.math.roundToInt

@Composable
fun Dialogs(m: AppModel) {
    when (val d = m.dialog) {
        null -> {}
        is Dialog.Compress -> CompressSheet(m, d)
        Dialog.Extract -> ExtractSheet(m)
        is Dialog.Password -> PasswordDialog(m, d.wrong)
        Dialog.Progress -> ProgressDialog(m)
        Dialog.Info -> InfoDialog(m)
        Dialog.ConfirmDelete -> AlertDialog(
            onDismissRequest = { m.dialog = null },
            title = { Text(stringResource(R.string.del_confirm, m.selection.size)) },
            text = { Text(stringResource(R.string.del_msg)) },
            confirmButton = {
                TextButton(onClick = { m.dialog = null; m.deleteSelected() }) {
                    Text(stringResource(R.string.tb_delete))
                }
            },
            dismissButton = { TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
        Dialog.License -> LicenseDialog(m)
        is Dialog.Message -> MessageDialog(m, stringResource(d.title), d.text)
        is Dialog.MessageRes -> MessageDialog(m, stringResource(d.title), stringResource(d.text))
        is Dialog.Confirm -> AlertDialog(
            onDismissRequest = { m.dialog = null },
            title = { Text(stringResource(d.title)) },
            text = { Text(stringResource(d.text)) },
            confirmButton = {
                TextButton(onClick = { m.dialog = null; d.onConfirm() }) { Text(stringResource(R.string.open)) }
            },
            dismissButton = { TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun MessageDialog(m: AppModel, title: String, text: String) {
    AlertDialog(
        onDismissRequest = { m.dialog = null },
        title = { Text(title) },
        text = { Text(text, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.ok)) } },
    )
}

/** Field showing a destination folder, with a button that opens the system folder picker. */
@Composable
private fun FolderField(label: String, dir: File, onPick: (File) -> Unit) {
    var error by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val f = Storage.pathFromTree(uri)
            if (f != null) { onPick(f); error = false } else error = true
        }
    }
    OutlinedTextField(
        value = dir.path.removePrefix(Storage.root.path + "/"),
        onValueChange = {},
        readOnly = true,
        label = { Text(label) },
        singleLine = true,
        isError = error,
        supportingText = if (error) {
            { Text(stringResource(R.string.err_folder)) }
        } else null,
        trailingIcon = {
            IconButton(onClick = { pick.launch(null) }) { Icon(Icons.Outlined.Folder, stringResource(R.string.add_choose)) }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = { show = !show }) {
                Icon(if (show) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null)
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CompressSheet(m: AppModel, d: Dialog.Compress) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val first = d.files.first()
    val defaultName = if (d.files.size == 1) first.nameWithoutExtension.ifEmpty { first.name }
    else (first.parentFile?.name ?: "archive")
    var name by remember { mutableStateOf(defaultName) }
    var dir by remember { mutableStateOf(d.dir) }
    var format by remember { mutableStateOf(Format.SevenZ) }
    var level by remember { mutableFloatStateOf(2f) }
    var password by remember { mutableStateOf("") }
    var encryptNames by remember { mutableStateOf(true) }
    var split by remember { mutableStateOf("") }
    var splitMenu by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = { m.dialog = null }, sheetState = sheet) {
        Column(
            Modifier.padding(horizontal = 24.dp).verticalScroll(rememberScrollState()).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.add_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.items_n, d.files.size) + " · " +
                    d.files.take(3).joinToString(", ") { it.name } + if (d.files.size > 3) "…" else "",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text(stringResource(R.string.add_name)) },
                suffix = { Text("." + format.ext) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            FolderField(stringResource(R.string.add_location), dir) { dir = it }
            Text(stringResource(R.string.add_format), style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Format.entries.forEachIndexed { i, f ->
                    SegmentedButton(
                        selected = format == f,
                        onClick = { format = f },
                        shape = SegmentedButtonDefaults.itemShape(i, Format.entries.size),
                    ) { Text(f.id) }
                }
            }
            if (format != Format.Tar) {
                val li = level.roundToInt().coerceIn(0, levels.lastIndex)
                Text(
                    stringResource(R.string.add_level) + " : " + stringResource(levels[li].second),
                    style = MaterialTheme.typography.labelLarge,
                )
                Slider(value = level, onValueChange = { level = it }, valueRange = 0f..4f, steps = 3)
                PasswordField(password, { password = it }, stringResource(R.string.add_password))
                if (format == Format.SevenZ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.add_encnames), Modifier.weight(1f))
                        Switch(checked = encryptNames, onCheckedChange = { encryptNames = it }, enabled = password.isNotEmpty())
                    }
                }
            }
            ExposedDropdownMenuBox(expanded = splitMenu, onExpandedChange = { splitMenu = it }) {
                OutlinedTextField(
                    value = splitSizes.first { it.first == split }.second.ifEmpty { stringResource(R.string.split_none) },
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.add_split)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = splitMenu) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(expanded = splitMenu, onDismissRequest = { splitMenu = false }) {
                    splitSizes.forEach { (arg, label) ->
                        DropdownMenuItem(
                            text = { Text(label.ifEmpty { stringResource(R.string.split_none) }) },
                            onClick = { split = arg; splitMenu = false },
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.cancel)) }
                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        m.dialog = null
                        m.compress(
                            CompressOptions(
                                dir = dir, name = name, format = format,
                                level = levels[level.roundToInt().coerceIn(0, levels.lastIndex)].first,
                                password = if (format == Format.Tar) "" else password,
                                encryptNames = encryptNames, split = split,
                            ),
                            d.files,
                        )
                    },
                ) {
                    Icon(Icons.Outlined.Archive, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.add_go))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtractSheet(m: AppModel) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var dest by remember { mutableStateOf(m.defaultExtractDestination()) }
    var onlySel by remember { mutableStateOf(m.selection.isNotEmpty()) }
    var overwrite by remember { mutableStateOf(Overwrite.Rename) }
    var password by remember { mutableStateOf("") }
    val askPw = m.password == null && m.allEntries.any { it.encrypted }

    ModalBottomSheet(onDismissRequest = { m.dialog = null }, sheetState = sheet) {
        Column(
            Modifier.padding(horizontal = 24.dp).verticalScroll(rememberScrollState()).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.ext_title), style = MaterialTheme.typography.headlineSmall)
            FolderField(stringResource(R.string.ext_dest), dest) { dest = File(it, dest.name) }
            OutlinedTextField(
                value = dest.name,
                onValueChange = { v -> dest = File(dest.parentFile, v.replace('/', '_')) },
                isError = dest.name.isBlank() || dest.name == "." || dest.name == "..",
                label = { Text(stringResource(R.string.ext_folder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (m.selection.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = onlySel, onCheckedChange = { onlySel = it })
                    Text(stringResource(R.string.ext_selection_n, m.selection.size))
                }
            }
            Text(stringResource(R.string.ext_exists), style = MaterialTheme.typography.labelLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Overwrite.entries.forEachIndexed { i, o ->
                    SegmentedButton(
                        selected = overwrite == o,
                        onClick = { overwrite = o },
                        shape = SegmentedButtonDefaults.itemShape(i, Overwrite.entries.size),
                    ) { Text(stringResource(o.short), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
            }
            if (askPw) PasswordField(password, { password = it }, stringResource(R.string.ext_password_ph))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.cancel)) }
                Button(enabled = Storage.safeName(dest.name, "") == dest.name, onClick = {
                    m.dialog = null
                    m.extract(ExtractOptions(dest, onlySel && m.selection.isNotEmpty(), overwrite, password))
                }) {
                    Icon(Icons.Outlined.Unarchive, null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.tb_extract))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PasswordDialog(m: AppModel, wrong: Boolean) {
    var pw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { m.cancelPassword() },
        title = { Text(stringResource(R.string.pw_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(if (wrong) R.string.pw_wrong else R.string.pw_msg),
                    color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                PasswordField(pw, { pw = it }, stringResource(R.string.add_password))
            }
        },
        confirmButton = {
            TextButton(enabled = pw.isNotEmpty(), onClick = { m.submitPassword(pw) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onClick = { m.cancelPassword() }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ProgressDialog(m: AppModel) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    AlertDialog(
        onDismissRequest = {},
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        icon = { Icon(Icons.Outlined.Unarchive, null) },
        title = { Text(stringResource(m.progressTitle)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(m.progressDetail.ifEmpty { " " }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator(progress = { m.progress }, modifier = Modifier.fillMaxWidth())
                Text(
                    "${(m.progress * 100).roundToInt()} %",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            OutlinedButton(onClick = { m.cancelJob() }) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
private fun InfoDialog(m: AppModel) {
    val ctx = LocalContext.current
    val rows = buildList {
        add(stringResource(R.string.info_files) to m.fileCount.toString())
        add(stringResource(R.string.info_folders) to m.folderCount.toString())
        add(stringResource(R.string.info_size) to sizeText(ctx, m.totalSize))
        m.archive?.let { add(stringResource(R.string.info_packed) to sizeText(ctx, it.length())) }
        addAll(m.props.filter { it.second.isNotBlank() })
    }
    AlertDialog(
        onDismissRequest = { m.dialog = null },
        title = { Text(m.archive?.name ?: "", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                rows.forEach { (k, v) ->
                    Row {
                        Text(k, Modifier.weight(0.45f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(v, Modifier.weight(0.55f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.ok)) } },
    )
}

@Composable
private fun LicenseDialog(m: AppModel) {
    val ctx = LocalContext.current
    val text = remember {
        try {
            ctx.assets.open("License.txt").bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            "7-Zip © Igor Pavlov. GNU LGPL + unRAR restriction. https://www.7-zip.org/license.txt"
        }
    }
    AlertDialog(
        onDismissRequest = { m.dialog = null },
        title = { Text(stringResource(R.string.license)) },
        text = {
            Text(
                text,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = { TextButton(onClick = { m.dialog = null }) { Text(stringResource(R.string.ok)) } },
    )
}
