package com.milad.micloner.engine

import java.io.File
import java.io.IOException

/**
 * v2.2.0 fine-grained pipeline stage of one APK, so the progress screen and the notification can say what is
 * happening right now (a 600 MB game spends most of its time in [WRITE] and [SIGN], which used to look frozen).
 */
enum class CloneStage { ANALYSE, MANIFEST, RESOURCES, CODE, NATIVE, WRITE, SIGN }

/**
 * v2.2.0 how the engine's 0…1 progress is divided.
 *
 * Before 2.2.0 every APK of a set got the same share, so a 400 MB base next to twenty 30 KB config splits sat at
 * ~4 % for minutes and then raced through the splits. Shares now follow the APK sizes (with a small floor, so tiny
 * splits still nudge the bar), and inside one APK each [CloneStage] has a fixed slice weighted by how long it really
 * takes (writing and signing read every byte; the manifest is tiny).
 */
object ProgressPlan {
    /** End of the read-only analysis (plan) pass. */
    const val PLAN_END = 0.1f
    /** End of the last APK; the rest is "done". */
    const val APKS_END = 0.95f

    /** Start of each stage inside one APK's slice (0…1); a stage ends where the next one starts, [CloneStage.SIGN] at 1. */
    private val STAGE_START = mapOf(
        CloneStage.MANIFEST to 0f,
        CloneStage.RESOURCES to 0.08f,
        CloneStage.CODE to 0.15f,
        CloneStage.NATIVE to 0.30f,
        CloneStage.WRITE to 0.35f,
        CloneStage.SIGN to 0.62f,
    )

    fun stageStart(stage: CloneStage): Float = STAGE_START[stage] ?: 0f
    fun stageEnd(stage: CloneStage): Float = when (stage) {
        CloneStage.ANALYSE -> 1f
        CloneStage.MANIFEST -> STAGE_START.getValue(CloneStage.RESOURCES)
        CloneStage.RESOURCES -> STAGE_START.getValue(CloneStage.CODE)
        CloneStage.CODE -> STAGE_START.getValue(CloneStage.NATIVE)
        CloneStage.NATIVE -> STAGE_START.getValue(CloneStage.WRITE)
        CloneStage.WRITE -> STAGE_START.getValue(CloneStage.SIGN)
        CloneStage.SIGN -> 1f
    }

    /** One APK's slice of the overall progress. */
    data class Slot(val start: Float, val share: Float) {
        fun at(stage: CloneStage): Float = start + share * stageStart(stage)
        fun until(stage: CloneStage): Float = start + share * stageEnd(stage)
        val end: Float get() = start + share
    }

    /**
     * Where the bar may be shown [sinceUpdateMs] after the last real update at [progress], while the current stage runs
     * up to [until]. It eases toward 92 % of the way there at the pace the build has kept so far ([elapsedMs] for
     * [progress]), so a long write/sign keeps moving gently but never claims the stage is over; the next real update
     * takes over. Without a pace yet it assumes about a minute for the whole build.
     */
    fun creep(progress: Float, until: Float, sinceUpdateMs: Long, elapsedMs: Long): Float {
        val span = until - progress
        if (span <= 0f || sinceUpdateMs <= 0L) return progress
        val perMs = if (progress >= 0.02f && elapsedMs >= 500L) progress / elapsedMs.toFloat() else 1f / 60_000f
        val expectedMs = (span / perMs).coerceIn(400f, 30f * 60_000f)
        val k = 1f - kotlin.math.exp(-sinceUpdateMs / expectedMs)
        return progress + span * 0.92f * k
    }

    /**
     * Rough time left at the average pace so far, or null while it would be a guess (the first seconds, under 5 %).
     * Progress is weighted by bytes, so the pace is a fair predictor for the rest of the set.
     */
    fun etaMs(progress: Float, elapsedMs: Long): Long? {
        if (progress < 0.05f || progress >= 1f || elapsedMs < 3_000L) return null
        return (elapsedMs * (1f - progress) / progress).toLong()
    }

    /** Size-weighted slots for APKs of [sizes] bytes, in order, covering [PLAN_END]…[APKS_END] exactly. */
    fun slots(sizes: List<Long>): List<Slot> {
        if (sizes.isEmpty()) return emptyList()
        val total = sizes.sumOf { it.coerceAtLeast(0L) }.toDouble()
        // floor: 1 % of the set (or 1 byte), so a 20 KB split still gets a visible step
        val floor = maxOf(total * 0.01, 1.0)
        val weights = sizes.map { maxOf(it.toDouble(), floor) }
        val sum = weights.sum()
        val span = (APKS_END - PLAN_END).toDouble()
        var acc = PLAN_END.toDouble()
        return weights.mapIndexed { i, w ->
            val share = if (i == weights.lastIndex) APKS_END - acc else span * w / sum
            Slot(acc.toFloat(), share.toFloat()).also { acc += share }
        }
    }
}

/**
 * v2.2.0 the source APK set, read once and checked before any work starts.
 *
 * Replaces `sortedBy { ApkReader.read(it).isSplit }`, which parsed an APK again for every comparison (dozens of full
 * ZIP-index loads for a 20-split game), and turns three confusing install-time failures into a clear message up front:
 * two base APKs in one set, a split that belongs to another app, and the same split twice.
 */
object SourceSet {
    /**
     * The base APK first, splits after it in their given order. Files that cannot be read are kept (as splits) so
     * the patch pass reports which one is broken, exactly as before.
     */
    fun order(files: List<File>, read: (File) -> ApkInfo = ApkReader::read): List<File> {
        if (files.size <= 1) return files
        val infos = files.map { f -> f to runCatching { read(f) }.getOrNull() }
        val readable = infos.filter { it.second != null }.map { it.first to it.second!! }
        val bases = readable.filter { !it.second.isSplit }
        if (bases.size > 1) {
            throw CloneException(
                CloneException.Kind.BAD_INPUT,
                "The set has ${bases.size} base APKs (${bases.joinToString { it.first.name }}); an app has exactly one. " +
                    "Pick one bundle or one APK, not several versions together",
            )
        }
        if (bases.isEmpty() && readable.size == files.size) {
            throw CloneException(CloneException.Kind.BAD_INPUT, "Only split APKs were given (${files.size}); the base APK is missing")
        }
        val pkg = bases.firstOrNull()?.second?.packageName
        if (pkg != null) {
            readable.firstOrNull { it.second.packageName != pkg }?.let { (f, info) ->
                throw CloneException(
                    CloneException.Kind.BAD_INPUT,
                    "${f.name} belongs to ${info.packageName}, not to $pkg; a split set must come from one app",
                )
            }
        }
        val seen = HashMap<String, String>()
        for ((f, info) in readable) {
            val split = info.splitName?.takeIf { info.isSplit && it.isNotEmpty() } ?: continue
            seen.put(split, f.name)?.let { other ->
                throw CloneException(CloneException.Kind.BAD_INPUT, "Split \"$split\" is there twice ($other and ${f.name})")
            }
        }
        val baseFile = bases.firstOrNull()?.first
        return if (baseFile == null) files else listOf(baseFile) + files.filter { it !== baseFile }
    }
}

/**
 * v2.2.0 free-space check before a build. Each APK is written once unsigned (deleted after signing) and once signed,
 * and the installer copies the signed set again into Android's staging area on the same /data partition.
 */
object Preflight {
    /** Head-room for the plan dir, temp dex files and the file system itself. */
    const val MARGIN: Long = 64L * 1024 * 1024

    /** What the engine itself needs in its work dir: every signed output + the largest unsigned temp + margin. */
    fun engineBytes(sizes: List<Long>): Long {
        val clean = sizes.map { it.coerceAtLeast(0L) }
        return clean.sum() + (clean.maxOrNull() ?: 0L) + MARGIN
    }

    /**
     * Peak for build + install: while signing, the signed outputs so far + one unsigned temp; while installing, the
     * signed set + the session's copy. Both are at most 2 × the set (+ margin); the unsigned temp is gone by then.
     */
    fun buildAndInstallBytes(sizes: List<Long>): Long {
        val sum = sizes.sumOf { it.coerceAtLeast(0L) }
        return sum + maxOf(sum, sizes.maxOfOrNull { it.coerceAtLeast(0L) } ?: 0L) + MARGIN
    }

    /** Throws [CloneException.Kind.STORAGE] when [free] is known (> 0) and below [need]. */
    fun check(need: Long, free: Long) {
        if (free in 1 until need) {
            throw CloneException(
                CloneException.Kind.STORAGE,
                "Not enough free storage: the build needs about ${mb(need)} MB, ${mb(free)} MB is free",
                null, needBytes = need, freeBytes = free,
            )
        }
    }

    private fun mb(b: Long) = (b + 1024 * 1024 - 1) / (1024 * 1024)
}

/** v2.2.0 turns whatever stopped a build into a [CloneException] whose kind says what the user can do about it. */
object CloneErrors {
    private fun chain(t: Throwable) = generateSequence(t) { it.cause }.take(12)

    /** A full disk, however deep it is wrapped ("ENOSPC", "No space left on device"). */
    fun isNoSpace(t: Throwable): Boolean = chain(t).any { c ->
        val m = c.message.orEmpty()
        (c is IOException || c.javaClass.simpleName.contains("ErrnoException")) &&
            (m.contains("ENOSPC") || m.contains("No space left", ignoreCase = true))
    }

    fun isOutOfMemory(t: Throwable): Boolean = chain(t).any { it is OutOfMemoryError }

    fun classify(t: Throwable): CloneException = when {
        t is CloneException && (t.kind == CloneException.Kind.STORAGE || t.kind == CloneException.Kind.MEMORY ||
            t.kind == CloneException.Kind.BAD_INPUT || t.kind == CloneException.Kind.CANCELLED) -> t
        isNoSpace(t) -> CloneException(CloneException.Kind.STORAGE, "The phone ran out of storage while writing the clone", t)
        isOutOfMemory(t) -> CloneException(CloneException.Kind.MEMORY, "Ran out of memory while cloning", t)
        t is CloneException -> t
        else -> CloneException(CloneException.Kind.PATCH, "${t.javaClass.simpleName}: ${t.message}", t)
    }
}
