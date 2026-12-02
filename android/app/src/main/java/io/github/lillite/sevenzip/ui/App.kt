package io.github.lillite.sevenzip.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.InsertDriveFile
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.lillite.sevenzip.AppModel
import io.github.lillite.sevenzip.R
import io.github.lillite.sevenzip.isArchive
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Requests the storage access the app needs, then refreshes the model. */
class AccessRequester(private val ctx: Context, private val legacy: () -> Unit) {
    fun request() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + ctx.packageName)))
            } catch (_: ActivityNotFoundException) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else legacy()
    }
}

@Composable
fun App(m: AppModel) {
    val ctx = LocalContext.current
    val snackHost = remember { SnackbarHostState() }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        m.refreshAccess()
    }
    val access = remember {
        AccessRequester(ctx) {
            perms.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
    }

    val s = m.snack
    LaunchedEffect(s) {
        if (s != null) {
            val res = snackHost.showSnackbar(
                message = ctx.getString(s.text, s.arg),
                actionLabel = s.action?.let { ctx.getString(it) },
                withDismissAction = s.action == null,
                duration = SnackbarDuration.Long,
            )
            if (res == SnackbarResult.ActionPerformed) s.onAction()
            if (m.snack === s) m.snack = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (m.archive != null) {
            BackHandler { if (!m.goUp()) m.closeArchive() }
            ArchiveScreen(m, snackHost)
        } else {
            BackHandler(enabled = m.tab != 0) {
                if (m.tab == 1 && m.filesUp()) return@BackHandler
                m.tab = 0
            }
            Scaffold(
                snackbarHost = { SnackbarHost(snackHost) },
                bottomBar = {
                    NavigationBar {
                        NavItem(m, 0, Icons.Filled.Home, Icons.Outlined.Home, R.string.nav_home)
                        NavItem(m, 1, Icons.Filled.Folder, Icons.Outlined.Folder, R.string.nav_files)
                        NavItem(m, 2, Icons.Filled.Settings, Icons.Outlined.Settings, R.string.nav_settings)
                    }
                },
            ) { pad ->
                Box(Modifier.padding(pad)) {
                    when (m.tab) {
                        0 -> HomeScreen(m, access)
                        1 -> FilesScreen(m, access)
                        else -> SettingsScreen(m)
                    }
                }
            }
        }
        if (m.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
        Dialogs(m)
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    m: AppModel, index: Int, on: ImageVector, off: ImageVector, label: Int,
) {
    NavigationBarItem(
        selected = m.tab == index,
        onClick = { m.tab = index },
        icon = { Icon(if (m.tab == index) on else off, null) },
        label = { Text(stringResource(label)) },
    )
}

// region Shared bits

fun iconFor(name: String, folder: Boolean): ImageVector {
    if (folder) return Icons.Outlined.Folder
    val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when (ext) {
        "jpg", "jpeg", "png", "gif", "webp", "heic", "heif", "bmp", "svg", "tif", "tiff" -> Icons.Outlined.Image
        "mp4", "mkv", "avi", "mov", "webm", "m4v", "wmv", "flv", "3gp" -> Icons.Outlined.Movie
        "mp3", "flac", "wav", "ogg", "m4a", "aac", "opus", "wma" -> Icons.Outlined.MusicNote
        "pdf" -> Icons.Outlined.PictureAsPdf
        "txt", "md", "doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "epub" ->
            Icons.Outlined.Description
        "apk", "aab", "xapk" -> Icons.Outlined.Android
        "html", "htm", "js", "json", "xml", "kt", "java", "py", "c", "cpp", "h", "sh", "css" -> Icons.Outlined.Code
        else -> if (isArchive(name)) Icons.Outlined.Archive else Icons.AutoMirrored.Outlined.InsertDriveFile
    }
}

/** Short format badge (7Z, RAR…) for archives in lists. */
fun badgeFor(name: String): String {
    val lower = name.lowercase(Locale.ROOT)
    val ext = when {
        Regex("\\.(part\\d+\\.)?rar$").containsMatchIn(lower) || lower.endsWith(".r00") -> "rar"
        lower.endsWith(".001") -> lower.removeSuffix(".001").substringAfterLast('.', "001")
        else -> lower.substringAfterLast('.', "")
    }
    return ext.take(4).uppercase(Locale.ROOT)
}

@Composable
fun Badge(name: String) {
    val text = badgeFor(name)
    val (bg, fg) = when (text) {
        "7Z" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "RAR" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        "ZIP" -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(12.dp), modifier = Modifier.size(40.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun IconTile(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.size(40.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, tint = tint) }
    }
}

fun sizeText(ctx: Context, bytes: Long): String = Formatter.formatShortFileSize(ctx, bytes)

fun dateText(d: Date): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(d)

// endregion
