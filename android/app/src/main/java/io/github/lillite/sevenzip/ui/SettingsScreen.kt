package io.github.lillite.sevenzip.ui

import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import io.github.lillite.sevenzip.AppModel
import io.github.lillite.sevenzip.BuildConfig
import io.github.lillite.sevenzip.Dialog
import io.github.lillite.sevenzip.R

/** Language tags and their own names; "" follows the phone. */
val languages = listOf(
    "en" to "English", "fr" to "Français", "de" to "Deutsch", "ru" to "Русский",
    "zh-CN" to "简体中文", "ja" to "日本語", "it" to "Italiano", "es" to "Español",
    "ko" to "한국어", "vi" to "Tiếng Việt", "ms" to "Bahasa Melayu", "pt" to "Português",
    "hu" to "Magyar", "sk" to "Slovenčina", "ca" to "Català",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(m: AppModel) {
    val ctx = LocalContext.current
    var langDialog by remember { mutableStateOf(false) }
    val current = AppCompatDelegate.getApplicationLocales().toLanguageTags()
    val currentName = languages.firstOrNull { it.first.equals(current, true) ||
        it.first.substringBefore('-').equals(current.substringBefore('-'), true) && current.isNotEmpty() }?.second
        ?: stringResource(R.string.settings_system)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.nav_settings)) })
        Column(Modifier.verticalScroll(rememberScrollState())) {
            ListItem(
                modifier = Modifier.clickable { langDialog = true },
                leadingContent = { Icon(Icons.Outlined.Language, null) },
                headlineContent = { Text(stringResource(R.string.settings_language)) },
                supportingContent = { Text(currentName) },
            )
            ListItem(
                modifier = Modifier.clickable { m.toggleHidden() },
                leadingContent = { Icon(Icons.Outlined.Visibility, null) },
                headlineContent = { Text(stringResource(R.string.show_hidden)) },
                trailingContent = { Switch(checked = m.showHidden, onCheckedChange = { m.toggleHidden() }) },
            )
            ListItem(
                modifier = Modifier.clickable(enabled = m.recents.isNotEmpty()) { m.clearRecents() },
                leadingContent = { Icon(Icons.Outlined.DeleteSweep, null) },
                headlineContent = { Text(stringResource(R.string.side_clear)) },
            )
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                stringResource(R.string.about),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 4.dp),
            )
            ListItem(
                leadingContent = { Icon(Icons.Outlined.Info, null) },
                headlineContent = { Text(stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME) },
                supportingContent = { Text(stringResource(R.string.engine_version, BuildConfig.SEVENZIP_VERSION)) },
            )
            ListItem(
                modifier = Modifier.clickable { m.dialog = Dialog.License },
                leadingContent = { Icon(Icons.Outlined.Gavel, null) },
                headlineContent = { Text(stringResource(R.string.license)) },
                supportingContent = { Text(stringResource(R.string.license_sub)) },
            )
            ListItem(
                modifier = Modifier.clickable {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ip7z/7zip")))
                    } catch (_: Exception) {
                    }
                },
                leadingContent = { Icon(Icons.Outlined.Code, null) },
                headlineContent = { Text(stringResource(R.string.source_code)) },
                supportingContent = { Text("github.com/ip7z/7zip") },
            )
        }
    }

    if (langDialog) {
        val options = listOf("" to stringResource(R.string.settings_system)) + languages
        AlertDialog(
            onDismissRequest = { langDialog = false },
            title = { Text(stringResource(R.string.settings_language)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { (tag, name) ->
                        ListItem(
                            modifier = Modifier.clickable {
                                langDialog = false
                                AppCompatDelegate.setApplicationLocales(
                                    if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList()
                                    else LocaleListCompat.forLanguageTags(tag),
                                )
                            },
                            leadingContent = {
                                RadioButton(selected = tag.equals(current, true), onClick = null)
                            },
                            headlineContent = { Text(name) },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { langDialog = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
