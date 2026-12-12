package com.milad.micloner.core

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * v1.3.1 S6: share an installed clone as an installable file. One APK → .apk; with splits → .apks (stored zip of
 * base.apk + split_*.apk, opens in SAI and in Mi Cloner). The clone's data is NOT inside (that's .mcdata).
 */
object ApkExport {
    fun export(context: Context, clonePackage: String, label: String): File =
        exportInto(context, File(context.cacheDir, "export").apply { mkdirs(); listFiles()?.forEach { it.delete() } }, clonePackage, label)

    /**
     * v2.0.0 #3: any installed app (original or clone) as .apk, or .apks when it has splits, for the Apps screen's
     * Share. Each app gets its own file in a fresh share folder; apps that cannot be read are skipped.
     */
    fun exportMany(context: Context, apps: List<Pair<String, String>>): List<File> {
        val dir = File(context.cacheDir, "export/share").apply { deleteRecursively(); mkdirs() }
        return apps.mapIndexedNotNull { i, (pkg, label) ->
            runCatching { exportInto(context, File(dir, i.toString()).apply { mkdirs() }, pkg, label) }
                .onFailure { DiagnosticsLog.event(context, "export", "$pkg not shared: ${it.message}") }.getOrNull()
        }
    }

    /** Shares [files]: ACTION_SEND for one, ACTION_SEND_MULTIPLE for several (read access granted to the target). */
    fun shareManyIntent(context: Context, files: List<File>): Intent {
        if (files.size == 1) return shareIntent(context, files.first())
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, context.packageName + ".files", it) })
        return Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = if (files.all { it.name.endsWith(".apk") }) "application/vnd.android.package-archive" else "application/octet-stream"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            clipData = android.content.ClipData.newRawUri(null, uris.first()).also { cd -> uris.drop(1).forEach { cd.addItem(android.content.ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun exportInto(context: Context, dir: File, clonePackage: String, label: String): File {
        val ai = context.packageManager.getApplicationInfo(clonePackage, 0)
        val pi = context.packageManager.getPackageInfo(clonePackage, 0)
        val safe = (label.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { clonePackage }) + (pi.versionName?.let { " $it" } ?: "")
        val splits = ai.splitPublicSourceDirs?.toList().orEmpty()
        if (splits.isEmpty()) return File(dir, "$safe.apk").also { File(ai.publicSourceDir).copyTo(it, overwrite = true) }
        val out = File(dir, "$safe.apks")
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun add(name: String, f: File) {
                val crc = CRC32(); f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; crc.update(b, 0, n) } }
                val e = ZipEntry(name).apply { method = ZipEntry.STORED; size = f.length(); compressedSize = f.length(); this.crc = crc.value }
                z.putNextEntry(e); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
            }
            add("base.apk", File(ai.publicSourceDir))
            splits.forEachIndexed { i, s -> add("split_" + (ai.splitNames?.getOrNull(i) ?: "part$i") + ".apk", File(s)) }
        }
        return out
    }

    /** "<label> <version>.apk(s)" — what "Save APK…" proposes. */
    fun fileName(context: Context, clonePackage: String, label: String): String = runCatching {
        val ai = context.packageManager.getApplicationInfo(clonePackage, 0)
        val pi = context.packageManager.getPackageInfo(clonePackage, 0)
        val safe = label.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { clonePackage }
        safe + (pi.versionName?.let { " $it" } ?: "") + if (ai.splitPublicSourceDirs.isNullOrEmpty()) ".apk" else ".apks"
    }.getOrDefault("$clonePackage.apk")

    /** v1.3.2 S6 "Save APK…": writes the clone's .apk/.apks into a document the user created. */
    fun saveTo(context: Context, clonePackage: String, label: String, uri: android.net.Uri) {
        val f = export(context, clonePackage, label)
        try { context.contentResolver.openOutputStream(uri, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } } } finally { f.delete() }
    }

    /** v1.3.2 S6 batch: every given clone into a chosen folder. @return how many were saved. */
    fun saveAll(context: Context, clones: List<Pair<String, String>>, tree: android.net.Uri): Int {
        val cr = context.contentResolver
        val dir = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        var n = 0
        for ((pkg, label) in clones) runCatching {
            val f = export(context, pkg, label)
            try {
                val doc = android.provider.DocumentsContract.createDocument(cr, dir, "application/octet-stream", f.name) ?: error("create failed")
                cr.openOutputStream(doc, "wt")!!.use { o -> f.inputStream().use { it.copyTo(o) } }
                n++
            } finally { f.delete() }
        }.onFailure { DiagnosticsLog.event(context, "export", "$pkg APK not saved: ${it.message}") }
        return n
    }

    /** v1.3.2 (#9): the clone list as CSV (opens in any spreadsheet). */
    fun clonesCsv(context: Context, records: List<com.milad.micloner.data.CloneRecord>, groups: List<com.milad.micloner.data.CloneGroup>): File {
        fun q(s: String?) = "\"" + (s ?: "").replace("\"", "\"\"") + "\""
        val gName = groups.associate { it.id to it.name }
        val df = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
        val sb = StringBuilder("\uFEFFlabel,clone package,original,original package,original version,group,created,updated,installed,key,note\n")
        for (r in records) {
            val inst = runCatching { context.packageManager.getPackageInfo(r.clonePackage, 0); "yes" }.getOrDefault("no")
            sb.append(listOf(q(r.label), q(r.clonePackage), q(r.sourceLabel), q(r.sourcePackage), q(r.sourceVersionName ?: r.sourceVersionCode.toString()),
                q(r.groupId?.let(gName::get)), q(df.format(java.util.Date(r.createdAt))), q(df.format(java.util.Date(r.updatedAt))), q(inst),
                q(if (r.keyMissing) "missing" else if (r.keyId != null) "own" else "shared"), q(r.note)).joinToString(",")).append('\n')
        }
        val dir = File(context.cacheDir, "export").apply { mkdirs() }
        return File(dir, "mi-cloner-clones.csv").also { it.writeText(sb.toString()) }
    }

    fun shareIntent(context: Context, f: File, mime: String? = null): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        return Intent(Intent.ACTION_SEND).apply {
            type = mime ?: if (f.name.endsWith(".apks")) "application/octet-stream" else "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
