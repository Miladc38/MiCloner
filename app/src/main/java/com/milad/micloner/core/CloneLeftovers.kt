package com.milad.micloner.core

import android.content.Context
import com.milad.micloner.core.data.SafetyBackups
import com.milad.micloner.data.CloneRecord
import java.io.File

/**
 * v1.7.1 #5: what Mi Cloner still keeps for a clone that is no longer installed — cached APKs (rollback copies, exported
 * APKs), the build work folder, the edited icon, the health log and temporary files — and, listed separately, the
 * data backups (.mcdata) Mi Cloner made for it. Backups are only deleted when the user ticks them.
 */
object CloneLeftovers {
    data class Plan(val files: List<File>, val bytes: Long, val backups: List<File>, val backupBytes: Long) {
        val empty: Boolean get() = files.isEmpty() && backups.isEmpty()
    }

    private fun size(f: File): Long = if (f.isDirectory) f.walkTopDown().filter { it.isFile }.sumOf { it.length() } else if (f.isFile) f.length() else 0L

    fun plan(context: Context, record: CloneRecord, all: List<CloneRecord>): Plan {
        val pkg = record.clonePackage
        val out = ArrayList<File>()
        fun add(f: File?) { if (f != null && f.exists()) out += f }
        // the edited icon, unless another record uses the same file
        record.iconFile?.let { p -> if (all.none { it.clonePackage != pkg && it.iconFile == p }) add(File(p)) }
        add(File(context.filesDir, "rollback/$pkg"))
        add(File(context.filesDir, "health/$pkg.jsonl"))
        add(File(context.cacheDir, "clone-work/$pkg"))
        add(File(context.cacheDir, "clone-work/rollback-$pkg"))
        File(context.cacheDir, "export").listFiles()?.filter { it.name.startsWith(pkg) || it.name.startsWith(record.label.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim() + " ") }?.forEach { add(it) }
        File(context.cacheDir, "diagnostics").listFiles()?.filter { it.name.contains(pkg) }?.forEach { add(it) }
        val backups = SafetyBackups.list(context, pkg)
        return Plan(out, out.sumOf { size(it) }, backups, backups.sumOf { it.length() })
    }

    /** Deletes the leftovers (and the backups only when [withBackups]). @return bytes freed. */
    fun delete(context: Context, plan: Plan, record: CloneRecord, withBackups: Boolean): Long {
        var freed = 0L
        for (f in plan.files) { val n = size(f); if (f.deleteRecursively()) freed += n }
        if (withBackups) {
            for (f in plan.backups) { val n = f.length(); if (f.delete()) freed += n }
            SafetyBackups.forget(context, record.clonePackage)
        }
        DiagnosticsLog.event(context, "cleanup", "${record.clonePackage}: ${plan.files.size} leftover(s), backups ${if (withBackups) plan.backups.size else 0}, freed $freed B")
        return freed
    }
}
