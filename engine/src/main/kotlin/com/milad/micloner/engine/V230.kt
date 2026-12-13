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
 *
 * v2.3.1 smaller and calmer: the largest circle is at most ~60 % of the shorter side across (2.3.0 had circles wider
 * than the screen), medium ones 22–35 %, plus two small ones for rhythm; nine at most. They sit toward the edges and
 * corners, and the building screen fades any circle that drifts into the area of the icons and title ([centerFade]).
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
        /** v2.3.1 colour: 0 = theme primary (muted), 1 = secondary, 2 = tertiary (both muted, for a little variety) */
        val tone: Int = 0,
    )

    /**
     * Composed, not random: three large corner/edge circles (≈ 56–60 % across), four medium ones (≈ 24–34 %) along the
     * edges, two small ones (≈ 10–12 %) for rhythm. Nothing large sits in the upper middle where the building screen
     * shows the two icons and the title.
     */
    val BUBBLES: List<Bubble> = listOf(
        Bubble(0.02f, 0.05f, 0.045f, 0.025f, 47f, 37f, 0.0f, 0.30f, 0.030f, 29f, 1.00f, 0),
        Bubble(1.03f, 0.50f, 0.035f, 0.040f, 41f, 53f, 1.9f, 0.28f, 0.030f, 34f, 0.95f, 0),
        Bubble(0.05f, 0.90f, 0.050f, 0.030f, 59f, 43f, 3.7f, 0.29f, 0.030f, 39f, 1.05f, 0),
        Bubble(0.92f, 1.01f, 0.040f, 0.022f, 37f, 31f, 5.1f, 0.17f, 0.035f, 26f, 0.95f, 1),
        Bubble(0.90f, 0.07f, 0.045f, 0.030f, 31f, 23f, 2.6f, 0.15f, 0.040f, 21f, 0.90f, 2),
        Bubble(0.10f, 0.63f, 0.050f, 0.040f, 53f, 29f, 4.3f, 0.12f, 0.040f, 33f, 0.85f, 0),
        Bubble(0.74f, 0.79f, 0.055f, 0.040f, 27f, 47f, 0.8f, 0.13f, 0.045f, 24f, 0.90f, 2),
        Bubble(0.07f, 0.38f, 0.040f, 0.050f, 43f, 57f, 6.0f, 0.06f, 0.050f, 22f, 0.80f, 1),
        Bubble(0.58f, 0.95f, 0.060f, 0.030f, 33f, 41f, 2.2f, 0.05f, 0.050f, 27f, 0.80f, 2),
    )

    const val MAX = 9

    private const val TAU = (2.0 * PI).toFloat()

    fun x(b: Bubble, t: Float): Float = b.x + b.ax * sin(TAU * t / b.px + b.phase)
    fun y(b: Bubble, t: Float): Float = b.y + b.ay * sin(TAU * t / b.py + b.phase * 0.73f + 1.1f)
    fun radius(b: Bubble, t: Float): Float = b.r * (1f + b.breathe * sin(TAU * t / b.pr + b.phase * 1.3f))

    /** Fastest drift of [b] in screen fractions per second (an upper bound): keeps the motion calm. */
    fun maxSpeed(b: Bubble): Float = maxOf(abs(b.ax) * TAU / b.px, abs(b.ay) * TAU / b.py)

    /** v2.3.1 the building screen's clear zone (icons + title): an ellipse in screen fractions. */
    const val ZONE_X = 0.5f
    const val ZONE_Y = 0.27f
    const val ZONE_RX = 0.40f
    const val ZONE_RY = 0.19f
    /** opacity left for a circle sitting right in the clear zone */
    const val ZONE_MIN = 0.22f

    /**
     * v2.3.1 opacity multiplier (ZONE_MIN…1) for a circle at ([x], [y]) with radius [r] (same units as [BUBBLES]) on the
     * building screen: circles whose edge reaches into the icon/title area fade softly, the rest stay as they are.
     * Plain float math, no allocation (called per circle per frame).
     */
    fun centerFade(x: Float, y: Float, r: Float): Float {
        val dx = (x - ZONE_X) / ZONE_RX
        val dy = (y - ZONE_Y) / ZONE_RY
        val d = kotlin.math.sqrt(dx * dx + dy * dy) - 0.8f * r / ZONE_RX
        val t = ((d - 0.35f) / 0.75f).coerceIn(0f, 1f)
        val s = t * t * (3f - 2f * t)
        return ZONE_MIN + (1f - ZONE_MIN) * s
    }
}
