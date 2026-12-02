package io.github.lillite.sevenzip

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class Format(val id: String, val ext: String) {
    SevenZ("7z", "7z"), Zip("zip", "zip"), Tar("tar", "tar")
}

enum class Overwrite(val flag: String, @StringRes val short: Int) {
    Rename("-aou", R.string.ow_rename_short),
    Replace("-aoa", R.string.ow_overwrite_short),
    Skip("-aos", R.string.ow_skip),
}

/** Compression levels shown on the slider, with their -mx value. */
val levels = listOf(
    0 to R.string.lvl_store, 1 to R.string.lvl_fast, 5 to R.string.lvl_normal,
    7 to R.string.lvl_max, 9 to R.string.lvl_ultra,
)

val splitSizes = listOf("" to "", "10m" to "10 MB", "100m" to "100 MB", "700m" to "700 MB",
    "1g" to "1 GB", "4092m" to "4 GB (FAT32)")

enum class Sort { Name, Size, Date }

data class CompressOptions(
    val dir: File,
    val name: String,
    val format: Format,
    val level: Int,
    val password: String,
    val encryptNames: Boolean,
    val split: String,
)

data class ExtractOptions(
    val dest: File,
    val onlySelection: Boolean,
    val overwrite: Overwrite,
    val password: String,
)

sealed interface Dialog {
    data class Compress(val files: List<File>, val dir: File) : Dialog
    data object Extract : Dialog
    data class Password(val wrong: Boolean) : Dialog
    data object Progress : Dialog
    data object Info : Dialog
    data object ConfirmDelete : Dialog
    data object License : Dialog
    data class Message(@StringRes val title: Int, val text: String) : Dialog
    data class MessageRes(@StringRes val title: Int, @StringRes val text: Int) : Dialog
    class Confirm(@StringRes val title: Int, @StringRes val text: Int, val onConfirm: () -> Unit) : Dialog
}

data class Snack(@StringRes val text: Int, val arg: String, @StringRes val action: Int?, val onAction: () -> Unit)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val ctx get() = getApplication<Application>()
    private val exe: String get() = ctx.applicationInfo.nativeLibraryDir + "/lib7zz.so"

    // Navigation
    var tab by mutableStateOf(0)
    var dialog by mutableStateOf<Dialog?>(null)
    var snack by mutableStateOf<Snack?>(null)
    var hasAccess by mutableStateOf(false)

    // Archive
    var archive by mutableStateOf<File?>(null)
    var props by mutableStateOf<List<Pair<String, String>>>(emptyList())
    var allEntries by mutableStateOf<List<Entry>>(emptyList())
    var children by mutableStateOf<Map<String, List<Entry>>>(emptyMap())
    var currentPath by mutableStateOf("")
    var selection by mutableStateOf<Set<String>>(emptySet())
    var search by mutableStateOf<String?>(null)
    var sort by mutableStateOf(Sort.Name)

    // Jobs
    var busy by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var progressTitle by mutableStateOf(R.string.prog_extracting)
    var progressDetail by mutableStateOf("")

    // Files tab
    var cwd by mutableStateOf(Storage.root)
    var files by mutableStateOf<List<File>>(emptyList())
    var fileSelection by mutableStateOf<Set<File>>(emptySet())
    var showHidden by mutableStateOf(Prefs.showHidden(app))

    var recents by mutableStateOf(Prefs.recents(app))

    var password: String? = null
    /** True when the listing itself needed the password (7z with encrypted names). */
    private var headersEncrypted = false
    private var job: SZJob? = null
    private var pending: (() -> Unit)? = null

    init {
        Storage.cleanWork(app)
        Storage.cleanIncoming(app)
    }

    // region Derived

    val visible: List<Entry>
        get() {
            val q = search
            var list = if (q.isNullOrEmpty()) children[currentPath] ?: emptyList()
            else allEntries.filter { it.name.contains(q, ignoreCase = true) }
            list = when (sort) {
                Sort.Name -> list.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                Sort.Size -> list.sortedByDescending { it.size ?: 0 }
                Sort.Date -> list.sortedByDescending { it.modified?.time ?: 0 }
            }
            return list.filter { it.isFolder } + list.filter { !it.isFolder }
        }

    fun prop(k: String) = props.firstOrNull { it.first == k }?.second

    val archiveType: String get() = prop("Type") ?: ""
    val canDelete: Boolean get() = archiveType.lowercase(Locale.ROOT) in setOf("7z", "zip", "tar", "wim")
    val fileCount get() = allEntries.count { !it.isFolder }
    val folderCount get() = allEntries.count { it.isFolder }
    val totalSize get() = allEntries.filter { !it.isFolder }.sumOf { it.size ?: 0L }
    val hasEncrypted get() = allEntries.any { it.encrypted } || headersEncrypted

    private val updateCryptoArgs: List<String>
        get() {
            if (password == null) return emptyList()
            val a = mutableListOf("-p")
            if (archiveType == "7z" && headersEncrypted) a += "-mhe=on"
            if (archiveType == "zip") a += "-mem=AES256"
            return a
        }

    private fun needsPassword(paths: List<String>): Boolean {
        if (password != null) return false
        if (paths.isEmpty()) return allEntries.any { it.encrypted }
        return allEntries.any { e -> e.encrypted && paths.any { e.path == it || e.path.startsWith("$it/") } }
    }

    // endregion
    // region Helpers

    fun refreshAccess() {
        hasAccess = Storage.hasAccess(ctx)
        recents = Prefs.recents(ctx)
        refreshFiles()
    }

    private fun askPassword(wrong: Boolean, then: () -> Unit) {
        pending = then
        dialog = Dialog.Password(wrong)
    }

    fun submitPassword(pw: String) {
        password = pw
        val action = pending
        pending = null
        dialog = null
        action?.invoke()
    }

    fun cancelPassword() {
        pending = null
        dialog = null
    }

    fun cancelJob() {
        job?.cancel()
    }

    private suspend fun perform(
        @StringRes title: Int,
        args: List<String>,
        showProgress: Boolean = true,
        pw: String? = null,
    ): SZResult {
        progress = 0f
        progressTitle = title
        progressDetail = ""
        if (showProgress) dialog = Dialog.Progress else busy = true
        val j = SZJob(exe, args, pw ?: password, ctx.cacheDir)
        job = j
        val r = j.execute { p, d ->
            viewModelScope.launch {
                progress = p
                if (d.isNotEmpty()) progressDetail = d
            }
        }
        job = null
        busy = false
        return r
    }

    /** Returns true on success. Handles password prompts, cancellation and errors. */
    private fun handle(r: SZResult, retry: () -> Unit): Boolean {
        if (r.needsPassword) {
            val had = password != null
            password = null
            askPassword(had, retry)
            return false
        }
        if (dialog == Dialog.Progress) dialog = null
        if (r.cancelled) return false
        if (!r.ok) {
            dialog = Dialog.Message(R.string.err_title, r.message)
            return false
        }
        return true
    }

    private fun startActivity(i: Intent) {
        try {
            ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            dialog = Dialog.MessageRes(R.string.err_title, R.string.err_noapp)
        }
    }

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    override fun onCleared() {
        job?.cancel()
        super.onCleared()
    }

    /** Android packages: installing one is the only way a file from an archive can run code. */
    private fun isPackage(name: String) =
        name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("apk", "apks", "xapk", "apkm", "aab")

    /** Shows a file with the app chosen by the user, after a warning for app installers. */
    private fun view(f: File, confirmed: Boolean = false) {
        if (isPackage(f.name) && !confirmed) {
            dialog = Dialog.Confirm(R.string.apk_title, R.string.apk_msg) { view(f, confirmed = true) }
            return
        }
        val i = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uriFor(f), Storage.mimeOf(f.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    // endregion
    // region Opening

    fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { openUri(it) }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val u = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return
                if (isArchive(Storage.displayName(ctx, u))) openUri(u) else compressUris(listOf(u))
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val list = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: return
                compressUris(list)
            }
        }
    }

    fun openUri(uri: Uri) {
        viewModelScope.launch {
            busy = true
            val f = withContext(Dispatchers.IO) { Storage.resolve(ctx, uri) }
            busy = false
            if (f == null) dialog = Dialog.MessageRes(R.string.err_title, R.string.err_read)
            else open(f)
        }
    }

    fun compressUris(uris: List<Uri>) {
        viewModelScope.launch {
            busy = true
            val list = withContext(Dispatchers.IO) { uris.mapNotNull { Storage.resolve(ctx, it) } }
            busy = false
            if (list.isEmpty()) return@launch
            val inCache = list.first().path.startsWith(ctx.cacheDir.path)
            val dir = if (inCache || !hasAccess) defaultOutDir() else list.first().parentFile ?: defaultOutDir()
            dialog = Dialog.Compress(list, dir)
        }
    }

    private fun defaultOutDir(): File =
        File(Storage.root, android.os.Environment.DIRECTORY_DOWNLOADS)

    fun open(f: File, keepPassword: Boolean = false) {
        if (!keepPassword) password = null
        viewModelScope.launch {
            val r = perform(R.string.prog_opening, listOf("l", "-slt", "-sccUTF-8", "--", f.path), showProgress = false)
            if (!handle(r) { open(f, keepPassword = true) }) return@launch
            val listing = withContext(Dispatchers.Default) { SevenZipParser.parse(r.out) }
            if (f != archive) {
                Storage.cleanWork(ctx)
                Storage.cleanIncoming(ctx, keep = f)
            }
            headersEncrypted = keepPassword && password != null
            load(listing, f)
        }
    }

    private fun load(listing: Listing, f: File) {
        val folders = HashMap<String, Entry>()
        val filesList = ArrayList<Entry>()
        for (e0 in listing.entries) {
            var e = e0
            if (e.isFolder) {
                e = e.copy(size = null, packed = null)
                folders[e.path] = e
            } else filesList += e
            var p = e.parent
            while (p.isNotEmpty()) {
                if (folders[p] == null) folders[p] = Entry(p, true)
                p = if (p.contains('/')) p.substringBeforeLast('/') else ""
            }
        }
        for (fe in filesList) {
            var p = fe.parent
            while (p.isNotEmpty()) {
                folders[p]?.let { d ->
                    folders[p] = d.copy(
                        size = (d.size ?: 0) + (fe.size ?: 0),
                        packed = if (fe.packed != null) (d.packed ?: 0) + fe.packed else d.packed,
                    )
                }
                p = if (p.contains('/')) p.substringBeforeLast('/') else ""
            }
        }
        val all = folders.values.toList() + filesList
        archive = f
        props = listing.props.filter { it.first != "Path" }
        allEntries = all
        children = all.groupBy { it.parent }
        currentPath = ""
        selection = emptySet()
        search = null
        Prefs.addRecent(ctx, f)
        recents = Prefs.recents(ctx)
    }

    private fun reload() {
        val a = archive ?: return
        val path = currentPath
        viewModelScope.launch {
            val r = perform(R.string.prog_opening, listOf("l", "-slt", "-sccUTF-8", "--", a.path), showProgress = false)
            if (!r.ok) return@launch
            load(SevenZipParser.parse(r.out), a)
            if (children[path] != null) currentPath = path
        }
    }

    fun closeArchive() {
        // Files opened or shared from the archive, and the copy of a shared archive, are deleted.
        Storage.cleanWork(ctx)
        Storage.cleanIncoming(ctx)
        archive = null
        allEntries = emptyList()
        children = emptyMap()
        props = emptyList()
        currentPath = ""
        selection = emptySet()
        search = null
        password = null
        headersEncrypted = false
        refreshFiles()
    }

    fun removeRecent(f: File) {
        Prefs.removeRecent(ctx, f)
        recents = Prefs.recents(ctx)
    }

    fun clearRecents() {
        Prefs.clearRecents(ctx)
        recents = emptyList()
    }

    // endregion
    // region Navigation inside the archive

    /** Returns false when already at the top. */
    fun goUp(): Boolean {
        if (search != null) { search = null; return true }
        if (selection.isNotEmpty()) { selection = emptySet(); return true }
        if (currentPath.isEmpty()) return false
        currentPath = if (currentPath.contains('/')) currentPath.substringBeforeLast('/') else ""
        return true
    }

    fun goTo(path: String) {
        currentPath = path
        selection = emptySet()
        search = null
    }

    fun tapEntry(e: Entry) {
        if (selection.isNotEmpty()) { toggle(e); return }
        if (e.isFolder) {
            search = null
            currentPath = e.path
        } else openEntry(e)
    }

    fun toggle(e: Entry) {
        selection = if (e.path in selection) selection - e.path else selection + e.path
    }

    fun selectAll() {
        selection = visible.map { it.path }.toSet()
    }

    // endregion
    // region Operations

    private fun openEntry(e: Entry) {
        if (e.encrypted && password == null) {
            askPassword(false) { openEntry(e) }
            return
        }
        viewModelScope.launch {
            val out = extractToTemp(listOf(e)) ?: return@launch
            // contained() resolves links: a link to anything outside the private folder is refused.
            val f = Storage.contained(e.path, out) ?: return@launch
            if (!f.isFile) return@launch
            view(f)
        }
    }

    private suspend fun extractToTemp(items: List<Entry>): File? {
        val a = archive ?: return null
        val dir = Storage.newWorkDir(ctx)
        val r = perform(R.string.prog_extracting,
            listOf("x", "-o" + dir.path, "-y", "-spd", "-sccUTF-8", "-bsp1", "-bso0", "--", a.path) + items.map { it.path })
        if (!handle(r) {}) return null
        return dir
    }

    fun shareSelection() {
        val items = allEntries.filter { it.path in selection }
        if (items.isEmpty()) return
        if (needsPassword(items.map { it.path })) {
            askPassword(false) { shareSelection() }
            return
        }
        viewModelScope.launch {
            val dir = extractToTemp(items) ?: return@launch
            val out = withContext(Dispatchers.IO) {
                items.mapNotNull { Storage.contained(it.path, dir) }
                    .flatMap { f -> if (f.isDirectory) f.walkTopDown().filter { it.isFile }.toList() else listOf(f) }
                    .filter { f -> Storage.contained(f.path.removePrefix(dir.path + "/"), dir) != null && f.isFile }
            }
            if (out.isEmpty()) return@launch
            val uris = ArrayList(out.map { uriFor(it) })
            val i = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).setType(Storage.mimeOf(out[0].name)).putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            val clip = ClipData.newRawUri(null, uris[0])
            uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
            i.clipData = clip
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }
    }

    fun defaultExtractDestination(): File {
        val a = archive ?: return defaultOutDir()
        var base = a.name
        val lower = base.lowercase(Locale.ROOT)
        base = when {
            Regex("\\.part0*1\\.rar$").containsMatchIn(lower) -> base.replace(Regex("(?i)\\.part0*1\\.rar$"), "")
            lower.endsWith(".tar.gz") || lower.endsWith(".tar.xz") || lower.endsWith(".tar.bz2") ||
                lower.endsWith(".tar.zst") -> base.substringBeforeLast('.').substringBeforeLast('.')
            lower.endsWith(".7z.001") || lower.endsWith(".zip.001") -> base.substringBeforeLast('.').substringBeforeLast('.')
            base.contains('.') -> base.substringBeforeLast('.')
            else -> "$base-extracted"
        }
        val parent = a.parentFile
        val writable = parent != null && hasAccess && !a.path.startsWith(ctx.cacheDir.path) && parent.canWrite()
        return File(if (writable) parent!! else defaultOutDir(), base)
    }

    fun extract(o: ExtractOptions) {
        val a = archive ?: return
        if (o.password.isNotEmpty()) password = o.password
        val paths = if (o.onlySelection) selection.toList() else emptyList()
        if (needsPassword(paths)) {
            askPassword(false) { extract(o.copy(password = "")) }
            return
        }
        viewModelScope.launch {
            val args = listOf("x", "-o" + o.dest.path, o.overwrite.flag, "-y", "-spd", "-sccUTF-8",
                "-bsp1", "-bso0", "--", a.path) + paths
            val r = perform(R.string.prog_extracting, args)
            if (!handle(r) { extract(o.copy(password = "")) }) return@launch
            selection = emptySet()
            snack = Snack(R.string.done_extracted, o.dest.path, R.string.show) {
                closeArchive()
                showFolder(o.dest)
            }
        }
    }

    /** Extracts whole archives from the Files tab, each into a folder next to it. */
    fun extractHere(list: List<File>) {
        viewModelScope.launch {
            for (a in list) {
                val base = a.name.substringBeforeLast('.')
                val dest = File(a.parentFile, base)
                val r = perform(R.string.prog_extracting,
                    listOf("x", "-o" + dest.path, "-aou", "-y", "-spd", "-sccUTF-8", "-bsp1", "-bso0", "--", a.path),
                    pw = "")
                if (r.needsPassword) {
                    // Needs the password: open it instead so the normal flow asks for it.
                    if (dialog == Dialog.Progress) dialog = null
                    open(a)
                    return@launch
                }
                if (!handle(r) {}) return@launch
            }
            fileSelection = emptySet()
            refreshFiles()
            snack = Snack(R.string.done_extracted, list.first().parentFile?.path ?: "", null) {}
        }
    }

    fun test() {
        val a = archive ?: return
        if (needsPassword(emptyList())) {
            askPassword(false) { test() }
            return
        }
        viewModelScope.launch {
            val r = perform(R.string.prog_testing, listOf("t", "-sccUTF-8", "-bsp1", "-bso0", "--", a.path))
            if (!handle(r) { test() }) return@launch
            dialog = Dialog.MessageRes(R.string.test_title, R.string.test_ok)
        }
    }

    fun deleteSelected() {
        val a = archive ?: return
        val paths = selection.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            val r = perform(R.string.prog_deleting,
                listOf("d", "-spd", "-sccUTF-8", "-bsp1", "-bso0") + updateCryptoArgs + listOf("--", a.path) + paths)
            if (!handle(r) { deleteSelected() }) return@launch
            reload()
        }
    }

    fun compress(o: CompressOptions, inputs: List<File>) {
        val ext = o.format.ext
        val name = Storage.safeName(o.name, "archive").removeSuffix(".$ext")
        val dest = Storage.uniqueFile(File(o.dir, "$name.$ext"), ext)
        val args = mutableListOf("a", "-t" + o.format.id, "-sccUTF-8", "-bsp1", "-bso0")
        if (o.format != Format.Tar) args += "-mx${o.level}"
        if (o.split.isNotEmpty()) args += "-v" + o.split
        val usePw = o.password.isNotEmpty() && o.format != Format.Tar
        if (usePw) {
            args += "-p" // the value is sent on stdin, not on the command line
            if (o.format == Format.SevenZ && o.encryptNames) args += "-mhe=on"
            if (o.format == Format.Zip) args += "-mem=AES256"
        }
        args += listOf("--", dest.path) + inputs.map { it.path }
        viewModelScope.launch {
            o.dir.mkdirs()
            val r = perform(R.string.prog_compressing, args, pw = if (usePw) o.password else "")
            if (!handle(r) {}) return@launch
            fileSelection = emptySet()
            refreshFiles()
            val made = if (o.split.isEmpty()) dest else File(dest.path + ".001")
            snack = Snack(R.string.done_compressed, made.name, R.string.open) { open(made) }
        }
    }

    // endregion
    // region Files tab

    fun refreshFiles() {
        val dir = cwd
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                (dir.listFiles() ?: emptyArray()).filter { showHidden || !it.name.startsWith(".") }
                    .sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            }
            if (dir == cwd) files = list
        }
    }

    fun showFolder(dir: File) {
        cwd = dir
        fileSelection = emptySet()
        tab = 1
        refreshFiles()
    }

    fun tapFile(f: File) {
        if (fileSelection.isNotEmpty()) { toggleFile(f); return }
        when {
            f.isDirectory -> { cwd = f; refreshFiles() }
            isArchive(f.name) -> open(f)
            else -> view(f)
        }
    }

    fun toggleFile(f: File) {
        fileSelection = if (f in fileSelection) fileSelection - f else fileSelection + f
    }

    /** Returns false when already at the top of the storage. */
    fun filesUp(): Boolean {
        if (fileSelection.isNotEmpty()) { fileSelection = emptySet(); return true }
        val roots = listOf(Storage.root) + Storage.volumes(ctx)
        if (roots.any { it == cwd }) return false
        cwd = cwd.parentFile ?: return false
        refreshFiles()
        return true
    }

    fun toggleHidden() {
        showHidden = !showHidden
        Prefs.setShowHidden(ctx, showHidden)
        refreshFiles()
    }

    fun compressSelection() {
        val list = fileSelection.toList().sortedBy { it.name }
        if (list.isEmpty()) return
        dialog = Dialog.Compress(list, cwd)
    }

    fun dismissSnack() {
        snack = null
    }

    /** Snackbar text auto-hides; kept here so tests can observe it. */
    fun autoHideSnack(s: Snack) {
        viewModelScope.launch {
            delay(6000)
            if (snack === s) snack = null
        }
    }

    // endregion
}
