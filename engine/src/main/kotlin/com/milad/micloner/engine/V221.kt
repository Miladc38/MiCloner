package com.milad.micloner.engine

import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * v2.2.1 bidi helpers for strings that mix Persian with Latin words and numbers ("۷۱ MB/ثانیه", "APK ۲ از ۳",
 * an app label next to a stage name).
 *
 * Each dynamic piece is wrapped in a Unicode First-Strong Isolate (FSI … PDI): inside it the piece keeps its own
 * direction ("۷۱ MB" stays one unit), and outside it the piece is a neutral that cannot flip the direction of the
 * surrounding sentence. A joined line starts with a direction mark matching the UI so a line made only of isolates
 * still lays out right-to-left in Persian.
 */
object TextBidi {
    const val FSI = '\u2068'
    const val LRI = '\u2066'
    const val PDI = '\u2069'
    const val RLM = '\u200F'
    const val LRM = '\u200E'

    /** [s] in a first-strong isolate (empty stays empty; an already isolated piece is not wrapped twice). */
    fun isolate(s: String): String =
        if (s.isEmpty() || (s.first() == FSI || s.first() == LRI) && s.last() == PDI) s else "$FSI$s$PDI"

    /** Pieces joined with [sep], each isolated; starts with RLM/LRM so the line follows the UI direction. */
    fun join(parts: List<String>, rtl: Boolean, sep: String = " · "): String {
        val p = parts.filter { it.isNotEmpty() }
        if (p.isEmpty()) return ""
        return (if (rtl) RLM else LRM) + p.joinToString(sep) { isolate(it) }
    }

    /** True when [s] contains a strong right-to-left letter outside isolates (what decides the paragraph direction). */
    fun firstStrongIsRtl(s: String): Boolean? {
        var depth = 0
        for (ch in s) {
            when (ch) {
                FSI, LRI, '\u2067' -> { depth++; continue }
                PDI -> { if (depth > 0) depth--; continue }
                RLM -> if (depth == 0) return true
                LRM -> if (depth == 0) return false
            }
            if (depth > 0) continue
            when (Character.getDirectionality(ch)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            }
        }
        return null
    }
}

/**
 * v2.2.1 what an install result means for the user. The installer reports "code|raw message" (code from
 * SessionInstaller.describe). The user pressing Cancel on the system's install dialog is not a failed build: the
 * clone was built fine and can be installed again or saved without rebuilding.
 */
object InstallOutcome {
    /** PackageInstaller.STATUS_FAILURE_ABORTED */
    const val STATUS_ABORTED = 3

    /** Hints that name a real problem even when the session ended as "aborted". */
    private val REAL = setOf("storage", "conflicting_provider", "duplicate_permission", "update_incompatible", "deprecated_sdk",
        "blocked", "incompatible", "conflict", "invalid")

    fun isUserCancel(status: Int, message: String?): Boolean {
        val m = message.orEmpty()
        val code = if ('|' in m) m.substringBefore('|') else ""
        if (code in REAL) return false
        if (code == "aborted" || status == STATUS_ABORTED) return true
        // some ROMs report the user's "Cancel" as a generic failure with the abort text
        return m.contains("INSTALL_FAILED_ABORTED") || m.contains("User rejected", ignoreCase = true)
    }

    /** v2.3.5 the three outcomes of an install that did not report plain success. */
    enum class Verdict { INSTALLED, NOT_INSTALLED, FAILED }

    /** Specific installer errors (INSTALL_FAILED_x / INSTALL_PARSE_FAILED_x) other than an abort or a ROM's internal error. */
    private val SPECIFIC = Regex("INSTALL(_PARSE)?_FAILED_(?!ABORTED|INTERNAL_ERROR)[A-Z_]+")

    /**
     * v2.3.5 what a non-success install result really means. Some ROMs (HyperOS) report the user's Cancel on the system
     * install dialog as a generic failure with no abort text, so the clone was shown as broken although nothing was
     * wrong. Order: (1) the package is on the phone now -> INSTALLED, whatever the status said; (2) a recognised cancel
     * -> NOT_INSTALLED; (3) a named, real installer problem -> FAILED; (4) anything vague (generic failure, empty text,
     * internal error) -> NOT_INSTALLED, so the built clone is kept and can be installed again or saved.
     */
    fun verdict(status: Int, message: String?, installedNow: Boolean): Verdict {
        if (installedNow) return Verdict.INSTALLED
        if (isUserCancel(status, message)) return Verdict.NOT_INSTALLED
        val m = message.orEmpty()
        if ('|' !in m) return Verdict.FAILED // an exception before the dialog (session could not be written)
        val code = m.substringBefore('|')
        if (code in REAL) return Verdict.FAILED
        if (SPECIFIC.containsMatchIn(m.substringAfter('|'))) return Verdict.FAILED
        return Verdict.NOT_INSTALLED
    }

    /** Error code as the progress screen knows it ("install_aborted" …). */
    fun errorCode(message: String): String = "install_" + message.substringBefore('|')
}

/**
 * Monotonic progress calculation for two-phase batches (build every clone to 0..0.8, then install each from 0.8..1.0).
 * Keeps the overall progress ring from jumping backward when phase 2 starts an item with installOnly = true.
 */
object BatchProgressMath {
    const val BUILD_WEIGHT = 0.8f

    fun itemOverall(finished: Boolean, builtWaiting: Boolean, installOnly: Boolean, progress: Float): Float = when {
        finished -> 1f
        builtWaiting -> BUILD_WEIGHT
        installOnly -> BUILD_WEIGHT + progress.coerceIn(0f, 1f) * (1f - BUILD_WEIGHT)
        else -> progress.coerceIn(0f, 1f)
    }

    fun overall(itemProgresses: List<Float>): Float =
        if (itemProgresses.isEmpty()) 1f
        else itemProgresses.sumOf { it.coerceIn(0f, 1f).toDouble() }.toFloat() / itemProgresses.size
}

/**
 * v2.2.1 "Save" for a built clone: one APK is copied as-is; a split set is written as a .apks (a plain zip of the APKs,
 * the format SAI and Mi Cloner's own file import read). Entries are STORED: APKs are already compressed and signed.
 */
object BuiltCloneExport {
    fun extension(apks: List<File>): String = if (apks.size <= 1) "apk" else "apks"

    fun mimeType(apks: List<File>): String =
        if (apks.size <= 1) "application/vnd.android.package-archive" else "application/octet-stream"

    /** "<label>-clone.apk(s)" with characters file managers reject replaced. */
    fun fileName(label: String, apks: List<File>): String {
        val clean = label.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), "_").trim('.', ' ', '_').ifEmpty { "clone" }.take(80)
        return "$clean-clone.${extension(apks)}"
    }

    /** Entry names inside the .apks: base first, splits after, no duplicates. */
    fun entryNames(apks: List<File>): List<String> {
        val seen = HashSet<String>()
        return apks.mapIndexed { i, f ->
            var n = f.name.takeIf { it.endsWith(".apk", true) } ?: (if (i == 0) "base.apk" else "split_$i.apk")
            if (!seen.add(n)) { n = "part_${i}_$n"; seen.add(n) }
            n
        }
    }

    fun write(apks: List<File>, out: OutputStream, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        require(apks.isNotEmpty()) { "nothing to save" }
        val total = apks.sumOf { it.length() }
        var done = 0L
        val buf = ByteArray(1 shl 16)
        if (apks.size == 1) {
            apks[0].inputStream().use { inp ->
                while (true) { val n = inp.read(buf); if (n < 0) break; out.write(buf, 0, n); done += n; onProgress(done, total) }
            }
            out.flush(); return
        }
        val zip = ZipOutputStream(out)
        for ((f, name) in apks.zip(entryNames(apks))) {
            val crc = CRC32()
            f.inputStream().use { inp -> while (true) { val n = inp.read(buf); if (n < 0) break; crc.update(buf, 0, n) } }
            val e = ZipEntry(name).apply { method = ZipEntry.STORED; size = f.length(); compressedSize = f.length(); this.crc = crc.value }
            zip.putNextEntry(e)
            f.inputStream().use { inp ->
                while (true) { val n = inp.read(buf); if (n < 0) break; zip.write(buf, 0, n); done += n; onProgress(done, total) }
            }
            zip.closeEntry()
        }
        zip.finish(); zip.flush()
    }
}
