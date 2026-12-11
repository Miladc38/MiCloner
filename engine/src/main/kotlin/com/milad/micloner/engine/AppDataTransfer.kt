package com.milad.micloner.engine

import com.milad.micloner.stub.Index
import com.milad.micloner.stub.Tar
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Glue between the in-clone helper's plain TAR pipes and the encrypted `.mcdata` file (pure JVM, unit-tested).
 */
object AppDataTransfer {

    class Progress(val files: Int, val bytes: Long)

    /**
     * Export: re-frames the helper's TAR into [writer] (which must already hold the manifest), recomputing every
     * SHA-256 and comparing it with the helper's own index (catches pipe/flash corruption). Caller calls
     * [McDataWriter.finish] afterwards.
     */
    fun helperTarToMcData(helperTar: InputStream, writer: McDataWriter, onProgress: (Progress) -> Unit = {}): Index {
        val r = Tar.Reader(helperTar)
        var helperIndex: Index? = null
        var bytes = 0L
        while (true) {
            val e = r.next() ?: break
            if (helperIndex != null) throw IOException("helper sent data after its index")
            when {
                e.path == Index.INDEX_PATH -> helperIndex = Index.parse(String(r.readAllData(256 shl 20), Charsets.UTF_8))
                e.path.startsWith(Index.META_DIR) -> {}
                e.isDir -> writer.putDir(e.path, e.mode, e.mtime * 1000)
                e.isSymlink -> writer.putSymlink(e.path, e.linkTarget, e.mtime * 1000)
                e.isFile -> {
                    writer.putFile(e.path, e.size, e.mode, e.mtime * 1000, r.data())
                    bytes += e.size
                    onProgress(Progress(writer.files, bytes))
                }
                else -> throw IOException("unsupported entry from helper: ${e.path}")
            }
        }
        val hi = helperIndex ?: throw IOException("helper stream ended without index (export interrupted)")
        val mine = writer.index.byPath()
        val theirs = hi.byPath()
        if (mine.keys != theirs.keys) throw IOException("helper index does not match the received entries")
        for ((p, row) in theirs) {
            val m = mine[p]!!
            if (row.type != m.type || (row.type == "f" && (row.size != m.size || row.sha256 != m.sha256))) {
                throw IOException("checksum mismatch while receiving $p")
            }
        }
        writer.addSkipped(hi.skipped)
        return writer.index
    }

    /**
     * Import: decrypts [reader] and writes a plain TAR (data entries + index) for the helper's import pipe.
     * The index is only written once the reader verified every checksum, so a damaged file can never commit.
     */
    fun mcDataToHelperTar(reader: McDataReader, out: OutputStream, onProgress: (Progress) -> Unit = {}): Index {
        val w = Tar.Writer(out)
        var files = 0; var bytes = 0L
        val ix = reader.read { e, s ->
            when {
                e.isDir -> w.putDir(e.path, e.mode, e.mtime)
                e.isSymlink -> w.putSymlink(e.path, e.linkTarget, e.mtime)
                e.isFile -> {
                    w.putFile(e.path, e.size, e.mode, e.mtime, s!!, null, null)
                    files++; bytes += e.size
                    onProgress(Progress(files, bytes))
                }
            }
        }
        w.putBytes(Index.INDEX_PATH, ix.toJson().toByteArray(Charsets.UTF_8), System.currentTimeMillis() / 1000)
        w.finish()
        out.flush()
        return ix
    }
}
