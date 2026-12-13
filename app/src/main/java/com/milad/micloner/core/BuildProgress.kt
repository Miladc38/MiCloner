package com.milad.micloner.core

import android.content.Context
import android.text.format.Formatter
import com.milad.micloner.R
import com.milad.micloner.engine.CloneStage
import com.milad.micloner.engine.ProgressPlan

/**
 * v2.2.0 human words for a running build (progress screen + notification): the stage, "APK 2 of 5", time left,
 * size and throughput. All numbers come from the job state; nothing here touches the disk.
 */
object BuildProgress {

    fun stageRes(job: CloneJobState): Int = when {
        job.phase == JobPhase.INSTALLING || job.phase == JobPhase.WAITING_USER -> R.string.stage_install
        else -> when (job.stage) {
            null, CloneStage.ANALYSE -> R.string.stage_analyse
            CloneStage.MANIFEST -> R.string.stage_manifest
            CloneStage.RESOURCES -> R.string.stage_resources
            CloneStage.CODE -> R.string.stage_code
            CloneStage.NATIVE -> R.string.stage_native
            CloneStage.WRITE -> R.string.stage_write
            CloneStage.SIGN -> R.string.stage_sign
        }
    }

    /** "APK 2 of 5" for split sets while building; null for a single APK or outside the APK pass. */
    fun apkOf(context: Context, job: CloneJobState): String? {
        if (job.phase != JobPhase.BUILDING || job.apkCount <= 1 || job.apk <= 0) return null
        if (job.stage == null || job.stage == CloneStage.ANALYSE) return null
        return context.getString(R.string.stage_apk_of, digits(job.apk), digits(job.apkCount))
    }

    /** Raw time left at the pace so far (null while it would be a guess). */
    fun etaMs(job: CloneJobState, now: Long = System.currentTimeMillis()): Long? {
        if (job.finished || job.startedAt <= 0L || job.phase == JobPhase.WAITING_USER) return null
        return ProgressPlan.etaMs(job.progress, now - job.startedAt)
    }

    /** "about 3 min left" / "under a minute left" / "a few seconds left". */
    fun etaText(context: Context, ms: Long?): String? = when {
        ms == null -> null
        ms < 15_000L -> context.getString(R.string.eta_seconds)
        ms < 60_000L -> context.getString(R.string.eta_under_minute)
        else -> context.getString(R.string.eta_minutes, digits(((ms + 30_000L) / 60_000L).toInt()))
    }

    /** Input bytes processed per second so far (the bar is byte-weighted), or null early on. */
    fun bytesPerSecond(job: CloneJobState, now: Long = System.currentTimeMillis()): Long? {
        val elapsed = now - job.startedAt
        if (job.bytesTotal <= 0L || job.startedAt <= 0L || elapsed < 2_000L || job.progress < 0.03f) return null
        if (job.phase != JobPhase.BUILDING) return null
        // the engine part is 0…0.8 of the job; its share of the bytes
        val done = job.bytesTotal * (job.progress / 0.8f).coerceIn(0f, 1f)
        return (done * 1000f / elapsed).toLong().takeIf { it > 0 }
    }

    /** v2.2.1 "71 MB" as one isolated unit, so it can't flip the order of a Persian sentence around it. */
    fun size(context: Context, bytes: Long): String = com.milad.micloner.engine.TextBidi.isolate(Formatter.formatShortFileSize(context, bytes))

    fun rtl(context: Context): Boolean =
        context.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL

    /** v2.2.1 "stage · APK 2 of 3" / "label · stage": each piece isolated, line direction follows the UI language. */
    fun line(context: Context, vararg parts: String?): String =
        com.milad.micloner.engine.TextBidi.join(parts.filterNotNull(), rtl(context))

    /** The stage in words + "APK n of m" for a split set, as one bidi-safe line. */
    fun stageLine(context: Context, job: CloneJobState): String = line(context, context.getString(stageRes(job)), apkOf(context, job))

    /** The bar position to draw [now]: the real progress, eased forward through a long stage (never past its end). */
    fun shown(job: CloneJobState, now: Long = System.currentTimeMillis()): Float = when {
        job.phase == JobPhase.DONE -> 1f
        job.phase != JobPhase.BUILDING && job.phase != JobPhase.INSTALLING -> job.progress
        job.progressAt <= 0L -> job.progress
        else -> ProgressPlan.creep(job.progress, job.until, now - job.progressAt, (job.progressAt - job.startedAt).coerceAtLeast(0L))
    }

    private fun digits(n: Int) = String.format(java.util.Locale.getDefault(), "%d", n)
}
