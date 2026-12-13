package com.milad.micloner.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * v2.3.0 clones uninstalled outside Mi Cloner (system settings, the launcher's "Uninstall").
 *
 * A clone record is written only after its install succeeded, but a record can also exist for a clone that is NOT
 * installed on purpose: restored from a .micloner backup on a new phone (shown as "Not installed", ready to rebuild),
 * or uninstalled by Mi Cloner itself to build it again (new key, version downgrade from the editor). Those must stay.
 *
 * So Mi Cloner remembers, per device, which clone packages it has *seen installed* here. A record is dropped only when
 * its package was seen installed, is gone now, and is not being built or installed at this moment. Mi Cloner forgets
 * the "seen" mark itself before it uninstalls a clone on purpose.
 */
object CloneReconcile {

    data class Plan(
        /** Packages whose records (and everything Mi Cloner keeps for them) should be removed. */
        val remove: Set<String>,
        /** The new "seen installed here" set: installed record packages, plus seen ones kept because they are busy. */
        val seen: Set<String>,
    )

    /**
     * @param records clone packages that have a record (order and duplicates do not matter)
     * @param seen packages seen installed on this device before
     * @param busy packages a build / install is working on right now (never removed mid-way)
     * @param isInstalled whether the package is installed for this user now; return true when unsure
     */
    fun plan(records: Collection<String>, seen: Set<String>, busy: Set<String>, isInstalled: (String) -> Boolean): Plan {
        val remove = LinkedHashSet<String>()
        val nextSeen = LinkedHashSet<String>()
        for (pkg in LinkedHashSet(records)) {
            if (pkg.isBlank()) continue
            when {
                isInstalled(pkg) -> nextSeen += pkg
                pkg in busy -> if (pkg in seen) nextSeen += pkg
                pkg in seen -> remove += pkg
                // never seen installed here: restored from a backup / uninstalled by Mi Cloner to rebuild → keep
            }
        }
        return Plan(remove, nextSeen)
    }

    /** One package-removed broadcast: true when [pkg]'s record should go now. */
    fun shouldRemove(pkg: String, hasRecord: Boolean, seen: Set<String>, busy: Set<String>, installed: Boolean): Boolean =
        hasRecord && !installed && pkg in seen && pkg !in busy

    /**
     * Upgrade seed (first start of 2.3.0, before anything was marked): clones installed now, plus clones this device
     * itself created or rebuilt (its activity history says so). A record only restored from a backup has neither.
     */
    fun seed(records: Collection<String>, builtHere: Set<String>, isInstalled: (String) -> Boolean): Set<String> =
        records.filterTo(LinkedHashSet()) { it.isNotBlank() && (it in builtHere || isInstalled(it)) }
}

/**
 * v2.3.0 the soft bubble backdrop behind every main screen: a fixed, composed layout of large, low-contrast circles that
 * drift on slow sine paths. Pure numbers so it can be tested; drawing lives in the app (`AmbientBubbles`).
 *
 * Positions are fractions of the screen width ([x]) and height ([y]); radii are fractions of the shorter side.
 * Each circle moves on two incommensurate sine waves with periods of 20–60 s, and breathes its size a few percent.
 */
object BubbleField {

    class Bubble(
        val x: Float, val y: Float,
        /** drift amplitude (fraction of width / height) */
        val ax: Float, val ay: Float,
        /** drift periods in seconds */
        val px: Float, val py: Float,
        val phase: Float,
        /** radius, fraction of the shorter screen side */
        val r: Float,
        /** size breathing: amplitude (fraction of r) and period (s) */
        val breathe: Float, val pr: Float,
        /** relative opacity (0.7 … 1.15) so the stack is not flat */
        val weight: Float,
    )

    /** Composed, not random: three huge corner/edge circles, a large one low on the end side, four medium ones. */
    val BUBBLES: List<Bubble> = listOf(
        Bubble(0.04f, 0.07f, 0.050f, 0.030f, 47f, 37f, 0.0f, 0.34f, 0.035f, 29f, 1.00f),
        Bubble(1.02f, 0.40f, 0.040f, 0.045f, 41f, 53f, 1.9f, 0.31f, 0.030f, 34f, 0.95f),
        Bubble(0.10f, 0.86f, 0.055f, 0.035f, 59f, 43f, 3.7f, 0.36f, 0.035f, 39f, 1.05f),
        Bubble(0.88f, 1.03f, 0.045f, 0.025f, 37f, 31f, 5.1f, 0.27f, 0.030f, 26f, 0.90f),
        Bubble(0.64f, 0.17f, 0.070f, 0.040f, 31f, 23f, 2.6f, 0.16f, 0.045f, 21f, 0.85f),
        Bubble(0.36f, 0.50f, 0.080f, 0.050f, 53f, 29f, 4.3f, 0.17f, 0.040f, 33f, 0.80f),
        Bubble(0.80f, 0.70f, 0.060f, 0.045f, 27f, 47f, 0.8f, 0.14f, 0.050f, 24f, 0.90f),
        Bubble(0.24f, 0.28f, 0.050f, 0.060f, 43f, 57f, 6.0f, 0.11f, 0.050f, 22f, 0.75f),
    )

    const val MAX = 8

    private const val TAU = (2.0 * PI).toFloat()

    fun x(b: Bubble, t: Float): Float = b.x + b.ax * sin(TAU * t / b.px + b.phase)
    fun y(b: Bubble, t: Float): Float = b.y + b.ay * sin(TAU * t / b.py + b.phase * 0.73f + 1.1f)
    fun radius(b: Bubble, t: Float): Float = b.r * (1f + b.breathe * sin(TAU * t / b.pr + b.phase * 1.3f))

    /** Fastest drift of [b] in screen fractions per second (an upper bound): keeps the motion calm. */
    fun maxSpeed(b: Bubble): Float = maxOf(abs(b.ax) * TAU / b.px, abs(b.ay) * TAU / b.py)
}
