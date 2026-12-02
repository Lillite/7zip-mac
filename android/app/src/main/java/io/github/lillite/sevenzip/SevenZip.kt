package io.github.lillite.sevenzip

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Result of one 7zz run. */
data class SZResult(
    val code: Int,
    val out: String,
    val err: String,
    val cancelled: Boolean = false,
) {
    /** 0 = success, 1 = warnings only. */
    val ok: Boolean get() = !cancelled && (code == 0 || code == 1)

    val needsPassword: Boolean
        get() {
            if (ok || cancelled) return false
            val s = (out + "\n" + err).lowercase(Locale.ROOT)
            return s.contains("wrong password") ||
                s.contains("can not open encrypted archive") ||
                s.contains("cannot open encrypted archive") ||
                s.contains("enter password")
        }

    val message: String
        get() {
            val lines = err.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isNotEmpty()) return lines.takeLast(6).joinToString("\n")
            val o = out.lines().map { it.trim() }.filter { it.isNotEmpty() }.takeLast(6).joinToString("\n")
            return o.ifEmpty { "7zz exit code $code" }
        }
}

/**
 * Runs the bundled 7zz program. The password is never put on the command line:
 * without -p<value>, 7zz reads it from standard input whenever it needs it.
 */
class SZJob(
    private val exe: String,
    private val args: List<String>,
    private val password: String?,
    private val workDir: java.io.File,
) {
    @Volatile private var process: Process? = null
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        process?.destroy()
    }

    suspend fun execute(onProgress: (Float, String) -> Unit = { _, _ -> }): SZResult =
        withContext(Dispatchers.IO) {
            val p = try {
                ProcessBuilder(listOf(exe) + args)
                    .directory(workDir)
                    .also {
                        val env = it.environment()
                        env["LC_ALL"] = "C.UTF-8"
                        env["LANG"] = "C.UTF-8"
                        env["TMPDIR"] = workDir.absolutePath
                    }
                    .start()
            } catch (e: IOException) {
                return@withContext SZResult(-1, "", e.message ?: e.toString())
            }
            process = p
            if (cancelled) p.destroy()
            val outBuf = ByteArrayOutputStream()
            val errBuf = ByteArrayOutputStream()
            coroutineScope {
                launch {
                    try {
                        p.outputStream.use { os ->
                            if (!password.isNullOrEmpty()) {
                                // 7zz may ask more than once (open callback, then extract/update callback).
                                val line = (password + "\n").toByteArray()
                                repeat(3) { os.write(line) }
                            }
                        }
                    } catch (_: IOException) {
                    }
                }
                launch {
                    try {
                        p.errorStream.copyTo(errBuf)
                    } catch (_: IOException) {
                    }
                }
                launch {
                    val buf = ByteArray(16 * 1024)
                    try {
                        val ins = p.inputStream
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            synchronized(outBuf) { outBuf.write(buf, 0, n) }
                            parseProgress(String(buf, 0, n, Charsets.UTF_8), onProgress)
                        }
                    } catch (_: IOException) {
                    }
                }
            }
            val code = p.waitFor()
            process = null
            SZResult(code, outBuf.toString("UTF-8"), errBuf.toString("UTF-8"), cancelled)
        }

    private fun parseProgress(text: String, cb: (Float, String) -> Unit) {
        val segs = text.split('\b', '\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        for (s in segs.asReversed()) {
            val i = s.indexOf('%')
            if (i <= 0) continue
            val pct = s.substring(0, i).trim().toIntOrNull() ?: continue
            val rest = s.substring(i + 1).trim().split(" ", limit = 3)
            val name = if (rest.size == 3) rest[2] else ""
            cb(pct.coerceIn(0, 100) / 100f, name)
            return
        }
    }
}

/** One item inside an archive. */
data class Entry(
    val path: String,
    val isFolder: Boolean,
    val size: Long? = null,
    val packed: Long? = null,
    val modified: Date? = null,
    val encrypted: Boolean = false,
) {
    val name: String get() = path.substringAfterLast('/')
    val parent: String get() = if (path.contains('/')) path.substringBeforeLast('/') else ""
    val ratio: Float?
        get() {
            val s = size ?: return null
            val p = packed ?: return null
            if (s <= 0 || p <= 0) return null
            return (1f - p.toFloat() / s.toFloat()).coerceAtLeast(0f)
        }
}

class Listing(
    val props: List<Pair<String, String>>,
    val entries: List<Entry>,
)

object SevenZipParser {
    /** Parses the output of `7zz l -slt`. */
    fun parse(text: String): Listing {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
        val props = mutableListOf<Pair<String, String>>()
        val entries = mutableListOf<Entry>()
        var state = 0 // 0 preamble, 1 archive props, 2 entries
        var cur = mutableMapOf<String, String>()

        fun flush() {
            val path = cur["Path"]
            if (!path.isNullOrEmpty()) {
                val attr = cur["Attributes"] ?: ""
                val isDir = cur["Folder"] == "+" || attr.startsWith("D")
                val m = cur["Modified"]
                val date = if (m != null && m.length >= 19) {
                    try { fmt.parse(m.substring(0, 19)) } catch (_: Exception) { null }
                } else null
                entries += Entry(
                    path = path,
                    isFolder = isDir,
                    size = cur["Size"]?.toLongOrNull(),
                    packed = cur["Packed Size"]?.toLongOrNull(),
                    modified = date,
                    encrypted = cur["Encrypted"] == "+",
                )
            }
            cur = mutableMapOf()
        }

        for (raw in text.lines()) {
            val line = raw.trimEnd('\r')
            when (state) {
                0 -> if (line == "--") state = 1
                1 -> when {
                    line.startsWith("----------") -> state = 2
                    else -> {
                        val i = line.indexOf(" = ")
                        if (i > 0) props += line.substring(0, i) to line.substring(i + 3)
                    }
                }
                else -> {
                    if (line.isEmpty()) {
                        flush()
                    } else {
                        val i = line.indexOf(" = ")
                        if (i > 0) cur[line.substring(0, i)] = line.substring(i + 3)
                        else if (line.endsWith(" =")) cur[line.dropLast(2)] = ""
                    }
                }
            }
        }
        flush()
        return Listing(props, entries)
    }
}
