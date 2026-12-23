package com.milad.micloner.core

import com.milad.micloner.engine.BatchProgressMath
import com.milad.micloner.engine.CloneStage
import com.milad.micloner.engine.CloneStep

/**
 * Lifecycle state of one item in a build/install queue.
 * [BUILT]: finished building in batch phase 1, waiting for its system install dialog in phase 2.
 * [NOT_INSTALLED]: built fine but the user cancelled (or the ROM aborted) the install dialog; APKs remain kept.
 */
enum class JobPhase { QUEUED, BUILDING, BUILT, INSTALLING, WAITING_USER, DONE, FAILED, NOT_INSTALLED }

data class CloneJobState(
    val params: CloneParams,
    val phase: JobPhase = JobPhase.BUILDING,
    val progress: Float = 0f,
    val step: CloneStep = CloneStep.PREPARE,
    /** Error code (see strings `err_*`) and raw message. */
    val errorCode: String? = null,
    val errorDetail: String? = null,
    /** v1.7.7 what "Remove ads" / "Allow screenshots" did in this build (null = not asked for). */
    val code: CodePatchResult? = null,
    /** v2.2.0 fine stage (null = not started / installing), where it ends, and which APK of the set (1-based). */
    val stage: CloneStage? = null,
    val until: Float = 0f,
    val apk: Int = 0,
    val apkCount: Int = 0,
    /** v2.2.0 wall-clock of the build start and of the last progress update (ETA, throughput, smooth creep). */
    val startedAt: Long = 0L,
    val progressAt: Long = 0L,
    /** v2.2.0 total size of the source APKs. */
    val bytesTotal: Long = 0L,
    /** v2.2.0 not enough storage: bytes needed / free (0 = unknown). */
    val needBytes: Long = 0L,
    val freeBytes: Long = 0L,
    /** true once the APK build finished and this item is in (or finished) the install-only phase. */
    val buildComplete: Boolean = false,
) {
    val finished get() = phase == JobPhase.DONE || phase == JobPhase.FAILED || phase == JobPhase.NOT_INSTALLED
    val itemProgress: Float
        get() = BatchProgressMath.itemOverall(
            finished = finished,
            builtWaiting = phase == JobPhase.BUILT,
            installOnly = buildComplete && (phase == JobPhase.INSTALLING || phase == JobPhase.WAITING_USER),
            progress = progress,
        )
}

/** v1.7.7 short build result of the code patches, shown on the progress screen and kept in the diagnostics. */
data class CodePatchResult(
    val adsAsked: Boolean,
    val shotsAsked: Boolean,
    /** network display names found in the app. */
    val networks: List<String>,
    val adEntries: Int,
    val adComponents: Int,
    val shotSites: Int,
    /** "applied" / "nothing to patch" / "skipped: …" / "incomplete: …". */
    val status: String,
    /** v1.7.8: the app's own "wait for the ad" box/dialog call sites routed so it is not shown. */
    val adWaitSites: Int = 0,
) {
    val ok get() = status == "applied" || status == "nothing to patch"
}

enum class BatchKind { CREATE, UPDATE, RESTORE }

/** A queue of clone builds run one after another (batch clone, "update clones", restore). */
data class BatchState(
    val kind: BatchKind,
    val items: List<CloneJobState>,
    val current: Int,
    val finished: Boolean = false,
) {
    val overall: Float get() = BatchProgressMath.overall(items.map { it.itemProgress })
    val doneCount get() = items.count { it.phase == JobPhase.DONE }
    val failedCount get() = items.count { it.phase == JobPhase.FAILED }
    /** v2.2.1 built, install cancelled by the user (Install / Save still possible). */
    val notInstalledCount get() = items.count { it.phase == JobPhase.NOT_INSTALLED }
    /** true when every item has moved past building into the install phase. */
    val inInstallPhase: Boolean
        get() = !finished && items.isNotEmpty() && items.none { it.phase == JobPhase.QUEUED || it.phase == JobPhase.BUILDING }
    val isSingle get() = items.size == 1
}
