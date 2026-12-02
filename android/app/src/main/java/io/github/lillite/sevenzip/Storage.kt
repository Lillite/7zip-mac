package io.github.lillite.sevenzip

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale
import java.util.UUID

val archiveExtensions = setOf(
    "7z", "zip", "rar", "tar", "gz", "tgz", "bz2", "tbz", "tbz2", "xz", "txz", "zst", "lzma",
    "iso", "cab", "arj", "lzh", "lha", "wim", "cpio", "rpm", "deb", "z", "001", "xar", "apk", "jar",
    "r00", "dmg", "vhd", "vhdx", "img",
)

fun isArchive(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase(Locale.ROOT) in archiveExtensions

object Storage {
    val root: File get() = Environment.getExternalStorageDirectory()

    fun hasAccess(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** Other mounted volumes (SD cards, USB keys), as /storage/XXXX-XXXX. */
    fun volumes(ctx: Context): List<File> =
        ctx.getExternalFilesDirs(null).drop(1).mapNotNull { f ->
            f?.absolutePath?.substringBefore("/Android/data/")?.let { File(it) }
        }.filter { it.canRead() }

    /** Private scratch area for files opened or shared from an archive; wiped at start. */
    fun work(ctx: Context): File = File(ctx.cacheDir, "work").apply { mkdirs() }

    fun newWorkDir(ctx: Context): File =
        File(work(ctx), UUID.randomUUID().toString()).apply { mkdirs() }

    fun cleanWork(ctx: Context) {
        File(ctx.cacheDir, "work").deleteRecursively()
    }

    /** Copies of shared documents, kept while their archive is open. */
    fun cleanIncoming(ctx: Context, keep: File? = null) {
        val dir = File(ctx.cacheDir, "incoming")
        dir.listFiles()?.forEach { d -> if (keep == null || !keep.path.startsWith(d.path + "/")) d.deleteRecursively() }
    }

    /** A file name typed by the user or given by another app, made safe to use inside a folder. */
    fun safeName(name: String, fallback: String): String {
        val s = name.replace('/', '_').replace('\u0000', '_').trim()
        return if (s.isEmpty() || s == "." || s == "..") fallback else s
    }

    /** Shared storage only: never a file of this app (or of another app) under /data. */
    fun isSharedStorage(f: File): Boolean {
        val p = try { f.canonicalPath } catch (_: Exception) { return false }
        return p.startsWith("/storage/") || p.startsWith(root.canonicalPath + "/")
    }

    /** Turns a folder picked with ACTION_OPEN_DOCUMENT_TREE into a real path. */
    fun pathFromTree(uri: Uri): File? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val id = try { DocumentsContract.getTreeDocumentId(uri) } catch (_: Exception) { return null }
        return pathFromDocId(id)
    }

    private fun pathFromDocId(id: String): File? {
        val vol = id.substringBefore(':')
        val rel = id.substringAfter(':', "")
        val base = if (vol.equals("primary", true)) root else File("/storage/$vol")
        return if (rel.isEmpty()) base else File(base, rel)
    }

    /**
     * Finds the real file behind a content:// Uri when possible, so that multi-volume archives
     * work. Otherwise copies the document into the private cache.
     */
    fun resolve(ctx: Context, uri: Uri): File? {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            // Another app could point file:// at this app's private files: only shared storage is accepted.
            return uri.path?.let { File(it) }?.takeIf { isSharedStorage(it) && it.isFile }
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return null
        if (hasAccess(ctx)) {
            realPath(ctx, uri)?.let { if (isSharedStorage(it) && it.isFile && it.canRead()) return it }
        }
        return copyToCache(ctx, uri)
    }

    private fun realPath(ctx: Context, uri: Uri): File? {
        try {
            if (DocumentsContract.isDocumentUri(ctx, uri)) {
                val id = DocumentsContract.getDocumentId(uri)
                when (uri.authority) {
                    "com.android.externalstorage.documents" -> return pathFromDocId(id)
                    "com.android.providers.downloads.documents" ->
                        if (id.startsWith("raw:")) return File(id.removePrefix("raw:"))
                }
            }
        } catch (_: Exception) {
        }
        // Some file managers hand out a path-like Uri (…/root/storage/emulated/0/…)
        val p = uri.path ?: return null
        val i = p.indexOf("/storage/")
        if (i >= 0) return File(p.substring(i))
        return null
    }

    fun displayName(ctx: Context, uri: Uri): String {
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val s = c.getString(0)
                    if (!s.isNullOrBlank()) return s
                }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "archive"
    }

    private fun copyToCache(ctx: Context, uri: Uri): File? {
        val name = safeName(displayName(ctx, uri), "archive")
        val dir = File(ctx.cacheDir, "incoming/" + UUID.randomUUID().toString()).apply { mkdirs() }
        val out = File(dir, name)
        return try {
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                out.outputStream().use { ins.copyTo(it) }
            } ?: return null
            out
        } catch (_: Exception) {
            null
        }
    }

    fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    /** "name 2.ext", "name 3.ext"… until the path is free. */
    fun uniqueFile(f: File, ext: String): File {
        var cand = f
        var n = 2
        val stem = f.name.removeSuffix(".$ext")
        while (cand.exists() || File(cand.path + ".001").exists()) {
            cand = File(f.parentFile, "$stem $n.$ext")
            n++
        }
        return cand
    }

    /** Resolves `rel` inside `dir` and refuses anything that escapes it (../, absolute paths). */
    fun contained(rel: String, dir: File): File? {
        val base = dir.canonicalFile
        val f = File(base, rel).canonicalFile
        return if (f.path.startsWith(base.path + File.separator)) f else null
    }
}

object Prefs {
    private const val NAME = "settings"

    fun recents(ctx: Context): List<File> =
        (ctx.getSharedPreferences(NAME, 0).getString("recents", "") ?: "")
            .split('\n').filter { it.isNotBlank() }.map { File(it) }.filter { it.exists() }

    fun addRecent(ctx: Context, f: File) {
        if (f.path.startsWith(ctx.cacheDir.path)) return
        val list = (listOf(f) + recents(ctx).filter { it != f }).take(12)
        ctx.getSharedPreferences(NAME, 0).edit().putString("recents", list.joinToString("\n") { it.path }).apply()
    }

    fun removeRecent(ctx: Context, f: File) {
        val list = recents(ctx).filter { it != f }
        ctx.getSharedPreferences(NAME, 0).edit().putString("recents", list.joinToString("\n") { it.path }).apply()
    }

    fun clearRecents(ctx: Context) {
        ctx.getSharedPreferences(NAME, 0).edit().remove("recents").apply()
    }

    fun showHidden(ctx: Context) = ctx.getSharedPreferences(NAME, 0).getBoolean("hidden", false)
    fun setShowHidden(ctx: Context, v: Boolean) =
        ctx.getSharedPreferences(NAME, 0).edit().putBoolean("hidden", v).apply()
}
